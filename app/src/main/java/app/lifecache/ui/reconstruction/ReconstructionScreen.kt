package app.lifecache.ui.reconstruction

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifecache.R
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReconstructionScreen(onBack: () -> Unit, viewModel: ReconstructionViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(state.query?.text.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium) },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            windowInsets = WindowInsets(0),
        )
        ReconstructionContent(state, viewModel::editSpan, viewModel::setView, viewModel::select, Modifier.weight(1f))
    }
    EvidenceHost(state, viewModel)
}

@Composable
fun EvidenceHost(state: ReconstructionUiState, viewModel: ReconstructionViewModel) {
    val detail = state.evidence ?: return
    EvidenceSheet(
        detail = detail,
        zone = ZoneId.of(state.zoneId),
        onDismiss = { viewModel.select(null) },
        onConfirm = { viewModel.confirm(detail.event) },
        onReject = { viewModel.reject(detail.event) },
        onRename = { label, placeId -> viewModel.rename(detail.event, label, placeId) },
        onResolve = viewModel::resolve,
    )
}
