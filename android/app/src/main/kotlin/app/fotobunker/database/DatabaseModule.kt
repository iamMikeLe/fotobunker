package app.fotobunker.database

import android.content.Context
import androidx.room.Room
import app.fotobunker.upload.UploadDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
    ): AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "fotobunker.db").addMigrations(Migrations.ONE_TO_TWO).build()

    @Provides
    fun provideUploadDao(database: AppDatabase): UploadDao = database.uploadDao()
}
