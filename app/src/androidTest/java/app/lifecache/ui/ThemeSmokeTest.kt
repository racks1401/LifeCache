package app.lifecache.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lifecache.ui.components.ComponentGallery
import app.lifecache.ui.theme.LifeCacheTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Every shared component renders in both themes, with text labels (state is never color-only). */
@RunWith(AndroidJUnit4::class)
class ThemeSmokeTest {
    @get:Rule val rule = createComposeRule()

    private fun check(dark: Boolean) {
        rule.setContent { LifeCacheTheme(darkTheme = dark) { ComponentGallery() } }
        rule.onNodeWithContentDescription("Direct evidence").assertIsDisplayed()
        rule.onNodeWithContentDescription("Inferred").assertIsDisplayed()
        rule.onAllNodesWithContentDescription("Confidence High", substring = true).onFirst().assertIsDisplayed()
        rule.onNodeWithContentDescription("Needs permission").assertIsDisplayed()
        rule.onNodeWithContentDescription("Coverage", substring = true).assertIsDisplayed()
    }

    @Test fun dark() = check(dark = true)

    @Test fun light() = check(dark = false)
}
