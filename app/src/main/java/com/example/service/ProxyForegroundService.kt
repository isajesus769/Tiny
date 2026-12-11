package com.example.service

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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.core.LocalProxyServer
import com.example.core.ProxyRuntimeRegistry
import com.example.data.ProxyConfig
import com.example.data.ProxyRuntimeState
import com.example.data.ProxyStatus
import com.example.data.SettingsRepository
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ProxyForegroundService : Service() {

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var proxyServer: LocalProxyServer? = null
  private var notifUpdaterJob: Job? = null
  private var wakeLock: PowerManager.WakeLock? = null

  override fun onCreate() {
    super.onCreate()
    createNotificationChannel()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_STOP -> {
        stopProxyAndSelf()
        return START_NOT_STICKY
      }
      ACTION_RESTART -> {
        promoteToForeground(ProxyRuntimeRegistry.state.value)
        restartProxy()
        return START_STICKY
      }
      else -> {
        promoteToForeground(ProxyRuntimeRegistry.state.value)
        startProxyIfNeeded()
        return START_STICKY
      }
    }
  }

  override fun onDestroy() {
    super.onDestroy()
    notifUpdaterJob?.cancel()
    runCatching { proxyServer?.stop() }
    proxyServer = null
    releaseWakeLock()
    ProxyServiceController.requestTileRefresh(this)
    serviceScope.cancel()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  private fun startProxyIfNeeded() {
    if (proxyServer != null && ProxyRuntimeRegistry.state.value.status == ProxyStatus.RUNNING) {
      return
    }
    restartProxy()
  }

  private fun restartProxy() {
    serviceScope.launch(Dispatchers.IO) {
      runCatching { proxyServer?.stop() }
      proxyServer = null
      releaseWakeLock()

      val repo = SettingsRepository(applicationContext)
      val config = repo.getCurrentConfig()
      if (config.useWakeLock) {
        acquireWakeLock()
      }

      val server = LocalProxyServer(config)
      proxyServer = server
      try {
        server.start()
        ProxyServiceController.requestTileRefresh(applicationContext)
        startNotificationUpdates(config)
      } catch (_: Throwable) {
        proxyServer = null
        releaseWakeLock()
        ProxyServiceController.requestTileRefresh(applicationContext)
        stopForegroundCompat()
        stopSelf()
      }
    }
  }

  private fun stopProxyAndSelf() {
    notifUpdaterJob?.cancel()
    notifUpdaterJob = null
    runCatching { proxyServer?.stop() }
    proxyServer = null
    releaseWakeLock()
    ProxyServiceController.requestTileRefresh(applicationContext)
    stopForegroundCompat()
    stopSelf()
  }

  private fun startNotificationUpdates(config: ProxyConfig) {
    notifUpdaterJob?.cancel()
    notifUpdaterJob = serviceScope.launch {
      val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      while (isActive) {
        val state = ProxyRuntimeRegistry.state.value
        if (state.status == ProxyStatus.RUNNING) {
          manager.notify(NOTIFICATION_ID, buildNotification(state, config))
        }
        delay(2000L)
      }
    }
  }

  private fun promoteToForeground(state: ProxyRuntimeState) {
    val notification = buildNotification(state, config = null)
    val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
    } else {
      0
    }
    ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
  }

  private fun stopForegroundCompat() {
    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
  }

  private fun buildNotification(state: ProxyRuntimeState, config: ProxyConfig?): Notification {
    val openIntent = Intent(this, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val openPendingIntent = PendingIntent.getActivity(
      this,
      100,
      openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val stopIntent = Intent(this, ProxyForegroundService::class.java).apply {
      action = ACTION_STOP
    }
    val stopPendingIntent = PendingIntent.getService(
      this,
      101,
      stopIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val endpoint = "${config?.bindHost ?: state.activeBindHost}:${config?.port ?: state.activePort}"
    val contentText = buildString {
      append(endpoint)
      append("  •  ")
      append("↑ ").append(formatCompactBytes(state.totalBytesUp))
      append("  ↓ ").append(formatCompactBytes(state.totalBytesDown))
      if (state.activeConnections > 0) {
        append("  (${state.activeConnections})")
      }
    }

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_tiny_notification)
      .setContentTitle(getString(R.string.notification_title_running))
      .setContentText(contentText)
      .setContentIntent(openPendingIntent)
      .setOngoing(true)
      .setSilent(true)
      .setOnlyAlertOnce(true)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setCategory(NotificationCompat.CATEGORY_SERVICE)
      .addAction(
        0,
        getString(R.string.notification_action_stop),
        stopPendingIntent,
      )
      .build()
  }

  private fun createNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val channel = NotificationChannel(
        CHANNEL_ID,
        getString(R.string.notification_channel_name),
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = getString(R.string.notification_channel_desc)
        setShowBadge(false)
      }
      val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      manager.createNotificationChannel(channel)
    }
  }

  private fun acquireWakeLock() {
    if (wakeLock?.isHeld == true) return
    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Tiny::ProxyWakeLock").apply {
      setReferenceCounted(false)
      acquire()
    }
  }

  private fun releaseWakeLock() {
    runCatching {
      if (wakeLock?.isHeld == true) {
        wakeLock?.release()
      }
    }
    wakeLock = null
  }

  private fun formatCompactBytes(bytes: Long): String {
    return when {
      bytes < 1024L -> "${bytes}B"
      bytes < 1024L * 1024L -> String.format(Locale.US, "%.1fKB", bytes / 1024.0)
      bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2fMB", bytes / (1024.0 * 1024.0))
      else -> String.format(Locale.US, "%.2fGB", bytes / (1024.0 * 1024.0 * 1024.0))
    }
  }

  companion object {
    const val ACTION_START = "com.example.tiny.ACTION_START_PROXY"
    const val ACTION_STOP = "com.example.tiny.ACTION_STOP_PROXY"
    const val ACTION_RESTART = "com.example.tiny.ACTION_RESTART_PROXY"
    private const val CHANNEL_ID = "tiny_proxy_service_channel"
    private const val NOTIFICATION_ID = 1443
  }
}
