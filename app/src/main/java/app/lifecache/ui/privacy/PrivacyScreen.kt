package app.lifecache.ui.privacy

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifecache.R
import app.lifecache.ui.components.LCCard
import app.lifecache.ui.theme.LifeCacheTheme
import app.lifecache.ui.theme.Spacing

@Composable
fun PrivacyScreen(onDeleted: () -> Unit, onEvaluation: () -> Unit, viewModel: PrivacyViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.deleted.collect { onDeleted() } }
    PrivacyContent(state, viewModel::setSnippets, viewModel::setScreenProtection, viewModel::deleteEverything, onEvaluation)
}

@Composable
fun PrivacyContent(
    state: PrivacyUiState,
    onSnippets: (Boolean) -> Unit,
    onScreenProtection: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onEvaluation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Text(stringResource(R.string.privacy_title), style = MaterialTheme.typography.titleLarge)
        val network = state.networkPermissions
        LCCard(Modifier.fillMaxWidth()) {
            if (network != null) {
                Check(
                    ok = network.isEmpty(),
                    text = if (network.isEmpty()) stringResource(R.string.privacy_no_network)
                    else stringResource(R.string.privacy_has_network, network.joinToString()),
                )
            }
            Check(ok = true, text = stringResource(R.string.privacy_on_device))
            Check(ok = true, text = stringResource(R.string.privacy_no_copies))
        }
        LCCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.privacy_db_size, Formatter.formatShortFileSize(context, state.databaseBytes)))
            Text(stringResource(R.string.privacy_signal_count, state.signalCount))
        }
        LCCard(Modifier.fillMaxWidth()) {
            SwitchRow(stringResource(R.string.snippets_title), stringResource(R.string.snippets_body), state.snippets, onSnippets)
            SwitchRow(
                stringResource(R.string.privacy_screen_protection), stringResource(R.string.privacy_screen_protection_body),
                state.screenProtection, onScreenProtection,
            )
        }
        OutlinedButton(onClick = onEvaluation, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch)) {
            Text(stringResource(R.string.evaluation_title))
        }
        Button(
            onClick = { confirming = true },
            enabled = !state.deleting,
            colors = ButtonDefaults.buttonColors(containerColor = LifeCacheTheme.colors.conflict, contentColor = LifeCacheTheme.colors.onAccent),
            modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch),
        ) { Text(stringResource(if (state.deleting) R.string.privacy_deleting else R.string.privacy_delete)) }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.privacy_delete_title)) },
            text = { Text(stringResource(R.string.privacy_delete_body)) },
            confirmButton = {
                TextButton(onClick = { confirming = false; onDelete() }) { Text(stringResource(R.string.privacy_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun Check(ok: Boolean, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.Warning,
            contentDescription = stringResource(if (ok) R.string.privacy_check_ok else R.string.privacy_check_problem),
            tint = if (ok) LifeCacheTheme.colors.direct else LifeCacheTheme.colors.conflict,
        )
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SwitchRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
