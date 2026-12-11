package com.example.core

import com.example.data.AppLanguage
import com.example.data.DcProbeResult
import com.example.data.DcProbeStatus
import com.example.data.LogLevel
import com.example.data.NetworkBlockDiagnosis
import com.example.data.ProxyConfig
import com.example.data.RoutingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Executes real multi-tier TLS/WS handshake probes across Telegram DC1-DC5 using the
 * exact bypass pipeline (DoH + TLS-Fragment + WS:80 / Cloudflare Worker) and computes
 * an actionable NetworkBlockDiagnosis when routes fail.
 */
object DcDiagnosticsEngine {

  fun initialResults(config: ProxyConfig, language: AppLanguage): List<DcProbeResult> {
    return TelegramDcCatalog.dataCenters.map { meta ->
      val primary = TelegramDcCatalog.resolveEndpoints(meta.dcId, isMedia = false, config = config).first()
      DcProbeResult(
        dcId = meta.dcId,
        dcName = meta.codeName,
        region = if (language == AppLanguage.FA) meta.regionFa else meta.regionEn,
        targetHost = primary.host,
        resolvedIp = primary.connectIp,
        status = DcProbeStatus.IDLE,
      )
    }
  }

  suspend fun probeSingleDc(
    dcId: Int,
    config: ProxyConfig,
    language: AppLanguage,
  ): DcProbeResult = withContext(Dispatchers.IO) {
    val meta = TelegramDcCatalog.dataCenters.first { it.dcId == dcId }
    val candidates = TelegramDcCatalog.resolveEndpoints(dcId, isMedia = false, config = config)
    val region = if (language == AppLanguage.FA) meta.regionFa else meta.regionEn

    var lastErrText: String? = null
    var lastHttpCode: Int? = null
    val primary = candidates.first()

    // Try up to the first 3 distinct candidate routes (e.g., WSS:443 -> Alt -> WS:80)
    for (endpoint in candidates.take(3)) {
      val startMs = System.currentTimeMillis()
      try {
        val ws = RawWebSocketClient.connect(
          endpoint = endpoint,
          connectTimeoutMs = 4500,
          streamReadTimeoutMs = 3000,
          useDoh = config.enableDoh,
          enableTlsFragment = config.enableTlsFragment,
          tlsFragmentSize = config.tlsFragmentSize,
        )
        val rtt = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        val remoteIp = ws.resolvedRemoteIp
        val bypassLabel = buildString {
          append(endpoint.routeLabel)
          if (ws.usedTlsFragment) append(" + Frag")
        }
        ws.sendClose()
        ws.close()

        ProxyRuntimeRegistry.log(
          level = LogLevel.WS,
          dcTag = "PING DC$dcId",
          message = "OK 101 [$bypassLabel] ${endpoint.host}:${endpoint.port} ($remoteIp) in ${rtt}ms",
        )

        return@withContext DcProbeResult(
          dcId = dcId,
          dcName = meta.codeName,
          region = region,
          targetHost = endpoint.host,
          resolvedIp = remoteIp,
          status = DcProbeStatus.REACHABLE,
          latencyMs = rtt,
          httpCode = 101,
          detail = bypassLabel,
          usedBypass = bypassLabel,
        )
      } catch (ex: WebSocketUpgradeException) {
        lastHttpCode = ex.httpStatusCode
        lastErrText = "HTTP ${ex.httpStatusCode} (${endpoint.routeLabel})"
        ProxyRuntimeRegistry.log(
          level = LogLevel.WARN,
          dcTag = "PING DC$dcId",
          message = "HTTP ${ex.httpStatusCode} on ${endpoint.host}:${endpoint.port}",
        )
      } catch (ex: SinkholeDnsException) {
        lastErrText = ex.message
        ProxyRuntimeRegistry.log(
          level = LogLevel.WARN,
          dcTag = "PING DC$dcId",
          message = ex.message ?: "Sinkhole DNS detected",
        )
      } catch (t: Throwable) {
        lastErrText = t.message?.take(64) ?: t.javaClass.simpleName
        ProxyRuntimeRegistry.log(
          level = LogLevel.ERROR,
          dcTag = "PING DC$dcId",
          message = "Failed ${endpoint.host}:${endpoint.port} (${endpoint.connectIp}): $lastErrText",
        )
      }
    }

    DcProbeResult(
      dcId = dcId,
      dcName = meta.codeName,
      region = region,
      targetHost = primary.host,
      resolvedIp = primary.connectIp,
      status = DcProbeStatus.FAILED,
      latencyMs = null,
      httpCode = lastHttpCode,
      detail = lastErrText ?: "Timeout / Blocked",
    )
  }

  suspend fun probeAllDcs(
    config: ProxyConfig,
    language: AppLanguage,
    onResultUpdated: (DcProbeResult) -> Unit,
  ): Pair<List<DcProbeResult>, NetworkBlockDiagnosis> = coroutineScope {
    val results = TelegramDcCatalog.dataCenters.map { meta ->
      async(Dispatchers.IO) {
        val result = probeSingleDc(meta.dcId, config, language)
        onResultUpdated(result)
        result
      }
    }.awaitAll()

    val diagnosis = diagnoseNetwork(results, config)
    results to diagnosis
  }

  private suspend fun diagnoseNetwork(
    results: List<DcProbeResult>,
    config: ProxyConfig,
  ): NetworkBlockDiagnosis = withContext(Dispatchers.IO) {
    val anyReachable = results.any { it.status == DcProbeStatus.REACHABLE }
    if (anyReachable) return@withContext NetworkBlockDiagnosis.NONE

    if (config.routingMode == RoutingMode.CLOUDFLARE_WORKER) {
      return@withContext NetworkBlockDiagnosis.WORKER_MISCONFIGURED
    }

    val dnsPoisoned = !config.enableDoh && DohResolver.detectSystemDnsPoisoning("kws2.web.telegram.org")
    if (dnsPoisoned) {
      return@withContext NetworkBlockDiagnosis.DNS_POISONING
    }

    val allTimeoutOrReset = results.all { it.status == DcProbeStatus.FAILED }
    if (allTimeoutOrReset) {
      val hasSslError = results.any {
        val d = it.detail?.lowercase().orEmpty()
        d.contains("ssl") || d.contains("handshake") || d.contains("reset")
      }
      return@withContext if (hasSslError && !config.enableTlsFragment) {
        NetworkBlockDiagnosis.TLS_SNI_DPI
      } else {
        NetworkBlockDiagnosis.TELEGRAM_IP_BLOCKED
      }
    }

    NetworkBlockDiagnosis.NONE
  }
}
