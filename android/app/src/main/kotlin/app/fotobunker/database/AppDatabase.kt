package app.fotobunker.database

import androidx.room.Database
import androidx.room.RoomDatabase
import app.fotobunker.upload.UploadDao
import app.fotobunker.upload.UploadItem

/**
 * The app's local data; the schema of every version is exported to `android/app/schemas/`. Nothing has been released,
 * so the schema is at version 1 with no migrations; migrations start with the first release. A debug install from
 * before has to clear the app's data.
 */
@Database(entities = [UploadItem::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun uploadDao(): UploadDao
}
