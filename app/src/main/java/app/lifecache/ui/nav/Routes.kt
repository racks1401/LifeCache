package app.lifecache.ui.nav

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.QuestionAnswer
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.ui.graphics.vector.ImageVector
import app.lifecache.R
import kotlinx.serialization.Serializable

@Serializable object OnboardingRoute
@Serializable object AskRoute
@Serializable object DaysRoute
@Serializable object SourcesRoute
@Serializable object PrivacyRoute
@Serializable object EvaluationRoute
@Serializable data class ReconstructionRoute(val query: String)

enum class Tab(val route: Any, val icon: ImageVector, @StringRes val label: Int) {
    ASK(AskRoute, Icons.Outlined.QuestionAnswer, R.string.tab_ask),
    DAYS(DaysRoute, Icons.Outlined.CalendarMonth, R.string.tab_days),
    SOURCES(SourcesRoute, Icons.Outlined.Storage, R.string.tab_sources),
    PRIVACY(PrivacyRoute, Icons.Outlined.Shield, R.string.tab_privacy),
}
