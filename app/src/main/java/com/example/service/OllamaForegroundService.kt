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
import com.example.data.model.ServerStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class OllamaForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var startedAtMs: Long = 0L

    private val container: AppContainer
        get() = (application as OllaNodeApp).container

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServerInternal()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_RESTART -> {
                startForegroundSafe(buildNotification(getString(R.string.notif_title_starting), "Port wird neu gebunden…"))
                restartServerInternal()
            }

            ACTION_SYNC_LOCKS -> {
                syncPowerLocks()
                container.refreshRuntimeSnapshot()
                updateNotification()
            }

            ACTION_START, null -> {
                // null action happens when Android restarts a START_STICKY service after process kill
                if (intent == null && !container.settingsStore.current.serverShouldRun) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundSafe(buildNotification(getString(R.string.notif_title_starting), "HTTP-Server wird initialisiert…"))
                if (!container.httpServer.isRunning) {
                    startServerInternal()
                } else {
                    syncPowerLocks()
                    updateNotification()
                }
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep the Ollama-compatible HTTP server alive when the user swipes the app from Recents.
        if (container.settingsStore.current.serverShouldRun && container.httpServer.isRunning) {
            Log.i(TAG, "Task removed — keeping OllamaForegroundService running in background.")
            updateNotification()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timeout triggered by OS for type=$fgsType")
        stopServerInternal()
        stopSelf(startId)
    }

    override fun onDestroy() {
        releasePowerLocks()
        monitorJob?.cancel()
        serviceScope.cancel()
        if (!container.settingsStore.current.serverShouldRun) {
            container.httpServer.stop()
            container.updateRuntimeState {
                it.copy(
                    status = ServerStatus.STOPPED,
                    uptimeSeconds = 0L,
                    activeRequests = 0,
                    wakeLockActive = false,
                    wifiLockActive = false
                )
            }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startServerInternal() {
        val settings = container.settingsStore.current
        container.updateRuntimeState {
            it.copy(
                status = ServerStatus.STARTING,
                port = settings.port,
                bindAllInterfaces = settings.bindAllInterfaces,
                boundEndpoint = null,
                localSelfCheckOk = null,
                lanSelfCheckResult = null,
                errorMessage = null
            )
        }

        serviceScope.launch(Dispatchers.IO) {
            container.networkInfo.refresh()
            val detectedLanIp = container.networkInfo.snapshot.value.localIp
            val targetLanIp = settings.manualBindIp.trim().ifBlank { detectedLanIp }
            val startResult = container.httpServer.start(
                bindAllInterfaces = settings.bindAllInterfaces,
                port = settings.port,
                preferredLanIp = targetLanIp
            )
            if (startResult.isSuccess) {
                val endpoint = startResult.getOrNull()
                container.refreshRuntimeSnapshot()
                val loopRes = container.httpServer.selfCheckHost("127.0.0.1", settings.port)
                val lanRes = if (settings.bindAllInterfaces && targetLanIp != "127.0.0.1") {
                    container.httpServer.selfCheckHost(targetLanIp, settings.port)
                } else {
                    null
                }
                val selfOk = loopRes.isSuccess
                val lanText = when {
                    !settings.bindAllInterfaces -> "Deaktiviert (nur 127.0.0.1)"
                    targetLanIp == "127.0.0.1" -> "Keine WLAN-/Hotspot-IP gefunden"
                    lanRes == null -> "Übersprungen"
                    lanRes.isSuccess -> "OK (${lanRes.getOrNull()} ms)"
                    else -> "Blockiert: ${lanRes.exceptionOrNull()?.message ?: "Timeout"}"
                }
                startedAtMs = System.currentTimeMillis()
                syncPowerLocks()
                container.updateRuntimeState {
                    it.copy(
                        status = ServerStatus.RUNNING,
                        boundEndpoint = endpoint,
                        localSelfCheckOk = selfOk,
                        lanSelfCheckResult = lanText,
                        uptimeSeconds = 0L,
                        errorMessage = if (selfOk) null else "Lokaler Selbsttest fehlgeschlagen"
                    )
                }
                startMonitorLoop()
                updateNotification()
            } else {
                val errMsg = startResult.exceptionOrNull()?.message
                    ?: "Port ${settings.port} konnte nicht geöffnet werden"
                Log.e(TAG, "Failed to start HTTP server: $errMsg")
                releasePowerLocks()
                container.settingsStore.setServerShouldRun(false)
                container.updateRuntimeState {
                    it.copy(
                        status = ServerStatus.ERROR,
                        boundEndpoint = null,
                        localSelfCheckOk = false,
                        lanSelfCheckResult = null,
                        errorMessage = errMsg,
                        wakeLockActive = false,
                        wifiLockActive = false
                    )
                }
                updateNotification()
                monitorJob?.cancel()
            }
        }
    }

    private fun restartServerInternal() {
        serviceScope.launch(Dispatchers.IO) {
            container.httpServer.stop()
            releasePowerLocks()
            startServerInternal()
        }
    }

    private fun stopServerInternal() {
        monitorJob?.cancel()
        monitorJob = null
        container.httpServer.stop()
        releasePowerLocks()
        container.settingsStore.setServerShouldRun(false)
        container.updateRuntimeState {
            it.copy(
                status = ServerStatus.STOPPED,
                boundEndpoint = null,
                localSelfCheckOk = null,
                lanSelfCheckResult = null,
                uptimeSeconds = 0L,
                activeRequests = 0,
                wakeLockActive = false,
                wifiLockActive = false,
                errorMessage = null
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun startMonitorLoop() {
        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            var tick = 0
            var lastCheckedIp = container.networkInfo.snapshot.value.localIp
            while (isActive && container.httpServer.isRunning) {
                val uptime = ((System.currentTimeMillis() - startedAtMs) / 1000L).coerceAtLeast(0L)
                val (usedMb, totalMb) = container.networkInfo.readMemoryMb()
                val ignored = container.networkInfo.isBatteryOptimizationIgnored()
                container.updateRuntimeState {
                    it.copy(
                        uptimeSeconds = uptime,
                        ramUsedMb = usedMb,
                        ramTotalMb = totalMb,
                        isBatteryOptimizationIgnored = ignored
                    )
                }
                if (tick % 3 == 0) {
                    container.networkInfo.refresh()
                    val currentSnap = container.networkInfo.snapshot.value
                    val s = container.settingsStore.current
                    if (currentSnap.localIp != lastCheckedIp && s.bindAllInterfaces && currentSnap.localIp != "127.0.0.1") {
                        lastCheckedIp = currentSnap.localIp
                        val lanRes = container.httpServer.selfCheckHost(currentSnap.localIp, s.port)
                        val lanText = if (lanRes.isSuccess) {
                            "OK (${lanRes.getOrNull()} ms)"
                        } else {
                            "Blockiert: ${lanRes.exceptionOrNull()?.message ?: "Timeout"}"
                        }
                        container.updateRuntimeState {
                            it.copy(
                                localIp = currentSnap.localIp,
                                allLocalIpv4s = currentSnap.allLocalIpv4s,
                                isWifiConnected = currentSnap.isWifiConnected,
                                isVpnActive = currentSnap.isVpnActive,
                                lanSelfCheckResult = lanText
                            )
                        }
                    }
                    updateNotification()
                }
                tick++
                delay(1000L)
            }
        }
    }

    private fun syncPowerLocks() {
        if (container.settingsStore.current.keepAwake && container.httpServer.isRunning) {
            acquirePowerLocks()
        } else {
            releasePowerLocks()
        }
    }

    private fun acquirePowerLocks() {
        if (wakeLock?.isHeld != true) {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OllaNode::ServerWakeLock")?.apply {
                setReferenceCounted(false)
                acquire()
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
            wifiLock = wm?.createWifiLock(mode, "OllaNode::ServerWifiLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        container.updateRuntimeState {
            it.copy(
                wakeLockActive = wakeLock?.isHeld == true,
                wifiLockActive = wifiLock?.isHeld == true
            )
        }
    }

    private fun releasePowerLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wakeLock = null
        wifiLock = null
        container.updateRuntimeState {
            it.copy(wakeLockActive = false, wifiLockActive = false)
        }
    }

    private fun startForegroundSafe(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification() {
        val state = container.runtimeState.value
        val title = when (state.status) {
            ServerStatus.RUNNING -> "${getString(R.string.notif_title_running)} · ${state.baseUrl}"
            ServerStatus.STARTING -> getString(R.string.notif_title_starting)
            ServerStatus.ERROR -> getString(R.string.notif_title_error)
            ServerStatus.STOPPED -> "OllaNode gestoppt"
        }
        val body = when (state.status) {
            ServerStatus.RUNNING -> {
                val modelText = state.loadedModelName ?: getString(R.string.notif_no_model)
                "$modelText · ${state.totalRequests} Anfragen · Läuft im Hintergrund"
            }
            ServerStatus.ERROR -> state.errorMessage ?: "Unbekannter Server-Fehler"
            else -> "Bitte warten…"
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(NOTIFICATION_ID, buildNotification(title, body))
    }

    private fun buildNotification(title: String, body: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, OllamaForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val copyIntent = Intent(this, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_COPY_URL
            putExtra(NotificationActionReceiver.EXTRA_URL, container.runtimeState.value.baseUrl)
        }
        val copyPending = PendingIntent.getBroadcast(
            this,
            2,
            copyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openPending)
            .setOngoing(container.runtimeState.value.status == ServerStatus.RUNNING ||
                container.runtimeState.value.status == ServerStatus.STARTING)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, getString(R.string.notif_action_copy), copyPending)
            .addAction(0, getString(R.string.notif_action_stop), stopPending)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val TAG = "OllamaFGService"
        const val CHANNEL_ID = "ollanode_server_channel"
        const val NOTIFICATION_ID = 11434

        const val ACTION_START = "com.example.action.START_SERVER"
        const val ACTION_STOP = "com.example.action.STOP_SERVER"
        const val ACTION_RESTART = "com.example.action.RESTART_SERVER"
        const val ACTION_SYNC_LOCKS = "com.example.action.SYNC_LOCKS"
    }
}
