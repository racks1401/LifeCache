package app.lifecache

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.lifecache.ui.Splash
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifecache.ui.nav.LifeCacheNavHost
import app.lifecache.ui.theme.LifeCacheTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LifeCacheTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    val ready = state as? MainUiState.Ready
                    var splashShown by rememberSaveable { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        if (!splashShown) delay(SPLASH_MS)
                        splashShown = true
                    }
                    if (ready == null || !splashShown) {
                        Splash()
                    } else {
                        LaunchedEffect(ready.screenProtection) { applyScreenProtection(ready.screenProtection) }

                        // Decided once, so finishing onboarding does not reset navigation.
                        val startWithOnboarding = remember { !ready.onboardingDone }
                        LifeCacheNavHost(startWithOnboarding = startWithOnboarding)
                    }
                }
            }
        }
    }

    private companion object {
        const val SPLASH_MS = 600L
    }

    private fun applyScreenProtection(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
