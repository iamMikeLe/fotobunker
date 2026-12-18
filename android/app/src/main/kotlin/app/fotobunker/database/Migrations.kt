package app.fotobunker.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Every schema change, kept so a phone with an older database keeps its queue. */
object Migrations {
    /** Adds the flags that mark a phone copy as removed, or moved to the phone's trash, after the server confirmed it. */
    val ONE_TO_TWO =
        object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE upload_item ADD COLUMN phoneCopyRemoved INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE upload_item ADD COLUMN phoneCopyTrashed INTEGER NOT NULL DEFAULT 0")
            }
        }
}
