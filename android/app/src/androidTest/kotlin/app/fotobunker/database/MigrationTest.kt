package app.fotobunker.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

// Instrumented tests run on dex, which does not allow spaces in names, so these are camelCase.
class MigrationTest {
    @get:Rule
    val helper =
        MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(),
            AppDatabase::class.java,
            emptyList(),
            FrameworkSQLiteOpenHelperFactory(),
        )

    @Test
    fun version1RowsSurviveTheMigrationAndAreNotMarkedAsRemoved() {
        helper.createDatabase(NAME, 1).apply {
            execSQL(
                "INSERT INTO upload_item (sourceUri, displayName, kind, mime, originalBytes, status, progress, attempts, hdr, " +
                    "createdAtMillis, rehashed) VALUES ('content://media/external/images/media/1', 'a.jpg', 'PHOTO', 'image/jpeg', " +
                    "10, 'DONE', 0, 0, 0, 0, 0)",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(NAME, 2, true, Migrations.ONE_TO_TWO)

        migrated.query("SELECT displayName, phoneCopyRemoved, phoneCopyTrashed FROM upload_item").use { cursor ->
            assertEquals(1, cursor.count)
            cursor.moveToFirst()
            assertEquals("a.jpg", cursor.getString(0))
            assertEquals(0, cursor.getInt(1))
            assertEquals(0, cursor.getInt(2))
        }
    }

    private companion object {
        const val NAME = "migration-test"
    }
}
