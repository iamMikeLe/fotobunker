package app.fotobunker.session

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Stops the upload and backup work whenever there is no session, however it was lost. */
class SessionLossWatcher(
    private val store: SessionStore,
    private val accountData: AccountData,
    private val scope: CoroutineScope,
) {
    fun start(): Job =
        scope.launch {
            store.session
                .map { it == null }
                .distinctUntilChanged()
                .filter { it }
                .collect { accountData.stopWork() }
        }
}
