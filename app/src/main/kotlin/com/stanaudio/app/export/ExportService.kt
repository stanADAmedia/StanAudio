package com.stanaudio.app.export

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.stanaudio.app.MainActivity
import com.stanaudio.app.R
import com.stanaudio.core.model.ExportSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * Foreground service that keeps an export running while the app is in the background (FR-X7),
 * with a progress notification and a Cancel action.
 */
class ExportService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            job?.cancel()
            return START_NOT_STICKY
        }
        val projectId = intent?.getStringExtra(EXTRA_PROJECT) ?: return START_NOT_STICKY.also { stopSelf() }
        val settings = intent.getStringExtra(EXTRA_SETTINGS)?.let { json.decodeFromString(ExportSettings.serializer(), it) }
            ?: ExportSettings()
        val destination = intent.data
        ensureChannel()
        ServiceCompat.startForeground(this, NOTIFICATION_ID, progressNotification(null, 0f), foregroundType())
        if (job?.isActive == true) return START_NOT_STICKY
        job = scope.launch {
            val updates = launch {
                ExportCenter.state.collectLatest { s ->
                    if (s is ExportState.Running) notify(progressNotification(s.projectName, s.fraction))
                }
            }
            val result = runCatching { ExportCenter.run(applicationContext, ExportRequest(projectId, settings, destination)) }.getOrNull()
            updates.cancel()
            ServiceCompat.stopForeground(this@ExportService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            when (result) {
                is ExportState.Done -> notify(doneNotification(result), DONE_ID)
                is ExportState.Failed -> notify(failedNotification(), DONE_ID)
                else -> Unit // cancelled
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun foregroundType(): Int = when {
        Build.VERSION.SDK_INT >= 35 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        else -> 0
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.export_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun progressNotification(projectName: String?, fraction: Float): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.export_running))
            .setContentText(projectName)
            .setProgress(1000, (fraction * 1000).toInt(), projectName == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp())
            .addAction(
                0, getString(R.string.action_cancel),
                PendingIntent.getService(this, 1, Intent(this, ExportService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE),
            )
            .build()

    private fun doneNotification(done: ExportState.Done): Notification {
        val open = Intent(Intent.ACTION_VIEW).setDataAndType(done.uri, done.mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.export_done))
            .setContentText(done.fileName)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(this, 2, Intent.createChooser(open, null), PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    private fun failedNotification(): Notification = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(getString(R.string.export_failed))
        .setAutoCancel(true)
        .setContentIntent(openApp())
        .build()

    private fun notify(notification: Notification, id: Int = NOTIFICATION_ID) {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT < 33 || manager.areNotificationsEnabled()) manager.notify(id, notification)
    }

    companion object {
        private const val CHANNEL = "export"
        private const val NOTIFICATION_ID = 1
        private const val DONE_ID = 2
        private const val ACTION_CANCEL = "com.stanaudio.app.export.CANCEL"
        private const val EXTRA_PROJECT = "project"
        private const val EXTRA_SETTINGS = "settings"
        private val json = Json { ignoreUnknownKeys = true }

        fun start(context: Context, request: ExportRequest) {
            val intent = Intent(context, ExportService::class.java)
                .putExtra(EXTRA_PROJECT, request.projectId)
                .putExtra(EXTRA_SETTINGS, json.encodeToString(ExportSettings.serializer(), request.settings))
            request.destination?.let { intent.setData(it).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancel(context: Context) {
            context.startService(Intent(context, ExportService::class.java).setAction(ACTION_CANCEL))
        }
    }
}
