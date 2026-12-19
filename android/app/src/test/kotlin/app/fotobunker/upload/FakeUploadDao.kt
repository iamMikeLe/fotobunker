package app.fotobunker.upload

import app.fotobunker.upload.freespace.FreeableTotals
import app.fotobunker.upload.freespace.isFreeable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** An in-memory [UploadDao] for tests that do not need a database. */
class FakeUploadDao : UploadDao {
    private val state = MutableStateFlow<List<UploadItem>>(emptyList())
    private var nextId = 1L
    val items: List<UploadItem> get() = state.value

    override suspend fun insert(item: UploadItem): Long {
        if (items.any { it.sourceUri == item.sourceUri }) return -1
        val stored = item.copy(id = nextId++)
        state.value = items + stored
        return stored.id
    }

    override suspend fun insertAll(items: List<UploadItem>): List<Long> = items.map { insert(it) }

    override suspend fun update(item: UploadItem) {
        state.value = items.map { if (it.id == item.id) item else it }
    }

    override suspend fun get(id: Long): UploadItem? = items.firstOrNull { it.id == id }

    override fun observeVisible(finishedLimit: Int): Flow<List<UploadItem>> = state

    override fun observeFinishedCount(): Flow<Int> = state.map { list -> list.count { it.status.isFinished } }

    override fun observeTotalCount(): Flow<Int> = state.map { it.size }

    override suspend fun next(
        includeVideos: Boolean,
        excludedIds: List<Long>,
    ): UploadItem? = items.firstOrNull { it.status.isWaiting && (includeVideos || it.kind == MediaKind.PHOTO) && it.id !in excludedIds }

    override suspend fun optimisedFilesInUse(): List<String> = items.filter { it.status.isWaiting }.mapNotNull { it.optimisedFile }

    override suspend fun waitingCount(): Int = items.count { it.status.isWaiting }

    override suspend fun waitingPhotoCount(): Int = items.count { it.status.isWaiting && it.kind == MediaKind.PHOTO }

    override suspend fun updateProgress(
        id: Long,
        progress: Float,
    ) = update(items.first { it.id == id }.copy(progress = progress))

    override suspend fun requeueInterrupted() {
        state.value = items.map { if (it.status.isActive) it.copy(status = UploadStatus.QUEUED) else it }
    }

    override suspend fun retryAllFailed() {
        state.value = items.map { if (it.status == UploadStatus.FAILED) it.retry() else it }
    }

    override suspend fun clearFinished() {
        state.value = items.filterNot { it.status.isFinished }
    }

    override suspend fun deleteAll() {
        state.value = emptyList()
    }

    override fun observeFreeable(): Flow<FreeableTotals> =
        state.map { list ->
            val freeable = list.filter { it.isFreeable() }
            FreeableTotals(freeable.size, freeable.sumOf { it.originalBytes })
        }

    override suspend fun freeable(): List<UploadItem> = items.filter { it.isFreeable() }

    override suspend fun markPhoneCopyRemoved(id: Long) {
        items.firstOrNull { it.id == id }?.let { update(it.copy(phoneCopyRemoved = true)) }
    }

    override suspend fun markPhoneCopyTrashed(id: Long) {
        items.firstOrNull { it.id == id }?.let { update(it.copy(phoneCopyTrashed = true)) }
    }
}
