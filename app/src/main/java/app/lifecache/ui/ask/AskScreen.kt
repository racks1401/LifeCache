package app.lifecache.ui.ask

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.lifecache.R
import app.lifecache.ui.theme.Spacing

/** Placeholder until questions are built. */
@Composable
fun AskScreen(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.l),
    ) {
        Text(stringResource(R.string.ask_title), style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = "", onValueChange = {}, enabled = false, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.ask_hint)) },
        )
        Text(
            stringResource(R.string.ask_placeholder_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
