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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.fotobunker.admin.AdminScreen
import app.fotobunker.albums.AlbumDetailRoute
import app.fotobunker.albums.AlbumsRoute
import app.fotobunker.library.LibraryRoute
import app.fotobunker.library.LibraryViewModel
import app.fotobunker.settings.SettingsScreen
import app.fotobunker.theme.FotobunkerTheme
import app.fotobunker.trash.TrashScreen
import app.fotobunker.upload.UploadRoute
import app.fotobunker.viewer.ViewerRoute

/** The signed-in app: every route, and the bottom bar on the four top-level ones. */
@Composable
fun MainNavigation(onSignOut: () -> Unit) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val onViewer = destination?.hasRoute(Viewer::class) == true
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
                            icon = { Icon(painterResource(item.icon), contentDescription = null) },
                            label = { Text(stringResource(item.label)) },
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
            composable<AlbumDetail> {
                AlbumDetailRoute(onBack = { navController.popBackStack() }, onOpenMedia = { mediaId ->
                    navController.navigate(Viewer(mediaId))
                })
            }
            composable<Viewer> { entry ->
                // The viewer pages through the same timeline as the grid, so it shares the grid's view model.
                val library: LibraryViewModel = hiltViewModel(remember(entry) { navController.getBackStackEntry<Library>() })
                ViewerRoute(
                    mediaId = entry.toRoute<Viewer>().mediaId,
                    items = library.items,
                    onDeleted = library::itemDeleted,
                    onClose = { navController.popBackStack() },
                )
            }
            composable<Settings> { SettingsScreen(onSignOut) }
            composable<Trash> { TrashScreen() }
            composable<Admin> { AdminScreen() }
        }
    }
}
