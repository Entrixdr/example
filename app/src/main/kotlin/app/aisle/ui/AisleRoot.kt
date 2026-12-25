package app.aisle.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.aisle.data.AppContainer
import app.aisle.data.Settings
import app.aisle.ui.check.CheckScreen
import app.aisle.ui.components.AisleIcons
import app.aisle.ui.components.LocalCurrency
import app.aisle.ui.list.ListScreen
import app.aisle.ui.map.AislesScreen
import app.aisle.ui.map.MapScreen
import app.aisle.ui.receipt.ReceiptScreen
import app.aisle.ui.settings.DietScreen
import app.aisle.ui.settings.SettingsScreen
import app.aisle.ui.shelf.ShelfScreen
import app.aisle.ui.shelves.ShelvesScreen
import app.aisle.ui.theme.AisleTheme
import app.aisle.walk.TrackSteps
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.reflect.KClass

private class Tab(val label: String, val icon: ImageVector, val route: KClass<*>, val open: AisleNav.() -> Unit)

private val tabs = listOf(
    Tab("List", AisleIcons.List, ListRoute::class) { toList() },
    Tab("Shelf", AisleIcons.Tag, ShelfRoute::class) { toShelf() },
    Tab("Check", AisleIcons.Barcode, CheckRoute::class) { toCheck() },
    Tab("Map", AisleIcons.Map, MapRoute::class) { toMap() },
)

/** For each of [questions] the Map tab opens, ready to type what someone is looking for. */
@Composable
fun AisleRoot(container: AppContainer, questions: Flow<Unit> = emptyFlow()) {
    val settings by container.settings.settings.collectAsStateWithLifecycle(Settings())
    TrackSteps(container.walk)
    AisleTheme {
        CompositionLocalProvider(LocalCurrency provides settings.currencySymbol) {
            val controller = rememberNavController()
            val nav = remember(controller) { ControllerNav(controller) }
            var isAsked by rememberSaveable { mutableStateOf(false) }
            val here = controller.currentBackStackEntryAsState().value?.destination
            Scaffold(
                bottomBar = {
                    if (tabs.any { here?.hasRoute(it.route) == true }) {
                        NavigationBar {
                            for (tab in tabs) {
                                NavigationBarItem(
                                    selected = here?.hasRoute(tab.route) == true,
                                    onClick = { tab.open(nav) },
                                    icon = { Icon(tab.icon, contentDescription = null) },
                                    label = { Text(tab.label) },
                                )
                            }
                        }
                    }
                },
            ) { inner ->
                // Screens deal with the status bar, so a camera can fill it. The rest is taken off here: the bottom bar, and
                // on a phone on its side the phone's own buttons and the camera cut-out.
                val bottom = PaddingValues(bottom = inner.calculateBottomPadding())
                val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                Box(Modifier.fillMaxSize().padding(bottom).consumeWindowInsets(bottom).windowInsetsPadding(sides)) {
                    NavHost(controller, startDestination = ListRoute) {
                        composable<ListRoute> { ListScreen(container, nav) }
                        composable<ShelfRoute> { ShelfScreen(container, nav) }
                        composable<CheckRoute> { CheckScreen(container, nav, it.toRoute<CheckRoute>().barcode) }
                        composable<MapRoute> { MapScreen(container, nav, isAsked) { isAsked = false } }
                        composable<AislesRoute> { AislesScreen(container, nav) }
                        composable<AddShelvesRoute> { ShelvesScreen(container, nav) }
                        composable<ReceiptRoute> { ReceiptScreen(container, nav) }
                        composable<DietRoute> { DietScreen(container, nav) }
                        composable<SettingsRoute> { SettingsScreen(container, nav) }
                    }
                    // After the screens, because before them there is nowhere to go to.
                    LaunchedEffect(questions) {
                        questions.collect {
                            isAsked = true
                            nav.toFind()
                        }
                    }
                }
            }
        }
    }
}
