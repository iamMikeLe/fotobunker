package app.fotobunker.upload

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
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

    /** The oldest item the worker still has to handle; videos only when [includeVideos] (charging rule). */
    @Query(
        "SELECT * FROM upload_item WHERE status IN ('QUEUED', 'HASHING', 'OPTIMISING', 'UPLOADING') " +
            "AND (:includeVideos OR kind = 'PHOTO') ORDER BY id LIMIT 1",
    )
    suspend fun next(includeVideos: Boolean): UploadItem?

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
        "UPDATE upload_item SET status = 'QUEUED', progress = 0, attempts = 0, failure = NULL, rehashed = 0, sha256 = NULL, uploadSha256 = NULL, optimisedBytes = NULL, uploadUrl = NULL WHERE status = 'FAILED'",
    )
    suspend fun retryAllFailed()

    @Query("DELETE FROM upload_item WHERE status IN ('DONE', 'DUPLICATE')")
    suspend fun clearFinished()
}
