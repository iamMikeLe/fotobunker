package app.fotobunker.viewer

import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.core.view.WindowCompat
import app.fotobunker.R
import kotlinx.coroutines.launch

/** Next and previous as screen reader actions, since a swipe is hard to make with a screen reader on. */
@Composable
internal fun Modifier.pagerAccessibility(
    pagerState: PagerState,
    scope: kotlinx.coroutines.CoroutineScope,
): Modifier {
    val next = stringResource(R.string.viewer_next)
    val previous = stringResource(R.string.viewer_previous)
    return semantics {
        customActions =
            listOf(
                CustomAccessibilityAction(next) {
                    if (!pagerState.canScrollForward) return@CustomAccessibilityAction false
                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                    true
                },
                CustomAccessibilityAction(previous) {
                    if (!pagerState.canScrollBackward) return@CustomAccessibilityAction false
                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                    true
                },
            )
    }
}

/** The viewer is dark, so the status and navigation bar icons are light while it is open; the person's setting comes back after. */
@Composable
internal fun LightSystemBarIcons() {
    val view = LocalView.current
    DisposableEffect(view) {
        var context = view.context
        while (context is ContextWrapper && context !is Activity) context = context.baseContext
        val window = (context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val lightStatus = controller?.isAppearanceLightStatusBars
        val lightNavigation = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            lightStatus?.let { controller.isAppearanceLightStatusBars = it }
            lightNavigation?.let { controller.isAppearanceLightNavigationBars = it }
        }
    }
}
