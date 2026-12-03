package app.lifecache.ui.onboarding

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifecache.R
import app.lifecache.data.source.MediaPermissions
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.ui.components.EvidenceChip
import app.lifecache.ui.components.LCCard
import app.lifecache.ui.theme.LifeCacheTheme
import app.lifecache.ui.theme.Spacing

private const val PAGE_FADE_MS = 200

@Composable
fun OnboardingScreen(onFinished: () -> Unit, viewModel: OnboardingViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) { if (state.done) onFinished() }
    BackHandler(enabled = state.page != OnboardingPage.WHAT) { viewModel.back() }

    AnimatedContent(
        targetState = state.page,
        transitionSpec = { fadeIn(tween(PAGE_FADE_MS)) togetherWith fadeOut(tween(PAGE_FADE_MS)) },
        label = "onboarding",
    ) { page ->
        when (page) {
            OnboardingPage.WHAT -> InfoPage(Icons.Outlined.Timeline, R.string.onb_what_title, R.string.onb_what_body, viewModel::next)
            OnboardingPage.EVIDENCE -> InfoPage(Icons.Outlined.Verified, R.string.onb_evidence_title, R.string.onb_evidence_body, viewModel::next) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    EvidenceChip(EvidenceClass.DIRECT)
                    EvidenceChip(EvidenceClass.INFERRED)
                }
            }
            OnboardingPage.PRIVACY -> InfoPage(Icons.Outlined.Shield, R.string.onb_privacy_title, R.string.onb_privacy_body, viewModel::next)
            OnboardingPage.CHOICE -> ChoicePage(state.busy, viewModel::tryDemo, viewModel::connect)
            OnboardingPage.PERMISSIONS -> PermissionPage(state.step, viewModel)
            OnboardingPage.FINISH -> FinishPage(state, viewModel)
        }
    }
}

@Composable
private fun PageColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.l),
    ) { content() }
}

@Composable
private fun InfoPage(
    icon: ImageVector,
    title: Int,
    body: Int,
    onNext: () -> Unit,
    extra: @Composable () -> Unit = {},
) = PageColumn {
    Spacer(Modifier.heightIn(min = Spacing.xxl))
    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
    Text(stringResource(title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
    Text(stringResource(body), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    extra()
    Spacer(Modifier.heightIn(min = Spacing.xl))
    Button(onClick = onNext, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch)) {
        Text(stringResource(R.string.action_next))
    }
}

@Composable
private fun ChoicePage(busy: Boolean, onDemo: () -> Unit, onConnect: () -> Unit) = PageColumn {
    Spacer(Modifier.heightIn(min = Spacing.xxl))
    Text(stringResource(R.string.onb_choice_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
    LCCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.onb_demo_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.onb_demo_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onDemo, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch)) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.onb_try_demo))
        }
    }
    LCCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.onb_connect_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.onb_connect_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = onConnect, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch)) {
            Text(stringResource(R.string.onb_connect))
        }
    }
}

@Composable
private fun PermissionPage(step: PermissionStep, viewModel: OnboardingViewModel) {
    val context = LocalContext.current
    val runtime = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        val partial = step == PermissionStep.PHOTOS && MediaPermissions.isPartialImageAccess(context)
        viewModel.stepDone(partialPhotos = partial)
    }
    val usage = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { viewModel.stepDone() }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            viewModel.addDocumentFolder(uri.toString())
        }
        viewModel.stepDone()
    }
    val (icon, title, reason) = when (step) {
        PermissionStep.PHOTOS -> Triple(Icons.Outlined.PhotoLibrary, R.string.perm_photos_title, R.string.perm_photos_reason)
        PermissionStep.AUDIO -> Triple(Icons.Outlined.Mic, R.string.perm_audio_title, R.string.perm_audio_reason)
        PermissionStep.CALENDAR -> Triple(Icons.Outlined.Event, R.string.perm_calendar_title, R.string.perm_calendar_reason)
        PermissionStep.USAGE -> Triple(Icons.Outlined.Apps, R.string.perm_usage_title, R.string.perm_usage_reason)
        PermissionStep.DOCUMENTS -> Triple(Icons.Outlined.FolderOpen, R.string.perm_docs_title, R.string.perm_docs_reason)
    }
    PageColumn {
        Text(
            stringResource(R.string.perm_progress, step.ordinal + 1, PermissionStep.entries.size),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
        Text(stringResource(title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text(stringResource(reason), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (step == PermissionStep.PHOTOS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Text(stringResource(R.string.perm_photos_partial_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.heightIn(min = Spacing.l))
        Button(
            onClick = {
                when (step) {
                    PermissionStep.PHOTOS -> runtime.launch(MediaPermissions.images.toTypedArray())
                    PermissionStep.AUDIO -> runtime.launch(MediaPermissions.audio.toTypedArray())
                    PermissionStep.CALENDAR -> runtime.launch(arrayOf(Manifest.permission.READ_CALENDAR))
                    PermissionStep.USAGE -> usage.launch(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    PermissionStep.DOCUMENTS -> folder.launch(null)
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch),
        ) {
            Text(stringResource(if (step == PermissionStep.DOCUMENTS) R.string.action_pick_folder else R.string.action_allow))
        }
        TextButton(onClick = { viewModel.stepDone() }, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch)) {
            Text(stringResource(R.string.action_skip))
        }
    }
}

@Composable
private fun FinishPage(state: OnboardingUiState, viewModel: OnboardingViewModel) = PageColumn {
    Spacer(Modifier.heightIn(min = Spacing.xxl))
    Text(stringResource(R.string.onb_finish_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
    if (state.partialPhotoAccess) {
        Text(stringResource(R.string.onb_partial_photos), style = MaterialTheme.typography.bodyMedium, color = LifeCacheTheme.colors.textSecondary)
    }
    LCCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(stringResource(R.string.snippets_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.snippets_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = state.snippets, onCheckedChange = viewModel::setSnippets)
        }
    }
    Button(onClick = viewModel::finishConnect, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch)) {
        Text(stringResource(R.string.action_start))
    }
}
