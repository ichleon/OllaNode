package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.OllaNodeApp
import com.example.R
import com.example.data.model.DownloadProgress
import com.example.engine.DownloadEvent
import com.example.ui.formatBytes
import com.example.ui.formatDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class ModelDownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private var progressObserverJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var lastNotificationUpdateMs: Long = 0L

    private val container: AppContainer
        get() = (application as OllaNodeApp).container

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startProgressObserver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_DOWNLOAD -> {
                val tag = intent.getStringExtra(EXTRA_TAG)?.trim().orEmpty()
                val url = intent.getStringExtra(EXTRA_URL)?.trim().orEmpty()
                val fileName = intent.getStringExtra(EXTRA_FILE_NAME)?.trim().orEmpty()
                val family = intent.getStringExtra(EXTRA_FAMILY)?.trim().orEmpty()
                val paramSize = intent.getStringExtra(EXTRA_PARAM_SIZE)?.trim().orEmpty()
                val quant = intent.getStringExtra(EXTRA_QUANTIZATION)?.trim().orEmpty()

                if (tag.isBlank() || url.isBlank() || fileName.isBlank()) {
                    if (activeJobs.isEmpty()) stopSelfSafely(startId)
                    return START_NOT_STICKY
                }

                startForegroundSafe(
                    buildProgressNotification(
                        title = "Lade $tag",
                        content = getString(R.string.notif_dl_preparing),
                        progressPercent = -1,
                        cancelTag = tag,
                        cancelAll = false
                    )
                )
                acquirePowerLocks()
                launchDownloadJob(
                    tag = tag,
                    url = url,
                    fileName = fileName,
                    family = family,
                    parameterSize = paramSize,
                    quantization = quant
                )
            }

            ACTION_CANCEL_DOWNLOAD -> {
                val tag = intent.getStringExtra(EXTRA_TAG)?.trim().orEmpty()
                if (tag.isNotBlank()) {
                    container.downloadManager.cancelDownload(tag, deletePartial = true)
                    activeJobs.remove(tag)?.cancel()
                }
                if (activeJobs.isEmpty()) {
                    stopSelfSafely()
                } else {
                    refreshProgressNotification(force = true)
                }
            }

            ACTION_CANCEL_ALL -> {
                container.downloadManager.cancelAllDownloads(deletePartial = true)
                activeJobs.values.forEach { it.cancel() }
                activeJobs.clear()
                stopSelfSafely()
            }

            else -> {
                if (activeJobs.isEmpty()) stopSelfSafely(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep active downloads running when the user swipes the app away from Recents.
        if (activeJobs.isNotEmpty()) {
            Log.i(TAG, "Task removed — keeping ${activeJobs.size} model download(s) running in background.")
            refreshProgressNotification(force = true)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "dataSync FGS timeout reached (type=$fgsType); preserving partial files for resume.")
        val tags = activeJobs.keys.toList()
        container.downloadManager.cancelAllDownloads(deletePartial = false)
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        tags.forEach { tag ->
            postResultNotification(
                tag = tag,
                title = getString(R.string.notif_dl_error_title),
                body = "$tag pausiert (Zeitlimit). Tippe zum Fortsetzen."
            )
        }
        stopSelfSafely(startId)
    }

    override fun onDestroy() {
        releasePowerLocks()
        progressObserverJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun launchDownloadJob(
        tag: String,
        url: String,
        fileName: String,
        family: String,
        parameterSize: String,
        quantization: String
    ) {
        if (activeJobs.containsKey(tag) || container.downloadManager.isDownloading(tag)) {
            Log.i(TAG, "Download already active for $tag")
            return
        }

        val job = serviceScope.launch {
            container.downloadManager.downloadGguf(
                tag = tag,
                url = url,
                fileName = fileName,
                family = family,
                parameterSize = parameterSize,
                quantization = quantization
            )
        }

        activeJobs[tag] = job
        job.invokeOnCompletion {
            activeJobs.remove(tag)
            if (activeJobs.isEmpty()) {
                stopSelfSafely()
            } else {
                refreshProgressNotification(force = true)
            }
        }
    }

    private fun startProgressObserver() {
        progressObserverJob?.cancel()
        progressObserverJob = serviceScope.launch {
            var lastSnapshot: Map<String, DownloadProgress> = emptyMap()
            launch {
                container.downloadManager.events.collect { event ->
                    when (event) {
                        is DownloadEvent.Completed -> {
                            container.repository.upsertModel(event.model)
                            container.refreshRuntimeSnapshotAsync()
                            postResultNotification(
                                tag = event.model.name,
                                title = getString(R.string.notif_dl_done_title),
                                body = "${event.model.name} (${formatBytes(event.model.sizeBytes)}) bereit zum Laden."
                            )
                        }

                        is DownloadEvent.Failed -> {
                            val hint = if (event.partialPreserved) " · Fortschritt gespeichert" else ""
                            postResultNotification(
                                tag = event.tag,
                                title = getString(R.string.notif_dl_error_title),
                                body = "${event.tag}: ${event.message}$hint"
                            )
                        }

                        is DownloadEvent.Cancelled -> {
                            Log.i(TAG, "Download explicitly cancelled for ${event.tag}")
                        }
                    }
                }
            }
            launch {
                container.downloadManager.activeDownloads.collect { map ->
                    lastSnapshot = map
                    if (map.isNotEmpty() && activeJobs.isNotEmpty()) {
                        refreshProgressNotification(force = false, snapshot = map)
                    }
                }
            }
            while (isActive) {
                delay(1000L)
                if (lastSnapshot.isNotEmpty() && activeJobs.isNotEmpty()) {
                    refreshProgressNotification(force = true, snapshot = lastSnapshot)
                }
            }
        }
    }

    private fun refreshProgressNotification(
        force: Boolean,
        snapshot: Map<String, DownloadProgress> = container.downloadManager.activeDownloads.value
    ) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotificationUpdateMs < 900L) return
        if (snapshot.isEmpty()) return
        lastNotificationUpdateMs = now

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val items = snapshot.values.toList()
        val notification = if (items.size == 1) {
            val dl = items.first()
            val percent = if (dl.totalBytes > 0L) (dl.fraction * 100f).toInt().coerceIn(0, 100) else -1
            val eta = if (dl.totalBytes > 0L && dl.bytesPerSecond > 0L) {
                val remSec = ((dl.totalBytes - dl.downloadedBytes).coerceAtLeast(0L) / dl.bytesPerSecond)
                " · noch ${formatDuration(remSec)}"
            } else {
                ""
            }
            val sizeText = if (dl.totalBytes > 0L) {
                "${formatBytes(dl.downloadedBytes)} / ${formatBytes(dl.totalBytes)}"
            } else {
                formatBytes(dl.downloadedBytes)
            }
            val speedText = if (dl.bytesPerSecond > 0L) " · ${formatBytes(dl.bytesPerSecond)}/s" else ""
            buildProgressNotification(
                title = if (percent >= 0) "Lade ${dl.tag} ($percent%)" else "Lade ${dl.tag}",
                content = "$sizeText$speedText$eta",
                progressPercent = percent,
                cancelTag = dl.tag,
                cancelAll = false
            )
        } else {
            val downloadedSum = items.sumOf { it.downloadedBytes }
            val totalSum = items.sumOf { it.totalBytes }
            val speedSum = items.sumOf { it.bytesPerSecond }
            val allKnownTotals = items.all { it.totalBytes > 0L } && totalSum > 0L
            val percent = if (allKnownTotals) ((downloadedSum.toDouble() / totalSum.toDouble()) * 100.0).toInt().coerceIn(0, 100) else -1
            val sizeText = if (allKnownTotals) {
                "${formatBytes(downloadedSum)} / ${formatBytes(totalSum)}"
            } else {
                formatBytes(downloadedSum)
            }
            val speedText = if (speedSum > 0L) " · ${formatBytes(speedSum)}/s" else ""
            buildProgressNotification(
                title = "${items.size} Modell-Downloads aktiv",
                content = "$sizeText$speedText",
                progressPercent = percent,
                cancelTag = null,
                cancelAll = true
            )
        }
        nm.notify(NOTIFICATION_ID, notification)
    }

    private fun buildProgressNotification(
        title: String,
        content: String,
        progressPercent: Int,
        cancelTag: String?,
        cancelAll: Boolean
    ): Notification {
        val openPending = buildOpenModelsPendingIntent(requestCode = 200)

        val cancelIntent = Intent(this, ModelDownloadForegroundService::class.java).apply {
            if (cancelAll || cancelTag.isNullOrBlank()) {
                action = ACTION_CANCEL_ALL
            } else {
                action = ACTION_CANCEL_DOWNLOAD
                putExtra(EXTRA_TAG, cancelTag)
            }
        }
        val cancelPending = PendingIntent.getService(
            this,
            if (cancelAll) 202 else 201,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(
                0,
                if (cancelAll) getString(R.string.notif_dl_cancel_all) else getString(R.string.models_cancel),
                cancelPending
            )

        if (progressPercent in 0..100) {
            builder.setProgress(100, progressPercent, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun postResultNotification(tag: String, title: String, body: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notifId = RESULT_NOTIFICATION_BASE_ID + (tag.hashCode() and 0x7FFF)
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(buildOpenModelsPendingIntent(requestCode = notifId))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        nm.notify(notifId, notification)
    }

    private fun buildOpenModelsPendingIntent(requestCode: Int): PendingIntent {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, TAB_MODELS)
        }
        return PendingIntent.getActivity(
            this,
            requestCode,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun startForegroundSafe(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopSelfSafely(startId: Int? = null) {
        releasePowerLocks()
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (startId != null) stopSelf(startId) else stopSelf()
    }

    private fun acquirePowerLocks() {
        if (wakeLock?.isHeld != true) {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OllaNode::DownloadWakeLock")?.apply {
                setReferenceCounted(false)
                acquire(6L * 60L * 60L * 1000L) // bounded 6h safety timeout matching dataSync cap
            }
        }
        if (wifiLock?.isHeld != true) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm?.createWifiLock(mode, "OllaNode::DownloadWifiLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releasePowerLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wakeLock = null
        wifiLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_dl_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_dl_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val TAG = "ModelDownloadFGService"
        const val CHANNEL_ID = "ollanode_download_channel"
        const val NOTIFICATION_ID = 11435
        private const val RESULT_NOTIFICATION_BASE_ID = 12000

        const val ACTION_START_DOWNLOAD = "com.example.action.START_MODEL_DOWNLOAD"
        const val ACTION_CANCEL_DOWNLOAD = "com.example.action.CANCEL_MODEL_DOWNLOAD"
        const val ACTION_CANCEL_ALL = "com.example.action.CANCEL_ALL_MODEL_DOWNLOADS"

        const val EXTRA_TAG = "extra_tag"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_FILE_NAME = "extra_file_name"
        const val EXTRA_FAMILY = "extra_family"
        const val EXTRA_PARAM_SIZE = "extra_param_size"
        const val EXTRA_QUANTIZATION = "extra_quantization"

        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val TAB_MODELS = "models"
    }
}
