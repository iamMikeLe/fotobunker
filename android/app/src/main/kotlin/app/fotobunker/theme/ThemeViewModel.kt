package app.fotobunker.theme

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/** Holds the saved theme choice for the theme at the root of the app. */
@HiltViewModel
class ThemeViewModel
    @Inject
    constructor(
        store: ThemeStore,
    ) : ViewModel() {
        val choice: StateFlow<ThemeChoice> =
            store.choice.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeChoice.SYSTEM)
    }

@Module
@InstallIn(SingletonComponent::class)
object ThemeModule {
    @Provides
    @Singleton
    fun provideThemeStore(
        @ApplicationContext context: Context,
    ): ThemeStore = DataStoreThemeStore(context)
}
