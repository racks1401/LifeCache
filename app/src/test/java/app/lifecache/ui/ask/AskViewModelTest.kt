package app.lifecache.ui.ask

import app.cash.turbine.test
import app.lifecache.core.time.Clock
import app.lifecache.data.db.SignalDao
import app.lifecache.data.repo.ReconstructionRepository
import app.lifecache.data.repo.Settings
import app.lifecache.data.repo.SettingsRepository
import app.lifecache.domain.model.DataMode
import app.lifecache.domain.pipeline.PipelineRunner
import app.lifecache.domain.pipeline.PipelineTrace
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class AskViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val hero = "What happened during my college presentation last Thursday?"

    // Virtual time drives the clock so the 400 ms minimum display can be checked.
    private val clock = object : Clock {
        override fun nowMs(): Long = scope.testScheduler.currentTime
        override fun zone(): ZoneId = ZoneId.of("Asia/Kolkata")
    }

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun heroQuestionRunsTheStagesThenNavigates() = scope.runTest {
        val settingsFlow = MutableStateFlow(Settings(dataMode = DataMode.DEMO))
        val settings = mockk<SettingsRepository> {
            every { settings } returns settingsFlow
            coEvery { addRecentQuestion(any()) } coAnswers {
                settingsFlow.value = settingsFlow.value.copy(recentQuestions = listOf(firstArg()))
                mockk(relaxed = true)
            }
        }
        val dao = mockk<SignalDao> {
            every { countBySource(any()) } returns flowOf(emptyList())
            every { daySourceRows(any(), any(), any()) } returns flowOf(emptyList())
        }
        val repo = mockk<ReconstructionRepository> {
            coEvery { refresh(DataMode.DEMO, any()) } coAnswers {
                val onStage = secondArg<(String) -> Unit>()
                PipelineRunner.PROGRESS.forEach { onStage(it) }
                PipelineTrace(daysTotal = 5, daysSkipped = 5)
            }
        }
        val vm = AskViewModel(repo, settings, dao, clock)
        val navigated = mutableListOf<String>()
        backgroundScope.launch { vm.navigate.collect { navigated += it } }

        vm.state.test {
            assertFalse(awaitItem().running)
            vm.submit(hero)
            advanceUntilIdle()
            val seen = cancelAndConsumeRemainingEvents().mapNotNull { (it as? app.cash.turbine.Event.Item)?.value }
            val running = seen.indexOfFirst { it.running && it.stagesDone == PipelineRunner.PROGRESS.toSet() }
            assertTrue("states: $seen", running >= 0)
            val last = seen.last()
            assertFalse(last.running)
            assertTrue(seen.indexOf(last) > running)
            assertEquals(listOf(hero), last.recent)
        }
        assertEquals(listOf(hero), navigated)
        assertTrue("held for the minimum display", scope.testScheduler.currentTime >= AskViewModel.MIN_DISPLAY_MS)
        coVerify(exactly = 1) { repo.refresh(DataMode.DEMO, any()) }
    }

    @Test fun blankQuestionDoesNothing() = scope.runTest {
        val settings = mockk<SettingsRepository> { every { settings } returns MutableStateFlow(Settings()) }
        val dao = mockk<SignalDao>(relaxed = true)
        val repo = mockk<ReconstructionRepository>(relaxed = true)
        val vm = AskViewModel(repo, settings, dao, clock)
        vm.submit("   ")
        advanceUntilIdle()
        coVerify(exactly = 0) { repo.refresh(any(), any()) }
    }
}
