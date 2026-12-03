package app.lifecache.ui.privacy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.lifecache.R
import app.lifecache.ui.theme.Spacing

/** Placeholder until the privacy checklist is built. */
@Composable
fun PrivacyScreen(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.l),
    ) {
        Text(stringResource(R.string.privacy_title), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.privacy_placeholder_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
