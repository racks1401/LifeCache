package app.lifecache.ui.sources

import android.content.Intent
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifecache.R
import app.lifecache.domain.model.DataMode
import app.lifecache.domain.model.SourceType
import app.lifecache.ui.components.LCCard
import app.lifecache.ui.components.SourceIcon
import app.lifecache.ui.components.StatusChip
import app.lifecache.ui.components.label
import app.lifecache.ui.theme.Spacing

@Composable
fun SourcesScreen(viewModel: SourcesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshAvailability() }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.refreshAvailability()
        viewModel.syncNow()
    }
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            viewModel.addDocumentFolder(uri.toString())
        }
    }

    SourcesContent(
        state = state,
        onMode = viewModel::setMode,
        onLoadDemo = viewModel::loadDemo,
        onClearDemo = viewModel::clearDemo,
        onToggle = viewModel::setSourceEnabled,
        onAction = { card ->
            when (card.action) {
                SourceAction.GRANT -> permissionLauncher.launch(card.permissions.toTypedArray())
                SourceAction.OPEN_SETTINGS -> context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                SourceAction.PICK_FOLDER -> folderLauncher.launch(null)
                SourceAction.SYNC -> viewModel.syncNow()
                SourceAction.NONE, SourceAction.COMING_NEXT_STEP -> Unit
            }
        },
    )
}

@Composable
fun SourcesContent(
    state: SourcesUiState,
    onMode: (DataMode) -> Unit,
    onLoadDemo: () -> Unit,
    onClearDemo: () -> Unit,
    onToggle: (SourceType, Boolean) -> Unit,
    onAction: (SourceCardState) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        item {
            Text(stringResource(R.string.sources_title), style = MaterialTheme.typography.titleLarge)
        }
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                DataMode.entries.forEachIndexed { i, mode ->
                    SegmentedButton(
                        selected = state.mode == mode,
                        onClick = { onMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(i, DataMode.entries.size),
                    ) {
                        Text(stringResource(if (mode == DataMode.DEMO) R.string.mode_demo else R.string.mode_real))
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onLoadDemo, enabled = !state.busy, modifier = Modifier.weight(1f).heightIn(min = Spacing.minTouch)) {
                    Text(stringResource(R.string.load_demo))
                }
                OutlinedButton(onClick = onClearDemo, enabled = !state.busy, modifier = Modifier.weight(1f).heightIn(min = Spacing.minTouch)) {
                    Text(stringResource(R.string.clear_demo))
                }
            }
        }
        if (state.syncing) {
            item {
                Text(stringResource(R.string.syncing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(state.cards, key = { it.type }) { card ->
            SourceCard(card, state.mode, onToggle, onAction)
        }
    }
}

@Composable
private fun SourceCard(
    card: SourceCardState,
    mode: DataMode,
    onToggle: (SourceType, Boolean) -> Unit,
    onAction: (SourceCardState) -> Unit,
) {
    LCCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
            SourceIcon(card.type, tint = MaterialTheme.colorScheme.onSurface)
            Text(stringResource(card.type.label), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            StatusChip(card.status)
        }
        val now = System.currentTimeMillis()
        val syncText = when {
            card.lastSyncMs == null -> stringResource(R.string.never)
            now - card.lastSyncMs < DateUtils.MINUTE_IN_MILLIS -> stringResource(R.string.just_now)
            else -> DateUtils.getRelativeTimeSpanString(card.lastSyncMs, now, DateUtils.MINUTE_IN_MILLIS).toString()
        }
        val stats = stringResource(R.string.source_stats, card.total, card.last7Days, syncText)
        Text(
            stats,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { contentDescription = stats },
        )
        if (mode == DataMode.REAL && card.action != SourceAction.COMING_NEXT_STEP) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.source_include), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(checked = card.enabled, onCheckedChange = { onToggle(card.type, it) })
            }
        }
        ActionRow(card, onAction)
    }
}

@Composable
private fun ActionRow(card: SourceCardState, onAction: (SourceCardState) -> Unit) {
    when (card.action) {
        SourceAction.NONE -> Unit
        SourceAction.COMING_NEXT_STEP -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            importLabels(card.type).forEach { label ->
                OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch)) {
                    Text(stringResource(R.string.import_coming, stringResource(label)))
                }
            }
        }
        else -> {
            val text = when (card.action) {
                SourceAction.GRANT -> R.string.action_grant
                SourceAction.OPEN_SETTINGS -> R.string.action_open_settings
                SourceAction.PICK_FOLDER -> R.string.action_pick_folder
                else -> R.string.action_sync
            }
            OutlinedButton(onClick = { onAction(card) }, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch).padding(top = Spacing.xs)) {
                Text(stringResource(text))
            }
        }
    }
}

private fun importLabels(type: SourceType): List<Int> = when (type) {
    SourceType.LOCATION -> listOf(R.string.import_location)
    SourceType.MESSAGE -> listOf(R.string.import_chat, R.string.import_sms)
    else -> emptyList()
}
