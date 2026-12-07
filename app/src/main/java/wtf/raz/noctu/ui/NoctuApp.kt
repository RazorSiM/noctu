package wtf.raz.noctu.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import wtf.raz.noctu.AppContainer
import wtf.raz.noctu.ui.catalogs.CatalogsScreen
import wtf.raz.noctu.ui.library.LibraryScreen
import wtf.raz.noctu.ui.reader.ReaderScreen
import wtf.raz.noctu.ui.settings.SettingsScreen
import wtf.raz.noctu.ui.theme.NoctuTheme
import wtf.raz.noctu.ui.theme.ReadingTheme

private object NoctuRoutes {
    const val LIBRARY = "library"
    const val CATALOGS = "catalogs"
    const val SETTINGS = "settings"
    const val READER = "reader/{bookId}"

    fun reader(bookId: String): String = "reader/$bookId"
}

/** Root navigation host connecting Library, Reader, Catalogs, and Settings. */
@Composable
fun NoctuApp(
    container: AppContainer,
) {
    val navController = rememberNavController()

    NoctuTheme(theme = ReadingTheme.OLED_WARM) {
        NavHost(
            navController = navController,
            startDestination = NoctuRoutes.LIBRARY,
        ) {
            composable(NoctuRoutes.LIBRARY) {
                LibraryScreen(
                    container = container,
                    onOpenBook = { bookId -> navController.navigate(NoctuRoutes.reader(bookId)) },
                    onOpenCatalogs = {
                        navController.navigate(NoctuRoutes.CATALOGS) {
                            launchSingleTop = true
                        }
                    },
                    onOpenSettings = {
                        navController.navigate(NoctuRoutes.SETTINGS) {
                            launchSingleTop = true
                        }
                    },
                    onManualSync = {
                        container.koSyncCoordinator.flushOfflineQueue()
                    },
                )
            }

            composable(NoctuRoutes.CATALOGS) {
                CatalogsScreen(
                    container = container,
                    onOpenBook = { bookId -> navController.navigate(NoctuRoutes.reader(bookId)) },
                    onOpenLibrary = {
                        navController.popBackStack(NoctuRoutes.LIBRARY, inclusive = false)
                    },
                )
            }

            composable(NoctuRoutes.SETTINGS) {
                SettingsScreen(
                    container = container,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = NoctuRoutes.READER,
                arguments = listOf(navArgument("bookId") { type = NavType.StringType }),
            ) { backStackEntry ->
                val bookId = backStackEntry.arguments?.getString("bookId") ?: return@composable
                ReaderScreen(
                    bookId = bookId,
                    container = container,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
