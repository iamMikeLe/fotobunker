package app.fotobunker.session

import app.fotobunker.api.generated.model.Role
import java.util.UUID

/** Everything the app keeps about a signed-in person: which server, and the tokens for it. */
data class Session(
    val serverUrl: String,
    val accessToken: String,
    val refreshToken: String,
    val userId: UUID,
    val role: Role,
)
