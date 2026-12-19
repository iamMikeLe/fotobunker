package app.fotobunker.admin

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.generated.api.PresetsApi
import app.fotobunker.api.generated.api.StorageApi
import app.fotobunker.api.generated.api.UsersApi
import app.fotobunker.api.generated.model.CreateUserRequest
import app.fotobunker.api.generated.model.PresetName
import app.fotobunker.api.generated.model.Role
import app.fotobunker.api.generated.model.UpdateAdminSettingsRequest
import app.fotobunker.api.generated.model.UpdateUserRequest
import app.fotobunker.api.generated.model.User
import app.fotobunker.session.SessionStore
import kotlinx.serialization.SerializationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.PATCH
import retrofit2.http.Path
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** What went wrong with an admin request, in terms the screen can word. */
enum class AdminProblem { ADMINS_ONLY, CONFLICT, INVALID, SERVER }

/** Raised when the server answers an admin request with an error status. */
class AdminRequestException(
    val statusCode: Int,
) : IOException("The server answered $statusCode") {
    val problem: AdminProblem =
        when (statusCode) {
            HTTP_FORBIDDEN -> AdminProblem.ADMINS_ONLY
            HTTP_CONFLICT -> AdminProblem.CONFLICT
            HTTP_BAD_REQUEST -> AdminProblem.INVALID
            else -> AdminProblem.SERVER
        }

    private companion object {
        const val HTTP_BAD_REQUEST = 400
        const val HTTP_FORBIDDEN = 403
        const val HTTP_CONFLICT = 409
    }
}

data class AdminUser(
    val id: UUID,
    val username: String,
    val isAdmin: Boolean,
    /** Null means no limit. */
    val quotaBytes: Long?,
    val isDisabled: Boolean,
    /** Set while the user is in the bin; null for everyone else. */
    val deletesAt: Instant? = null,
) {
    val isRemoved: Boolean get() = deletesAt != null
}

/** Whole days until a removed user is deleted for good; a part of a day counts as a day. */
fun daysLeftInBin(
    deletesAt: Instant,
    now: Instant,
): Int {
    val seconds = Duration.between(now, deletesAt).seconds
    return ((seconds + SECONDS_PER_DAY - 1) / SECONDS_PER_DAY).coerceAtLeast(0).toInt()
}

private const val SECONDS_PER_DAY = 24 * 60 * 60L

data class ServerStorage(
    val usedBytes: Long,
    val totalBytes: Long,
    val usedByUser: Map<UUID, Long>,
)

/** The generated model leaves out a null, so "no limit" needs a body written by hand. */
private interface QuotaRemovalApi {
    @PATCH("api/v1/admin/users/{id}")
    suspend fun removeQuota(
        @Path("id") id: UUID,
        @Body body: okhttp3.RequestBody,
    ): Response<User>
}

/** Reads and changes the users, their quotas and the default preset; every call is for admins only. */
class AdminRepository(
    private val factory: ApiClientFactory,
    private val store: SessionStore,
) {
    private suspend fun <T> api(service: Class<T>): T =
        factory.create(store.current()?.serverUrl ?: throw IOException("Signed out"), service)

    private fun <T> Response<T>.bodyOrThrow(): T {
        val body = body()
        if (!isSuccessful || body == null) throw AdminRequestException(code())
        return body
    }

    // A reply the app cannot read is the same to the person as one that failed.
    private suspend fun <T> call(request: suspend () -> Response<T>): T =
        try {
            request().bodyOrThrow()
        } catch (error: SerializationException) {
            throw IOException("The server answered with something unexpected", error)
        }

    /** The signed-in admin's own id. */
    suspend fun currentUserId(): UUID? = store.current()?.userId

    suspend fun users(): List<AdminUser> = call { api(UsersApi::class.java).listUsers() }.users.map { it.toAdminUser() }

    suspend fun createUser(
        username: String,
        password: String,
        quotaBytes: Long?,
    ): AdminUser =
        call { api(UsersApi::class.java).createUser(CreateUserRequest(username, password, quotaBytes = quotaBytes)) }.toAdminUser()

    suspend fun setDisabled(
        id: UUID,
        disabled: Boolean,
    ): AdminUser = update(id, UpdateUserRequest(disabled = disabled))

    suspend fun resetPassword(
        id: UUID,
        password: String,
    ): AdminUser = update(id, UpdateUserRequest(password = password))

    /** Sets the quota, or removes it when [quotaBytes] is null. */
    suspend fun setQuota(
        id: UUID,
        quotaBytes: Long?,
    ): AdminUser =
        if (quotaBytes != null) {
            update(id, UpdateUserRequest(quotaBytes = quotaBytes))
        } else {
            val body = """{"quotaBytes":null}""".toRequestBody("application/json".toMediaType())
            call { api(QuotaRemovalApi::class.java).removeQuota(id, body) }.toAdminUser()
        }

    private suspend fun update(
        id: UUID,
        request: UpdateUserRequest,
    ): AdminUser = call { api(UsersApi::class.java).updateUser(id, request) }.toAdminUser()

    /** Puts the user in the bin for 30 days; nothing is deleted yet. */
    suspend fun removeUser(id: UUID): AdminUser = call { api(UsersApi::class.java).removeUser(id) }.toAdminUser()

    /** Brings a user back from the bin. */
    suspend fun restoreUser(id: UUID): AdminUser = call { api(UsersApi::class.java).restoreUser(id) }.toAdminUser()

    suspend fun storage(): ServerStorage {
        val usage = call { api(StorageApi::class.java).getAdminStorage() }
        return ServerStorage(
            usage.totalUsedBytes,
            usage.totalUsedBytes + usage.freeBytes,
            usage.users.associate { it.userId to it.usedBytes },
        )
    }

    suspend fun defaultPreset(): String = call { api(PresetsApi::class.java).getAdminSettings() }.defaultPreset.value

    suspend fun setDefaultPreset(name: String): String {
        val preset = PresetName.decode(name) ?: throw IOException("Unknown preset $name")
        return call { api(PresetsApi::class.java).updateAdminSettings(UpdateAdminSettingsRequest(preset)) }.defaultPreset.value
    }

    private fun User.toAdminUser() = AdminUser(id, username, role == Role.ADMIN, quotaBytes, disabledAt != null, deletesAt?.toInstant())
}
