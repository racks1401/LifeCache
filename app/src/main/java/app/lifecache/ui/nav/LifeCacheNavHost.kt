package app.lifecache.ui.nav

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.lifecache.ui.ask.AskScreen
import app.lifecache.ui.evaluation.EvaluationScreen
import app.lifecache.ui.reconstruction.ReconstructionScreen
import app.lifecache.ui.days.DaysScreen
import app.lifecache.ui.onboarding.OnboardingScreen
import app.lifecache.ui.privacy.PrivacyScreen
import app.lifecache.ui.sources.SourcesScreen

private const val FADE_MS = 200

@Composable
fun LifeCacheNavHost(startWithOnboarding: Boolean) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val destination = entry?.destination
    val showBar = Tab.entries.any { tab -> destination?.hasRoute(tab.route::class) == true }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showBar) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Tab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = destination?.hasRoute(tab.route::class) == true,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(stringResource(tab.label)) },

                            // Teal and violet are reserved for direct and inferred evidence.
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onSurface,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                indicatorColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = if (startWithOnboarding) OnboardingRoute else AskRoute,
            modifier = Modifier.padding(padding),
            enterTransition = { fadeIn(tween(FADE_MS)) },
            exitTransition = { fadeOut(tween(FADE_MS)) },
        ) {
            composable<OnboardingRoute> {
                OnboardingScreen(onFinished = {
                    nav.navigate(AskRoute) { popUpTo<OnboardingRoute> { inclusive = true } }
                })
            }
            composable<AskRoute> { AskScreen(onAsk = { nav.navigate(ReconstructionRoute(it)) }) }
            composable<ReconstructionRoute> { ReconstructionScreen(onBack = { nav.popBackStack() }) }
            composable<DaysRoute> { DaysScreen() }
            composable<SourcesRoute> { SourcesScreen() }
            composable<PrivacyRoute> {
                PrivacyScreen(
                    onDeleted = { nav.navigate(OnboardingRoute) { popUpTo(nav.graph.id) { inclusive = true } } },
                    onEvaluation = { nav.navigate(EvaluationRoute) },
                )
            }
            composable<EvaluationRoute> { EvaluationScreen(onBack = { nav.popBackStack() }) }
        }
    }
}
