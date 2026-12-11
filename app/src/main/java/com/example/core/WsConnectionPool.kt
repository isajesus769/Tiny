package com.example.core

import com.example.data.LogLevel
import com.example.data.ProxyConfig
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Maintains pre-warmed WebSocket tunnels per (dcId, isMedia), tracks short-lived
 * failure cooldowns so blocked endpoints are skipped rapidly, and dials through
 * the multi-tier bypass chain (DoH + TLS-Fragment + WS:80 / CF-Worker).
 */
class WsConnectionPool(
  private val config: ProxyConfig,
  private val scope: CoroutineScope,
) {
  private data class PoolKey(val dcId: Int, val isMedia: Boolean)

  private val pools = ConcurrentHashMap<PoolKey, ConcurrentLinkedDeque<RawWebSocketClient>>()
  private val warmingKeys = ConcurrentHashMap.newKeySet<PoolKey>()
  private val failedEndpointUntil = ConcurrentHashMap<String, Long>()

  fun acquire(dcId: Int, isMedia: Boolean): RawWebSocketClient {
    val key = PoolKey(dcId, isMedia)
    if (config.enableWsPool) {
      val deque = pools[key]
      while (deque != null) {
        val candidate = deque.pollFirst() ?: break
        val ageMs = System.currentTimeMillis() - candidate.connectedAtMillis
        if (candidate.isOpen && ageMs < MAX_IDLE_AGE_MS) {
          scheduleWarmup(key)
          ProxyRuntimeRegistry.log(
            level = LogLevel.WS,
            dcTag = formatDcTag(dcId, isMedia),
            message = "Pool hit -> ${candidate.endpoint.host} (${candidate.resolvedRemoteIp})",
          )
          return candidate
        } else {
          candidate.close()
        }
      }
    }

    val fresh = dialFirstAvailable(dcId, isMedia)
    if (config.enableWsPool) {
      scheduleWarmup(key)
    }
    return fresh
  }

  fun prewarmDefaultDcs() {
    if (!config.enableWsPool) return
    scheduleWarmup(PoolKey(2, false))
    scheduleWarmup(PoolKey(4, false))
  }

  fun closeAll() {
    for (deque in pools.values) {
      while (true) {
        val ws = deque.pollFirst() ?: break
        ws.close()
      }
    }
    pools.clear()
    warmingKeys.clear()
    failedEndpointUntil.clear()
  }

  private fun scheduleWarmup(key: PoolKey) {
    val deque = pools.computeIfAbsent(key) { ConcurrentLinkedDeque() }
    if (deque.size >= MAX_POOL_PER_KEY) return
    if (!warmingKeys.add(key)) return

    scope.launch(Dispatchers.IO) {
      try {
        while (deque.size < MAX_POOL_PER_KEY) {
          val ws = dialFirstAvailable(key.dcId, key.isMedia)
          deque.addLast(ws)
        }
      } catch (_: Throwable) {
        // Best-effort warmup
      } finally {
        warmingKeys.remove(key)
      }
    }
  }

  private fun dialFirstAvailable(dcId: Int, isMedia: Boolean): RawWebSocketClient {
    val allEndpoints = TelegramDcCatalog.resolveEndpoints(dcId, isMedia, config)
    val now = System.currentTimeMillis()

    // Prioritize endpoints not currently in failure cooldown, then fall back to cooled-down ones
    val prioritized = allEndpoints.sortedBy { ep ->
      val until = failedEndpointUntil[endpointKey(ep)] ?: 0L
      if (until > now) 1 else 0
    }

    var lastError: Throwable? = null
    val tag = formatDcTag(dcId, isMedia)

    for (endpoint in prioritized) {
      try {
        val start = System.currentTimeMillis()
        val ws = RawWebSocketClient.connect(
          endpoint = endpoint,
          connectTimeoutMs = 5500,
          streamReadTimeoutMs = 0,
          useDoh = config.enableDoh,
          enableTlsFragment = config.enableTlsFragment,
          tlsFragmentSize = config.tlsFragmentSize,
        )
        val rtt = System.currentTimeMillis() - start
        failedEndpointUntil.remove(endpointKey(endpoint))

        val fragTag = if (ws.usedTlsFragment) "+Frag" else ""
        ProxyRuntimeRegistry.log(
          level = LogLevel.WS,
          dcTag = tag,
          message = "101 [${endpoint.routeLabel}$fragTag] ${endpoint.host} via ${ws.resolvedRemoteIp} (${rtt}ms)",
        )
        return ws
      } catch (ex: WebSocketUpgradeException) {
        lastError = ex
        failedEndpointUntil[endpointKey(endpoint)] = System.currentTimeMillis() + FAILURE_COOLDOWN_MS
        ProxyRuntimeRegistry.log(
          level = LogLevel.WARN,
          dcTag = tag,
          message = "Rejected HTTP ${ex.httpStatusCode} on ${endpoint.host}:${endpoint.port}, trying next...",
        )
      } catch (ex: SinkholeDnsException) {
        lastError = ex
        failedEndpointUntil[endpointKey(endpoint)] = System.currentTimeMillis() + FAILURE_COOLDOWN_MS
        ProxyRuntimeRegistry.log(
          level = LogLevel.WARN,
          dcTag = tag,
          message = "${ex.message}, trying next route...",
        )
      } catch (t: Throwable) {
        lastError = t
        failedEndpointUntil[endpointKey(endpoint)] = System.currentTimeMillis() + FAILURE_COOLDOWN_MS
        ProxyRuntimeRegistry.log(
          level = LogLevel.WARN,
          dcTag = tag,
          message = "Failed [${endpoint.routeLabel}] ${endpoint.host}:${endpoint.port} (${endpoint.connectIp}): ${t.message ?: t.javaClass.simpleName}",
        )
      }
    }

    throw IOException("All WebSocket routes failed for $tag", lastError)
  }

  private fun endpointKey(ep: WsEndpoint): String = "${ep.host}:${ep.port}:${ep.connectIp}:${ep.path}"

  private fun formatDcTag(dcId: Int, isMedia: Boolean): String =
    if (isMedia) "DC${dcId}m" else "DC$dcId"

  companion object {
    private const val MAX_POOL_PER_KEY = 2
    private const val MAX_IDLE_AGE_MS = 90_000L
    private const val FAILURE_COOLDOWN_MS = 30_000L
  }
}
