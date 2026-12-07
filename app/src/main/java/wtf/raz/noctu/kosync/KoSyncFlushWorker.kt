package wtf.raz.noctu.kosync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import wtf.raz.noctu.NoctuApplication

/** Drains offline `kosync` progress updates once network connectivity returns. */
class KoSyncFlushWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? NoctuApplication ?: return Result.failure()
        val remaining = app.container.koSyncCoordinator.flushOfflineQueue()
        return if (remaining == 0) {
            Result.success()
        } else {
            Result.retry()
        }
    }
}
