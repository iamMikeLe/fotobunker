package app.fotobunker.upload

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import app.fotobunker.upload.freespace.FreeableTotals
import kotlinx.coroutines.flow.Flow

@Dao
interface UploadDao {
    /** Returns the new id, or -1 when the source is already queued. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: UploadItem): Long

    /** One transaction for a whole batch, so queueing a camera roll is not a write per file. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<UploadItem>): List<Long>

    @Update
    suspend fun update(item: UploadItem)

    @Query("SELECT * FROM upload_item WHERE id = :id")
    suspend fun get(id: Long): UploadItem?

    /** What the screen shows: every unfinished item and the newest [finishedLimit] finished ones. */
    @Query(
        "SELECT * FROM upload_item WHERE status NOT IN ('DONE', 'DUPLICATE') OR id IN " +
            "(SELECT id FROM upload_item WHERE status IN ('DONE', 'DUPLICATE') ORDER BY id DESC LIMIT :finishedLimit) " +
            "ORDER BY id DESC",
    )
    fun observeVisible(finishedLimit: Int): Flow<List<UploadItem>>

    @Query("SELECT COUNT(*) FROM upload_item WHERE status IN ('DONE', 'DUPLICATE')")
    fun observeFinishedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM upload_item")
    fun observeTotalCount(): Flow<Int>

    /**
     * The oldest item after [afterId] the worker still has to handle; videos only when [includeVideos] (charging rule).
     * The worker goes by id and passes the last item that failed in this run, so the queue's size never matters.
     */
    @Query(
        "SELECT * FROM upload_item WHERE status IN ('QUEUED', 'HASHING', 'OPTIMISING', 'UPLOADING') " +
            "AND (:includeVideos OR kind = 'PHOTO') AND id > :afterId ORDER BY id LIMIT 1",
    )
    suspend fun next(
        includeVideos: Boolean,
        afterId: Long,
    ): UploadItem?

    /** The optimised files that unfinished items still use. */
    @Query(
        "SELECT optimisedFile FROM upload_item WHERE optimisedFile IS NOT NULL " +
            "AND status IN ('QUEUED', 'HASHING', 'OPTIMISING', 'UPLOADING')",
    )
    suspend fun optimisedFilesInUse(): List<String>

    @Query("SELECT COUNT(*) FROM upload_item WHERE status IN ('QUEUED', 'HASHING', 'OPTIMISING', 'UPLOADING')")
    suspend fun waitingCount(): Int

    @Query("SELECT COUNT(*) FROM upload_item WHERE kind = 'PHOTO' AND status IN ('QUEUED', 'HASHING', 'OPTIMISING', 'UPLOADING')")
    suspend fun waitingPhotoCount(): Int

    @Query("UPDATE upload_item SET progress = :progress WHERE id = :id")
    suspend fun updateProgress(
        id: Long,
        progress: Float,
    )

    /** After a restart nothing is running: items left in a step go back to the queue. */
    @Query("UPDATE upload_item SET status = 'QUEUED', progress = 0 WHERE status IN ('HASHING', 'OPTIMISING', 'UPLOADING')")
    suspend fun requeueInterrupted()

    @Query(
        "UPDATE upload_item SET status = 'QUEUED', progress = 0, attempts = 0, failure = NULL, rehashed = 0, sha256 = NULL, uploadSha256 = NULL, optimisedBytes = NULL, uploadUrl = NULL, optimisedFile = NULL, optimisedMime = NULL, optimisedPreset = NULL, furthestOffset = 0 WHERE status = 'FAILED'",
    )
    suspend fun retryAllFailed()

    @Query("DELETE FROM upload_item WHERE status IN ('DONE', 'DUPLICATE')")
    suspend fun clearFinished()

    @Query("DELETE FROM upload_item")
    suspend fun deleteAll()

    /** How much the "Free up space" card can talk about, before the files are checked. */
    @Query(
        "SELECT COUNT(*) AS count, COALESCE(SUM(originalBytes), 0) AS bytes FROM upload_item WHERE $FREEABLE_WHERE",
    )
    fun observeFreeable(): Flow<FreeableTotals>

    /** Finished items whose phone copy could be removed; each is checked again before it is offered. */
    @Query("SELECT * FROM upload_item WHERE $FREEABLE_WHERE ORDER BY id")
    suspend fun freeable(): List<UploadItem>

    @Query("UPDATE upload_item SET phoneCopyRemoved = 1 WHERE id = :id")
    suspend fun markPhoneCopyRemoved(id: Long)

    @Query("UPDATE upload_item SET phoneCopyTrashed = 1 WHERE id = :id")
    suspend fun markPhoneCopyTrashed(id: Long)
}

/** The query side of `UploadItem.isFreeable`; keep the two in step. */
private const val FREEABLE_WHERE =
    "status IN ('DONE', 'DUPLICATE') AND phoneCopyRemoved = 0 AND phoneCopyTrashed = 0 AND sha256 IS NOT NULL AND sourceUri LIKE 'content://media/external%'"
