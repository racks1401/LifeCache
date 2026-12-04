package app.lifecache.ui.evaluation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifecache.R
import app.lifecache.domain.eval.EvaluationReport
import app.lifecache.domain.eval.Metric
import app.lifecache.domain.eval.ReliabilityBin
import app.lifecache.ui.components.LCCard
import app.lifecache.ui.components.SectionHeader
import app.lifecache.ui.theme.LifeCacheTheme
import app.lifecache.ui.theme.Spacing
import app.lifecache.ui.theme.TimeTextStyle
import java.util.Locale

@Composable
fun EvaluationScreen(onBack: () -> Unit, viewModel: EvaluationViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
            Text(stringResource(R.string.evaluation_title), style = MaterialTheme.typography.titleLarge)
        }
        Text(stringResource(R.string.evaluation_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = viewModel::run, enabled = !state.running, modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouch)) {
            Text(stringResource(if (state.report == null) R.string.evaluation_run else R.string.evaluation_rerun))
        }
        if (state.running) {
            LinearProgressIndicator(
                progress = { if (state.total == 0) 0f else state.done.toFloat() / state.total },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (state.failed) Text(stringResource(R.string.evaluation_failed), color = LifeCacheTheme.colors.conflict)
        val report = state.report
        if (report == null && !state.running) {
            Text(stringResource(R.string.evaluation_empty), style = MaterialTheme.typography.bodySmall)
        }
        report?.let { Results(it) }
    }
}

@Composable
private fun Results(report: EvaluationReport) {
    Text(
        stringResource(R.string.evaluation_basis, report.seeds, report.truthEvents, report.predictions, report.injected),
        style = MaterialTheme.typography.bodySmall,
    )
    Metric.entries.forEach { MetricCard(it, report) }
    SectionHeader(stringResource(R.string.evaluation_reliability))
    Reliability(report.reliability)
}

@Composable
private fun MetricCard(metric: Metric, report: EvaluationReport) {
    val name = stringResource(
        when (metric) {
            Metric.EVENT_RECALL -> R.string.metric_recall
            Metric.EVENT_PRECISION -> R.string.metric_precision
            Metric.BOUNDARY_ERROR_MIN -> R.string.metric_boundary
            Metric.INFERENCE_PRECISION -> R.string.metric_inference
            Metric.CALIBRATION_ECE -> R.string.metric_ece
            Metric.CONTRADICTION_RECALL -> R.string.metric_contradiction
        },
    )
    val value = String.format(Locale.US, "%.2f", report.values.getValue(metric))
    val target = stringResource(
        if (metric.higherIsBetter) R.string.evaluation_at_least else R.string.evaluation_at_most,
        String.format(Locale.US, "%.2f", metric.target),
    )
    val passes = report.passes(metric)
    LCCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.bodyMedium)
                Text(target, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(value, style = TimeTextStyle)
                Text(
                    stringResource(if (passes) R.string.evaluation_met else R.string.evaluation_missed),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (passes) LifeCacheTheme.colors.direct else LifeCacheTheme.colors.conflict,
                )
            }
        }
    }
}

@Composable
private fun Reliability(bins: List<ReliabilityBin>) {
    val direct = LifeCacheTheme.colors.direct
    val line = MaterialTheme.colorScheme.outline
    val rows = bins.filter { it.count > 0 }
    val spoken = rows.map {
        stringResource(R.string.evaluation_bin, (it.from * 100).toInt(), (it.to * 100).toInt(), (it.accuracy * 100).toInt(), it.count)
    }
    val description = spoken.joinToString(". ")
    Canvas(Modifier.fillMaxWidth().height(160.dp).semantics { contentDescription = description }) {
        val w = size.width / bins.size
        bins.forEachIndexed { i, bin ->
            if (bin.count > 0) {
                val h = (bin.accuracy * size.height).toFloat()
                drawRect(direct, Offset(i * w + 4f, size.height - h), Size(w - 8f, h))
            }
        }
        // Perfect calibration would put every bar top on this line.
        drawLine(line, Offset(0f, size.height), Offset(size.width, 0f), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
    }
    spoken.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}
