package app.lifecache.ui.evaluation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.lifecache.core.logging.Logger
import app.lifecache.domain.eval.EvaluationReport
import app.lifecache.domain.eval.Evaluator
import app.lifecache.domain.model.PipelineConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class EvaluationUiState(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val report: EvaluationReport? = null,
    val failed: Boolean = false,
)

@HiltViewModel
class EvaluationViewModel @Inject constructor(private val config: PipelineConfig) : ViewModel() {
    private val mutable = MutableStateFlow(EvaluationUiState())
    val state: StateFlow<EvaluationUiState> = mutable.asStateFlow()

    fun run() {
        if (mutable.value.running) return
        mutable.value = EvaluationUiState(running = true)
        viewModelScope.launch {
            try {
                val report = withContext(Dispatchers.Default) {
                    Evaluator(config).run { done, total -> mutable.update { it.copy(done = done, total = total) } }
                }
                mutable.update { it.copy(running = false, report = report) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w("Evaluation failed", e)
                mutable.update { it.copy(running = false, failed = true) }
            }
        }
    }
}
