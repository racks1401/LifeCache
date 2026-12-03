package app.lifecache.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import app.lifecache.R
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeRange
import app.lifecache.ui.theme.LifeCacheTheme
import app.lifecache.ui.theme.Spacing

/** All shared components on one surface. Used by previews and the theme smoke test. */
@Composable
fun ComponentGallery(modifier: Modifier = Modifier) {
    val hour = 3_600_000L
    Column(
        modifier.background(MaterialTheme.colorScheme.background).padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        SectionHeader(stringResource(R.string.gallery_title))
        LCCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.gallery_sample_place), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                EvidenceChip(EvidenceClass.DIRECT)
                EvidenceChip(EvidenceClass.INFERRED)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                ConfidencePill(0.86, EvidenceClass.DIRECT)
                ConfidencePill(0.62, EvidenceClass.INFERRED)
                ConfidencePill(0.31, EvidenceClass.DIRECT)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l)) {
            ConfidenceRing(0.86, EvidenceClass.DIRECT)
            ConfidenceRing(0.62, EvidenceClass.INFERRED)
            DemoThumbnail(SourceType.PHOTO, "a", size = 56.dp)
            DemoThumbnail(SourceType.SCREENSHOT, "b", size = 56.dp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
            SourceType.entries.forEach { SourceIcon(it) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            SourceStatus.entries.forEach { StatusChip(it) }
        }
        HatchedBox(Modifier.fillMaxWidth().height(40.dp))
        CoverageBar(
            range = TimeRange(0, 24 * hour),
            direct = listOf(TimeRange(0, 9 * hour), TimeRange(11 * hour, 12 * hour), TimeRange(17 * hour, 24 * hour)),
            inferred = listOf(TimeRange(9 * hour, 11 * hour)),
            unknown = listOf(TimeRange(12 * hour, 17 * hour)),
        )
    }
}

@Preview(name = "Dark", widthDp = 380)
@Composable
private fun GalleryDarkPreview() {
    LifeCacheTheme(darkTheme = true) { ComponentGallery() }
}

@Preview(name = "Light", widthDp = 380)
@Composable
private fun GalleryLightPreview() {
    LifeCacheTheme(darkTheme = false) { ComponentGallery() }
}
