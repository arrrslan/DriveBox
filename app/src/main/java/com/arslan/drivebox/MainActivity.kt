package com.arslan.drivebox

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.arslan.drivebox.domain.model.PlayerEngineType
import com.arslan.drivebox.player.PlayerActivity
import com.arslan.drivebox.ui.auth.SignInScreen
import com.arslan.drivebox.ui.browser.DriveBrowserScreen
import com.arslan.drivebox.ui.detail.MediaDetailScreen
import com.arslan.drivebox.ui.downloads.DownloadsScreen
import com.arslan.drivebox.ui.home.HomeScreen
import com.arslan.drivebox.ui.library.LibraryScreen
import com.arslan.drivebox.ui.settings.SettingsScreen
import com.arslan.drivebox.ui.theme.DriveBoxColors
import com.arslan.drivebox.ui.theme.DriveBoxTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as DriveBoxApp).container
        setContent {
            DriveBoxTheme {
                DriveBoxRootNav(container = container)
            }
        }
    }
}

private enum class BottomTab(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Home", Icons.Rounded.Home),
    LIBRARY("library", "Library", Icons.Rounded.VideoLibrary),
    DRIVE("drive", "Drive", Icons.Rounded.Cloud),
    DOWNLOADS("downloads", "Downloads", Icons.Rounded.DownloadForOffline),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings)
}

@Composable
private fun DriveBoxRootNav(container: AppContainer) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val prefs by container.preferencesStore.preferencesFlow.collectAsState(initial = null)

    val isReady = prefs != null
    if (!isReady) return

    val isSignedIn = container.authManager.isSignedIn()
    val startDestination = if (isSignedIn) BottomTab.HOME.route else "signin"

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showBottomBar = BottomTab.entries.any { it.route == currentRoute }

    fun launchPlayer(
        mediaItemId: String,
        driveFileId: String? = null,
        engineOverride: PlayerEngineType? = null
    ) {
        context.startActivity(
            PlayerActivity.createIntent(
                context = context,
                mediaItemId = mediaItemId,
                driveFileId = driveFileId,
                engineOverride = engineOverride
            )
        )
    }

    Scaffold(
        containerColor = DriveBoxColors.Background,
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = DriveBoxColors.Surface,
                    contentColor = DriveBoxColors.TextPrimary
                ) {
                    BottomTab.entries.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = DriveBoxColors.Primary,
                                selectedTextColor = DriveBoxColors.Primary,
                                indicatorColor = DriveBoxColors.Primary.copy(alpha = 0.16f),
                                unselectedIconColor = DriveBoxColors.TextMuted,
                                unselectedTextColor = DriveBoxColors.TextMuted
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable("signin") {
                SignInScreen(
                    container = container,
                    onSignedIn = {
                        navController.navigate(BottomTab.HOME.route) {
                            popUpTo("signin") { inclusive = true }
                        }
                    }
                )
            }

            composable(BottomTab.HOME.route) {
                HomeScreen(
                    container = container,
                    onMediaClick = { id -> navController.navigate("detail/${Uri.encode(id)}") },
                    onPlayClick = { id -> launchPlayer(id) },
                    onOpenDriveBrowser = { navController.navigate(BottomTab.DRIVE.route) },
                    onOpenLibrary = { navController.navigate(BottomTab.LIBRARY.route) }
                )
            }

            composable(BottomTab.LIBRARY.route) {
                LibraryScreen(
                    container = container,
                    onMediaClick = { id -> navController.navigate("detail/${Uri.encode(id)}") }
                )
            }

            composable(BottomTab.DRIVE.route) {
                DriveBrowserScreen(
                    container = container,
                    onPlayMediaItem = { id -> launchPlayer(id) }
                )
            }

            composable(BottomTab.DOWNLOADS.route) {
                DownloadsScreen(
                    container = container,
                    onPlayOffline = { id -> launchPlayer(id) }
                )
            }

            composable(BottomTab.SETTINGS.route) {
                SettingsScreen(
                    container = container,
                    onSignOut = {
                        navController.navigate("signin") {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                )
            }

            composable(
                route = "detail/{mediaId}",
                arguments = listOf(navArgument("mediaId") { type = NavType.StringType })
            ) { backStackEntry ->
                val encoded = backStackEntry.arguments?.getString("mediaId").orEmpty()
                val mediaId = Uri.decode(encoded)
                MediaDetailScreen(
                    container = container,
                    mediaItemId = mediaId,
                    onBack = { navController.popBackStack() },
                    onPlay = { id, fileId, engine -> launchPlayer(id, fileId, engine) }
                )
            }
        }
    }
}
