package app.fotobunker.database

import androidx.room.Database
import androidx.room.RoomDatabase
import app.fotobunker.upload.UploadDao
import app.fotobunker.upload.UploadItem

/** The app's local data; the schema of every version is exported to `android/app/schemas/`. */
@Database(entities = [UploadItem::class], version = 2, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun uploadDao(): UploadDao
}
