package com.example.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.example.core.ProxyRuntimeRegistry
import com.example.data.ProxyStatus

object ProxyServiceController {

  fun start(context: Context) {
    val intent = Intent(context, ProxyForegroundService::class.java).apply {
      action = ProxyForegroundService.ACTION_START
    }
    ContextCompat.startForegroundService(context, intent)
  }

  fun stop(context: Context) {
    val intent = Intent(context, ProxyForegroundService::class.java).apply {
      action = ProxyForegroundService.ACTION_STOP
    }
    runCatching { context.startService(intent) }
      .onFailure { context.stopService(Intent(context, ProxyForegroundService::class.java)) }
  }

  fun restart(context: Context) {
    val intent = Intent(context, ProxyForegroundService::class.java).apply {
      action = ProxyForegroundService.ACTION_RESTART
    }
    ContextCompat.startForegroundService(context, intent)
  }

  fun toggle(context: Context) {
    val status = ProxyRuntimeRegistry.state.value.status
    if (status == ProxyStatus.RUNNING || status == ProxyStatus.STARTING) {
      stop(context)
    } else {
      start(context)
    }
  }

  fun requestTileRefresh(context: Context) {
    runCatching {
      TileService.requestListeningState(
        context,
        ComponentName(context, ProxyTileService::class.java),
      )
    }
  }
}
