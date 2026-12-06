package app.lifecache.ui.ask

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifecache.R
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.pipeline.PipelineRunner
import app.lifecache.ui.components.SectionHeader
import app.lifecache.ui.components.SourceIcon
import app.lifecache.ui.components.label
import app.lifecache.ui.theme.LifeCacheTheme
import app.lifecache.ui.theme.Spacing
import java.time.format.TextStyle

@Composable
fun AskScreen(onAsk: (String) -> Unit, viewModel: AskViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.navigate.collect(onAsk) }
    AskContent(state, viewModel::submit, viewModel::removeRecentQuestion)
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun AskContent(
    state: AskUiState,
    onSubmit: (String) -> Unit,
    onDeleteRecent: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var selectedRecent by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.recent) {
        if (selectedRecent !in state.recent) selectedRecent = null
    }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.l),
    ) {
        Text(stringResource(R.string.ask_title), style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.ask_hint)) },
            enabled = !state.running,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit(text) }),
            minLines = 2,
        )
        Button(
            onClick = { onSubmit(text) },
            enabled = text.isNotBlank() && !state.running,
            modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch),
        ) { Text(stringResource(R.string.ask_submit)) }
        if (state.running || state.stagesDone.isNotEmpty()) StageRow(state.stagesDone)
        if (state.failed) {
            Text(stringResource(R.string.ask_failed), style = MaterialTheme.typography.bodyMedium, color = LifeCacheTheme.colors.conflict)
        }
        if (state.suggestions.isNotEmpty()) {
            SectionHeader(stringResource(R.string.ask_suggestions))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                state.suggestions.forEach { s ->
                    AssistChip(
                        onClick = { onSubmit(s.query) },
                        enabled = !state.running,
                        label = { Text(suggestionLabel(s)) },
                        modifier = Modifier.heightIn(min = Spacing.minTouch),
                    )
                }
            }
        }
        if (state.recent.isNotEmpty()) {
            SectionHeader(stringResource(R.string.ask_recent))
            state.recent.forEach { q ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch).combinedClickable(
                        enabled = !state.running,
                        onClick = { onSubmit(q) },
                        onLongClick = { selectedRecent = q },
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.m),
                ) {
                    Icon(Icons.Outlined.History, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(q, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    if (selectedRecent == q) {
                        IconButton(onClick = {
                            selectedRecent = null
                            onDeleteRecent(q)
                        }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = stringResource(R.string.ask_remove_recent))
                        }
                    }
                }
            }
        }
        SectionHeader(stringResource(R.string.ask_sources_label))
        SourceStrip(state.sourceCounts)
    }
}

@Composable
private fun suggestionLabel(s: Suggestion): String = when (s) {
    Suggestion.Yesterday -> stringResource(R.string.ask_yesterday)
    Suggestion.ThisMorning -> stringResource(R.string.ask_this_morning)
    Suggestion.Today -> stringResource(R.string.ask_today)
    is Suggestion.LastWeekday -> stringResource(
        R.string.ask_last_weekday, s.day.getDisplayName(TextStyle.FULL, LocalConfiguration.current.locales[0]),
    )
}

@Composable
private fun StageRow(done: Set<String>) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        PipelineRunner.PROGRESS.forEach { stage ->
            val name = stringResource(
                when (stage) {
                    PipelineRunner.STAGE_ALIGN -> R.string.stage_align
                    PipelineRunner.STAGE_CLUSTER -> R.string.stage_cluster
                    PipelineRunner.STAGE_SCORE -> R.string.stage_score
                    else -> R.string.stage_infer
                },
            )
            val isDone = stage in done
            val description = stringResource(if (isDone) R.string.cd_stage_done else R.string.cd_stage_waiting, name)
            FilterChip(
                selected = isDone,
                onClick = {},
                label = { Text(name) },
                leadingIcon = if (isDone) ({ Icon(Icons.Outlined.Check, contentDescription = null) }) else null,
                modifier = Modifier.semantics { contentDescription = description },
            )
        }
    }
}

@Composable
private fun SourceStrip(counts: Map<SourceType, Int>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        SourceType.entries.forEach { type ->
            val count = counts[type] ?: 0
            val lit = count > 0
            val description = stringResource(
                R.string.cd_source_health, stringResource(type.label), count,
                stringResource(if (lit) R.string.source_lit else R.string.source_dim),
            )
            Column(
                Modifier.clearAndSetSemantics { contentDescription = description },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SourceIcon(type, tint = if (lit) LifeCacheTheme.colors.direct else MaterialTheme.colorScheme.outline)
                Text(count.toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
