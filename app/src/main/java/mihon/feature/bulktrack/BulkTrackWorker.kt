package mihon.feature.bulktrack

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.NotificationHandler
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.util.system.cancelNotification
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notify
import eu.kanade.tachiyomi.util.system.setForegroundSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.app.di.AppGraph
import mihon.core.metro.metroGraph
import mihon.icons.materialsymbols.R as MaterialSymbolsR
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR

class BulkTrackWorker(context: Context, workerParams: WorkerParameters) : CoroutineWorker(context, workerParams) {

    private val graph: AppGraph = context.metroGraph()

    @Inject private lateinit var manager: BulkTrackManager

    init {
        graph.inject(this)
    }

    override suspend fun doWork(): Result {
        setForegroundSafely()
        return withContext(Dispatchers.IO) {
            manager.restore()
            try {
                if (manager.processPending(::showProgress)) showResult(manager.state.value)
                Result.success()
            } finally {
                applicationContext.cancelNotification(Notifications.ID_BULK_TRACK_PROGRESS)
            }
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        return ForegroundInfo(
            Notifications.ID_BULK_TRACK_PROGRESS,
            progressNotification(applicationContext.stringResource(MR.strings.bulk_track_title), 0, 0),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    private fun showProgress(state: BulkTrackManager.State) {
        val pending = state.entries.count {
            it.status == BulkTrackManager.Status.Searching || it.status == BulkTrackManager.Status.Queued
        }
        val adding = state.entries.none { it.status == BulkTrackManager.Status.Searching }
        val next = if (adding) BulkTrackManager.Status.Queued else BulkTrackManager.Status.Searching
        val text = applicationContext.stringResource(
            if (adding) MR.strings.bulk_track_notification_adding else MR.strings.bulk_track_notification_searching,
            state.entries.filter { it.status == next }
                .map { it.trackerId }
                .distinct()
                .mapNotNull { manager.tracker(it)?.name }
                .joinToString(),
            state.batch.size - pending,
            state.batch.size,
        )
        applicationContext.notify(
            Notifications.ID_BULK_TRACK_PROGRESS,
            progressNotification(text, state.batch.size - pending, state.batch.size),
        )
    }

    private fun progressNotification(text: String, done: Int, total: Int): Notification {
        return applicationContext.notificationBuilder(Notifications.CHANNEL_BULK_TRACK_PROGRESS) {
            setContentTitle(text)
            setSmallIcon(R.drawable.ic_mihon)
            setOngoing(true)
            setOnlyAlertOnce(true)
            setProgress(total, done, total == 0)
            setContentIntent(NotificationHandler.openBulkTrackingPendingActivity(applicationContext))
            addAction(
                MaterialSymbolsR.drawable.rounded_close,
                applicationContext.stringResource(MR.strings.action_cancel),
                NotificationReceiver.cancelBulkTrackingPendingBroadcast(applicationContext),
            )
        }.build()
    }

    private fun showResult(state: BulkTrackManager.State) {
        fun count(keys: Set<EntryKey>, status: BulkTrackManager.Status) =
            state.entries.count { it.key in keys && it.status == status }

        val text = if (state.addBatch.isNotEmpty()) {
            applicationContext.stringResource(
                MR.strings.bulk_track_result,
                count(state.addBatch, BulkTrackManager.Status.Tracked),
                count(state.addBatch, BulkTrackManager.Status.Failed),
            )
        } else {
            applicationContext.stringResource(
                MR.strings.bulk_track_search_result,
                count(state.batch, BulkTrackManager.Status.Matched),
                count(state.batch, BulkTrackManager.Status.Unmatched),
                count(state.batch, BulkTrackManager.Status.Failed),
            )
        }
        applicationContext.notify(Notifications.ID_BULK_TRACK_RESULT, Notifications.CHANNEL_BULK_TRACK_RESULT) {
            setContentTitle(applicationContext.stringResource(MR.strings.bulk_track_title))
            setContentText(text)
            setStyle(NotificationCompat.BigTextStyle().bigText(text))
            setSmallIcon(R.drawable.ic_mihon)
            setAutoCancel(true)
            setContentIntent(NotificationHandler.openBulkTrackingPendingActivity(applicationContext))
        }
    }

    companion object {
        fun enqueue(workManager: WorkManager, policy: ExistingWorkPolicy) {
            val request = OneTimeWorkRequestBuilder<BulkTrackWorker>().build()
            workManager.enqueueUniqueWork(BulkTrackManager.WORK_NAME, policy, request)
        }
    }
}
