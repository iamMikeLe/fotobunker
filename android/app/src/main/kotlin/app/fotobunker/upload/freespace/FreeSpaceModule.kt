package app.fotobunker.upload.freespace

import android.content.Context
import app.fotobunker.upload.MediaAccess
import app.fotobunker.upload.MediaLookup
import app.fotobunker.upload.UploadDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object FreeSpaceModule {
    @Provides
    fun providePhoneRemoval(
        @ApplicationContext context: Context,
    ): PhoneRemoval = AndroidPhoneRemoval(context)

    @Provides
    fun providePlanner(
        dao: UploadDao,
        media: MediaAccess,
        removal: PhoneRemoval,
        lookup: MediaLookup,
    ): FreeSpacePlanner = FreeSpacePlanner(dao, media, removal, removal, lookup)

    @Provides
    fun provideSettlement(
        dao: UploadDao,
        removal: PhoneRemoval,
    ): FreeSpaceSettlement = FreeSpaceSettlement(dao, removal)
}
