package dev.konraditurbe.osmosis.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.konraditurbe.osmosis.state.ConnectionViewModel
import dev.konraditurbe.osmosis.state.GalleryViewModel

object Routes {
    const val CAMERAS = "cameras"
    const val CONNECTION = "connection"
    const val GALLERY = "gallery"
    const val SETTINGS = "settings"
    const val VIEWER = "viewer"
}

@Composable
fun UltimateNavHost(shortcutMac: String?) {
    val nav = rememberNavController()
    val connectionVm: ConnectionViewModel = viewModel()
    val session by connectionVm.session.collectAsStateWithLifecycle()
    // Shared by the gallery and the viewer, so the viewer swipes through the same filtered list.
    val galleryVm: GalleryViewModel = viewModel()
    var viewerPath by rememberSaveable { mutableStateOf("") }

    // A live session shows the gallery; losing it (link lost, disconnect) goes back to the cameras.
    LaunchedEffect(session != null) {
        val route = nav.currentDestination?.route
        if (session != null && route != Routes.GALLERY) {
            nav.navigate(Routes.GALLERY) { popUpTo(Routes.CAMERAS) }
        } else if (session == null && (route == Routes.GALLERY || route == Routes.VIEWER)) {
            nav.popBackStack(Routes.CAMERAS, inclusive = false)
        }
    }

    NavHost(navController = nav, startDestination = Routes.CAMERAS) {
        composable(Routes.CAMERAS) {
            CamerasScreen(
                shortcutMac = shortcutMac,
                onOpenConnection = { nav.navigate(Routes.CONNECTION) { launchSingleTop = true } },
                onOpenSettings = { nav.navigate(Routes.SETTINGS) { launchSingleTop = true } },
            )
        }
        composable(Routes.CONNECTION) {
            ConnectionScreen(vm = connectionVm, onClose = {
                connectionVm.cancel()
                nav.popBackStack(Routes.CAMERAS, inclusive = false)
            })
        }
        composable(Routes.GALLERY) {
            GalleryScreen(
                vm = galleryVm,
                onDisconnect = {
                    connectionVm.cancel()
                    nav.popBackStack(Routes.CAMERAS, inclusive = false)
                },
                onOpen = { f -> viewerPath = f.path; nav.navigate(Routes.VIEWER) { launchSingleTop = true } },
            )
        }
        composable(Routes.VIEWER) {
            ViewerScreen(gallery = galleryVm, startPath = viewerPath, onBack = { nav.popBackStack() })
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { nav.popBackStack() })
        }
    }
}
