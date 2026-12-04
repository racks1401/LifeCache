package app.lifecache.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.lifecache.core.logging.Logger
import app.lifecache.data.repo.PipelineRepository
import app.lifecache.domain.model.DataMode
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class PipelineWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val pipeline: PipelineRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        for (mode in DataMode.entries) {
            val t = pipeline.run(mode)
            Logger.d("Pipeline $mode: ${t.daysProcessed}/${t.daysTotal} days rebuilt, ${t.events} events, ${t.places} places")
        }
        return Result.success()
    }
}
