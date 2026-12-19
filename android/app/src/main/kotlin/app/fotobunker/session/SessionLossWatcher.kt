package app.fotobunker.session

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps the upload and backup work in line with the session: stopped while there is none, resumed while there is
 * one. The stored session's flow ends after a read error, so it is watched again a little later; a start with a
 * valid session then repairs work that was cancelled by a temporary error.
 */
class SessionLossWatcher(
    private val store: SessionStore,
    private val accountData: AccountData,
    private val scope: CoroutineScope,
) {
    fun start(): Job =
        scope.launch {
            while (isActive) {
                store.session
                    .map { it != null }
                    .distinctUntilChanged()
                    .collect { if (it) accountData.resumeWork() else accountData.stopWork() }
                delay(WATCH_AGAIN_MILLIS)
            }
        }

    private companion object {
        const val WATCH_AGAIN_MILLIS = 30_000L
    }
}
