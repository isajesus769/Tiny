package com.example.core

import com.example.data.LogEntry
import com.example.data.LogLevel
import com.example.data.ProxyConfig
import com.example.data.ProxyRuntimeState
import com.example.data.ProxyStatus
import com.example.data.SpeedSample
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Shared runtime telemetry bus bridging the background proxy service,
 * Quick Settings Tile, and Compose UI ViewModel without tight coupling.
 */
object ProxyRuntimeRegistry {

  private const val MAX_LOG_ENTRIES = 500
  private const val MAX_SPEED_SAMPLES = 60
  private const val SAMPLE_INTERVAL_MS = 500L

  private val _state = MutableStateFlow(ProxyRuntimeState())
  val state: StateFlow<ProxyRuntimeState> = _state.asStateFlow()

  private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
  val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

  private val logIdSeq = AtomicLong(1L)
  private val activeConnCounter = AtomicInteger(0)
  private val totalConnCounter = AtomicLong(0L)
  private val wsConnCounter = AtomicLong(0L)
  private val tcpFallbackCounter = AtomicLong(0L)
  private val bytesUpCounter = AtomicLong(0L)
  private val bytesDownCounter = AtomicLong(0L)

  private var samplerJob: Job? = null
  private val logLock = Any()

  fun markStarting(config: ProxyConfig) {
    activeConnCounter.set(0)
    totalConnCounter.set(0)
    wsConnCounter.set(0)
    tcpFallbackCounter.set(0)
    bytesUpCounter.set(0)
    bytesDownCounter.set(0)
    _state.value = ProxyRuntimeState(
      status = ProxyStatus.STARTING,
      errorMessage = null,
      startedAtMillis = null,
      activeBindHost = config.bindHost,
      activePort = config.port,
      activeRoutingMode = config.routingMode,
      speedHistory = List(MAX_SPEED_SAMPLES) { SpeedSample(System.currentTimeMillis(), 0L, 0L) },
    )
  }

  fun markRunning(config: ProxyConfig, scope: CoroutineScope) {
    val now = System.currentTimeMillis()
    _state.update { current ->
      current.copy(
        status = ProxyStatus.RUNNING,
        errorMessage = null,
        startedAtMillis = now,
        activeBindHost = config.bindHost,
        activePort = config.port,
        activeRoutingMode = config.routingMode,
      )
    }
    startTelemetrySampler(scope)
  }

  fun markStopped() {
    stopTelemetrySampler()
    activeConnCounter.set(0)
    _state.update { current ->
      current.copy(
        status = ProxyStatus.STOPPED,
        errorMessage = null,
        startedAtMillis = null,
        activeConnections = 0,
        currentSpeedUpBps = 0L,
        currentSpeedDownBps = 0L,
      )
    }
  }

  fun markError(message: String) {
    stopTelemetrySampler()
    activeConnCounter.set(0)
    _state.update { current ->
      current.copy(
        status = ProxyStatus.ERROR,
        errorMessage = message,
        startedAtMillis = null,
        activeConnections = 0,
        currentSpeedUpBps = 0L,
        currentSpeedDownBps = 0L,
      )
    }
    log(LogLevel.ERROR, null, message)
  }

  fun onConnectionOpened() {
    activeConnCounter.incrementAndGet()
    totalConnCounter.incrementAndGet()
  }

  fun onConnectionClosed() {
    activeConnCounter.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
  }

  fun onWsTunnelEstablished() {
    wsConnCounter.incrementAndGet()
  }

  fun onTcpFallbackEstablished() {
    tcpFallbackCounter.incrementAndGet()
  }

  fun addBytesUp(delta: Long) {
    if (delta > 0L) bytesUpCounter.addAndGet(delta)
  }

  fun addBytesDown(delta: Long) {
    if (delta > 0L) bytesDownCounter.addAndGet(delta)
  }

  fun log(level: LogLevel, dcTag: String?, message: String) {
    val entry = LogEntry(
      id = logIdSeq.getAndIncrement(),
      timestampMillis = System.currentTimeMillis(),
      level = level,
      dcTag = dcTag,
      message = message,
    )
    synchronized(logLock) {
      val current = _logs.value
      val next = if (current.size >= MAX_LOG_ENTRIES) {
        current.subList(current.size - MAX_LOG_ENTRIES + 1, current.size) + entry
      } else {
        current + entry
      }
      _logs.value = next
    }
  }

  fun clearLogs() {
    synchronized(logLock) {
      _logs.value = emptyList()
    }
  }

  private fun startTelemetrySampler(scope: CoroutineScope) {
    samplerJob?.cancel()
    samplerJob = scope.launch {
      var prevUp = bytesUpCounter.get()
      var prevDown = bytesDownCounter.get()
      var prevTime = System.currentTimeMillis()

      while (isActive) {
        delay(SAMPLE_INTERVAL_MS)
        val now = System.currentTimeMillis()
        val elapsedMs = (now - prevTime).coerceAtLeast(1L)
        val curUp = bytesUpCounter.get()
        val curDown = bytesDownCounter.get()

        val upBps = ((curUp - prevUp).coerceAtLeast(0L) * 1000L) / elapsedMs
        val downBps = ((curDown - prevDown).coerceAtLeast(0L) * 1000L) / elapsedMs

        prevUp = curUp
        prevDown = curDown
        prevTime = now

        val sample = SpeedSample(now, upBps, downBps)
        _state.update { current ->
          val history = (current.speedHistory + sample).takeLast(MAX_SPEED_SAMPLES)
          current.copy(
            activeConnections = activeConnCounter.get(),
            totalConnections = totalConnCounter.get(),
            wsConnections = wsConnCounter.get(),
            tcpFallbackConnections = tcpFallbackCounter.get(),
            totalBytesUp = curUp,
            totalBytesDown = curDown,
            currentSpeedUpBps = upBps,
            currentSpeedDownBps = downBps,
            speedHistory = history,
          )
        }
      }
    }
  }

  private fun stopTelemetrySampler() {
    samplerJob?.cancel()
    samplerJob = null
  }
}
