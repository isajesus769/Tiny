package com.example.data

enum class AppLanguage(val code: String) {
  FA("fa"),
  EN("en"),
}

enum class RoutingMode {
  OFFICIAL_WSS,
  CLOUDFLARE_WORKER,
  CUSTOM_DOMAIN,
}

enum class ProxyStatus {
  STOPPED,
  STARTING,
  RUNNING,
  ERROR,
}

enum class LogLevel {
  INFO,
  WS,
  WARN,
  ERROR,
}

data class LogEntry(
  val id: Long,
  val timestampMillis: Long,
  val level: LogLevel,
  val dcTag: String? = null,
  val message: String,
)

data class SpeedSample(
  val timestampMillis: Long,
  val upBps: Long,
  val downBps: Long,
)

enum class DcProbeStatus {
  IDLE,
  PROBING,
  REACHABLE,
  FAILED,
}

enum class NetworkBlockDiagnosis {
  NONE,
  DNS_POISONING,
  TLS_SNI_DPI,
  TELEGRAM_IP_BLOCKED,
  WORKER_MISCONFIGURED,
}

data class DcProbeResult(
  val dcId: Int,
  val dcName: String,
  val region: String,
  val targetHost: String,
  val resolvedIp: String,
  val status: DcProbeStatus = DcProbeStatus.IDLE,
  val latencyMs: Long? = null,
  val httpCode: Int? = null,
  val detail: String? = null,
  val usedBypass: String? = null,
)

data class ProxyConfig(
  val bindHost: String = DEFAULT_BIND_HOST,
  val port: Int = DEFAULT_PORT,
  val mtprotoSecret: String = DEFAULT_SECRET_PLACEHOLDER,
  val routingMode: RoutingMode = RoutingMode.OFFICIAL_WSS,
  val cloudflareWorkerDomain: String = "",
  val cloudflareCleanIp: String = "",
  val customDomain: String = "",
  val customPath: String = DEFAULT_WS_PATH,
  val customSni: String = "",
  val dcIpOverrides: Map<Int, String> = DEFAULT_DC_IP_OVERRIDES,
  val enableTlsFragment: Boolean = true,
  val tlsFragmentSize: Int = DEFAULT_TLS_FRAGMENT_SIZE,
  val enableDoh: Boolean = true,
  val enablePlainWs80Fallback: Boolean = true,
  val enableWsPool: Boolean = true,
  val enableTcpFallback: Boolean = true,
  val useWakeLock: Boolean = true,
  val autoStartOnBoot: Boolean = false,
  val language: AppLanguage = AppLanguage.FA,
  val darkTheme: Boolean = true,
) {
  val socksLink: String
    get() = "tg://socks?server=${connectHost()}&port=$port"

  val mtprotoLink: String
    get() = "tg://proxy?server=${connectHost()}&port=$port&secret=dd$mtprotoSecret"

  private fun connectHost(): String =
    if (bindHost == "0.0.0.0" || bindHost.isBlank()) DEFAULT_BIND_HOST else bindHost

  companion object {
    const val DEFAULT_BIND_HOST = "127.0.0.1"
    const val DEFAULT_PORT = 1443
    const val DEFAULT_WS_PATH = "/apiws"
    const val DEFAULT_TLS_FRAGMENT_SIZE = 20
    const val DEFAULT_SECRET_PLACEHOLDER = "00112233445566778899aabbccddeeff"

    val DEFAULT_DC_IP_OVERRIDES: Map<Int, String> = mapOf(
      1 to "149.154.175.53",
      2 to "149.154.167.220",
      3 to "149.154.175.100",
      4 to "149.154.167.220",
      5 to "91.108.56.130",
    )
  }
}

data class ProxyRuntimeState(
  val status: ProxyStatus = ProxyStatus.STOPPED,
  val errorMessage: String? = null,
  val startedAtMillis: Long? = null,
  val activeConnections: Int = 0,
  val totalConnections: Long = 0,
  val wsConnections: Long = 0,
  val tcpFallbackConnections: Long = 0,
  val totalBytesUp: Long = 0,
  val totalBytesDown: Long = 0,
  val currentSpeedUpBps: Long = 0,
  val currentSpeedDownBps: Long = 0,
  val speedHistory: List<SpeedSample> = emptyList(),
  val activeBindHost: String = ProxyConfig.DEFAULT_BIND_HOST,
  val activePort: Int = ProxyConfig.DEFAULT_PORT,
  val activeRoutingMode: RoutingMode = RoutingMode.OFFICIAL_WSS,
)
