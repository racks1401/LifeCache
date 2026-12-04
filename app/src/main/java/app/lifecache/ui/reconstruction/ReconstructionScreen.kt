package app.lifecache.ui.reconstruction

import android.content.ClipData
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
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
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val result = state.result
    val headings = result?.let {
        ReportHeadings(interpretation(it.query), summaryHeadline(it), summarySentence(it, ZoneId.of(state.zoneId)))
    }
    val chooserTitle = stringResource(R.string.report_share)
    LaunchedEffect(viewModel) {
        viewModel.exported.collect { uri ->
            if (uri == null) {
                Toast.makeText(context, R.string.report_failed, Toast.LENGTH_LONG).show()
            } else {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri(null, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, chooserTitle))
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(state.query?.text.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium) },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            windowInsets = WindowInsets(0),
            actions = {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.cd_more)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.report_export)) },
                            enabled = headings != null,
                            onClick = {
                                menu = false
                                if (result != null && headings != null) {
                                    viewModel.export(ReportBuilder.build(context, result, headings, ZoneId.of(state.zoneId)))
                                }
                            },
                        )
                    }
                }
            },
        )
        ReconstructionContent(
            state, viewModel::editSpan, viewModel::setView, viewModel::select, Modifier.weight(1f), onRetry = viewModel::retry,
        )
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
