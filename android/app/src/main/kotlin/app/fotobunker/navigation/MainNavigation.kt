package app.fotobunker.navigation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.fotobunker.admin.AdminRoute
import app.fotobunker.albums.AlbumDetailRoute
import app.fotobunker.albums.AlbumDetailViewModel
import app.fotobunker.albums.AlbumsRoute
import app.fotobunker.library.LibraryRoute
import app.fotobunker.library.LibraryViewModel
import app.fotobunker.settings.SettingsRoute
import app.fotobunker.theme.FotobunkerTheme
import app.fotobunker.trash.TrashRoute
import app.fotobunker.upload.UploadRoute
import app.fotobunker.viewer.ViewerRoute

// Past this font scale the four labels no longer fit the bar, so it shows icons only.
private const val ICONS_ONLY_FONT_SCALE = 1.3f

/** The signed-in app: every route, and the bottom bar on the four top-level ones. */
@Composable
fun MainNavigation(onSignOut: () -> Unit) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val onViewer = destination?.hasRoute(Viewer::class) == true
    val iconsOnly = LocalConfiguration.current.fontScale > ICONS_ONLY_FONT_SCALE
    Scaffold(
        // The viewer draws under the system bars itself.
        contentWindowInsets = if (onViewer) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
        bottomBar = {
            if (TopLevelDestination.entries.any { destination?.hasRoute(it.route::class) == true }) {
                NavigationBar(containerColor = FotobunkerTheme.colors.surface) {
                    TopLevelDestination.entries.forEach { item ->
                        NavigationBarItem(
                            selected = destination?.hasRoute(item.route::class) == true,
                            onClick = {
                                navController.navigate(item.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            // At large font sizes the labels would not fit the fixed-height bar, so it shows icons only; the
                            // icon then carries the name for screen readers.
                            icon = {
                                Icon(
                                    painterResource(item.icon),
                                    contentDescription = if (iconsOnly) stringResource(item.label) else null,
                                )
                            },
                            label =
                                if (iconsOnly) {
                                    null
                                } else {
                                    { Text(stringResource(item.label), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                },
                            colors = NavigationBarItemDefaults.colors(indicatorColor = FotobunkerTheme.colors.chip),
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(navController, startDestination = Library, modifier = Modifier.padding(padding)) {
            composable<Library> { LibraryRoute(onOpen = { navController.navigate(Viewer(it)) }) }
            composable<Upload> { UploadRoute() }
            composable<Albums> { AlbumsRoute(onOpen = { navController.navigate(AlbumDetail(it)) }) }
            composable<AlbumDetail> { entry ->
                AlbumDetailRoute(onBack = { navController.popBackStack() }, onOpenMedia = { mediaId ->
                    navController.navigate(Viewer(mediaId, albumId = entry.toRoute<AlbumDetail>().albumId))
                })
            }
            composable<Viewer> { entry ->
                // The viewer pages through the same list as the screen it was opened from, so it shares that screen's view model.
                val route = entry.toRoute<Viewer>()
                val albumId = route.albumId
                if (albumId == null) {
                    val library: LibraryViewModel = hiltViewModel(remember(entry) { navController.getBackStackEntry<Library>() })
                    ViewerRoute(
                        mediaId = route.mediaId,
                        items = library.items,
                        onDeleted = library::itemDeleted,
                        onClose = { navController.popBackStack() },
                    )
                } else {
                    // The album screen can be gone (for instance after the process was restored on the viewer).
                    val albumEntry = remember(entry) { runCatching { navController.getBackStackEntry(AlbumDetail(albumId)) }.getOrNull() }
                    if (albumEntry == null) {
                        LaunchedEffect(Unit) { navController.popBackStack() }
                    } else {
                        val album: AlbumDetailViewModel = hiltViewModel(albumEntry)
                        ViewerRoute(
                            mediaId = route.mediaId,
                            items = album.items,
                            onDeleted = album::itemDeleted,
                            onClose = { navController.popBackStack() },
                        )
                    }
                }
            }
            composable<Settings> {
                SettingsRoute(
                    onOpenTrash = { navController.navigate(Trash) },
                    onOpenAdmin = { navController.navigate(Admin) },
                    onSignOut = onSignOut,
                )
            }
            composable<Trash> { TrashRoute(onBack = { navController.popBackStack() }) }
            composable<Admin> { AdminRoute(onBack = { navController.popBackStack() }) }
        }
    }
}
