package app.lifecache.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lifecache.data.repo.EvidenceDetail
import app.lifecache.domain.model.Event
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.InferenceRule
import app.lifecache.domain.model.PipelineConfig
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.pipeline.ConfidenceScorer
import app.lifecache.domain.pipeline.InferenceExplanation
import app.lifecache.domain.pipeline.ScoreBreakdown
import app.lifecache.domain.query.ParsedQuery
import app.lifecache.domain.query.QuerySpan
import app.lifecache.domain.query.QueryEngine
import app.lifecache.domain.query.ReconstructionInput
import app.lifecache.domain.model.TimeRange
import app.lifecache.ui.ask.AskContent
import app.lifecache.ui.ask.AskUiState
import app.lifecache.ui.ask.Suggestion
import app.lifecache.ui.reconstruction.EvidenceSheet
import app.lifecache.ui.reconstruction.ReconstructionContent
import app.lifecache.ui.reconstruction.ReconstructionUiState
import app.lifecache.ui.theme.LifeCacheTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class ReconstructionSmokeTest {
    @get:Rule val rule = createComposeRule()

    private val zone = ZoneId.of("Asia/Kolkata")
    private val day = LocalDate.of(2026, 11, 26)
    private fun at(h: Int, m: Int) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    private val inferred = Event(
        id = 2, kind = EventKind.MOMENT, parentId = null, startMs = at(10, 0), endMs = at(10, 30), placeId = null,
        label = "Likely: Project Presentation", evidenceClass = EvidenceClass.INFERRED, confidence = 0.70,
        ruleId = InferenceRule.R1_PLANNED_AND_PRESENT,
        explanation = InferenceExplanation(InferenceRule.R1_PLANNED_AND_PRESENT, listOf("Your calendar had Project Presentation."), "A photo from the activity.").encode(),
        breakdownJson = ConfidenceScorer.encode(ScoreBreakdown(emptyList(), 0.8, 0.0, 1.0, 0.7, rule = InferenceRule.R1_PLANNED_AND_PRESENT, ruleTrust = 1.0, cap = 0.7)),
        userConfirmed = false, hidden = false, provenance = Provenance.DEMO, dayKey = day.toString(), key = "i:R1:1:2",
    )
    private val direct = inferred.copy(
        id = 1, kind = EventKind.EPISODE, startMs = at(9, 12), endMs = at(11, 15), label = "Stay at Seminar Hall",
        evidenceClass = EvidenceClass.DIRECT, confidence = 0.9, ruleId = null, explanation = "", key = "s:1",
    )

    private fun state(): ReconstructionUiState {
        val span = QuerySpan(day, day)
        val range = TimeRange.ofDay(day, zone)
        val query = ParsedQuery("last Thursday", range, span, emptyList(), null, emptyList())
        val result = QueryEngine(PipelineConfig()).reconstruct(
            ReconstructionInput(query, listOf(direct, inferred), emptyMap(), emptyList(), emptyMap(), range.endMs),
        )
        return ReconstructionUiState(query = query, result = result, zoneId = zone.id)
    }

    @Test fun askScreenRenders() {
        rule.setContent {
            LifeCacheTheme { AskContent(AskUiState(suggestions = listOf(Suggestion.Yesterday), recent = listOf("last Thursday")), onSubmit = {}) }
        }
        rule.onNodeWithText("What happened?").assertIsDisplayed()
        rule.onNodeWithText("Yesterday").assertIsDisplayed()
        rule.onNodeWithText("last Thursday").assertIsDisplayed()
    }

    @Test fun resultShowsInferredItemAndNoEvidence() {
        rule.setContent { LifeCacheTheme { ReconstructionContent(state(), {}, {}, {}) } }
        rule.onNodeWithText("Thu 26 Nov 2026, whole day", substring = true).assertIsDisplayed()
        val list = rule.onNode(hasScrollToNodeAction())
        list.performScrollToNode(hasContentDescription("Likely: Project Presentation", substring = true))
        rule.onNode(hasContentDescription("Inferred", substring = true)).assertIsDisplayed()
        list.performScrollToNode(hasContentDescription("No evidence from", substring = true))
        rule.onAllNodes(hasContentDescription("No evidence from", substring = true))[0].assertIsDisplayed()
    }

    @Test fun evidenceSheetExplainsTheInference() {
        rule.setContent {
            LifeCacheTheme {
                EvidenceSheet(EvidenceDetail(inferred, emptyList(), emptyList(), emptyList(), emptyList(), null), zone, {}, {}, {}, { _, _ -> }, { _, _ -> })
            }
        }
        rule.onNodeWithText("How this was inferred").assertIsDisplayed()
        rule.onNodeWithText("1. Your calendar had Project Presentation.").assertIsDisplayed()
        rule.onNodeWithText("What would confirm it").performScrollTo().assertIsDisplayed()
    }
}
