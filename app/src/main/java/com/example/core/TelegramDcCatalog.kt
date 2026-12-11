package com.example.core

import com.example.data.ProxyConfig
import com.example.data.RoutingMode
import java.net.InetAddress

data class DcMetadata(
  val dcId: Int,
  val codeName: String,
  val webSubdomain: String,
  val regionEn: String,
  val regionFa: String,
  val defaultPrimaryIp: String,
)

data class WsEndpoint(
  val dcId: Int,
  val isMedia: Boolean,
  val host: String,
  val connectIp: String,
  val port: Int,
  val sniHost: String,
  val path: String,
  val routeLabel: String,
  val useTls: Boolean = true,
)

/**
 * Official Telegram Data Center catalog, CIDR matching, multi-tier WebSocket endpoint
 * resolution (Official WSS + TLS-Frag + WS:80 fallback, Cloudflare Worker Relay with
 * Clean CF Edge IP, and Custom Domain), plus copyable Cloudflare Worker template.
 */
object TelegramDcCatalog {

  val dataCenters: List<DcMetadata> = listOf(
    DcMetadata(1, "Pluto", "pluto", "Miami, US", "میامی، آمریکا", "149.154.175.53"),
    DcMetadata(2, "Venus", "venus", "Amsterdam, NL", "آمستردام، هلند", "149.154.167.220"),
    DcMetadata(3, "Aurora", "aurora", "Miami, US", "میامی، آمریکا", "149.154.175.100"),
    DcMetadata(4, "Vesta", "vesta", "Amsterdam, NL", "آمستردام، هلند", "149.154.167.220"),
    DcMetadata(5, "Flora", "flora", "Singapore, SG", "سنگاپور", "91.108.56.130"),
  )

  /**
   * Ready-to-deploy Cloudflare Worker script (worker.js) that acts as a fast,
   * zero-cost WebSocket relay for Tiny on networks that block Telegram IPs outright.
   */
  const val CLOUDFLARE_WORKER_JS = """export default {
  async fetch(request) {
    const url = new URL(request.url);
    const upgrade = request.headers.get("Upgrade");
    if (!upgrade || upgrade.toLowerCase() !== "websocket") {
      return new Response("Tiny Telegram WS Relay OK", { status: 200 });
    }
    // Expected path: /kws2.web.telegram.org/apiws or /pluto.web.telegram.org/apiws
    const parts = url.pathname.replace(/^\/+/, "").split("/");
    const targetHost = parts[0] || "kws2.web.telegram.org";
    if (!targetHost.endsWith(".web.telegram.org")) {
      return new Response("Forbidden target", { status: 403 });
    }
    const restPath = "/" + (parts.slice(1).join("/") || "apiws");
    const targetUrl = "https://" + targetHost + restPath;
    const headers = new Headers(request.headers);
    headers.set("Host", targetHost);
    headers.set("Origin", "https://web.telegram.org");
    return fetch(targetUrl, { headers });
  }
};"""

  private data class CidrRule(
    val networkInt: Int,
    val maskInt: Int,
    val dcId: Int?,
  )

  private val telegramIpv4Cidrs: List<CidrRule> = listOf(
    cidr("149.154.175.50", 28, 1),
    cidr("149.154.175.0", 25, 1),
    cidr("149.154.167.0", 24, 2),
    cidr("95.161.76.0", 24, 2),
    cidr("149.154.175.100", 27, 3),
    cidr("149.154.175.128", 25, 3),
    cidr("149.154.164.0", 22, 4),
    cidr("91.108.4.0", 22, 4),
    cidr("91.108.56.0", 22, 5),
    cidr("149.154.171.0", 24, 5),
    cidr("149.154.160.0", 20, null),
    cidr("91.108.8.0", 22, null),
    cidr("91.108.12.0", 22, null),
    cidr("91.108.16.0", 22, null),
    cidr("91.108.20.0", 22, null),
    cidr("91.105.192.0", 23, null),
    cidr("95.161.64.0", 20, null),
    cidr("185.76.151.0", 24, null),
  )

  private val telegramIpv6Prefixes: List<Pair<String, Int?>> = listOf(
    "2001:b28:f23d:f001:" to 1,
    "2001:67c:4e8:f002:" to 2,
    "2001:b28:f23d:f003:" to 3,
    "2001:67c:4e8:f004:" to 4,
    "2001:b28:f23f:f005:" to 5,
    "2001:67c:4e8:" to null,
    "2001:b28:f23c:" to null,
    "2001:b28:f23d:" to null,
    "2001:b28:f23f:" to null,
    "200a:67c:4e8:" to null,
  )

  fun isTelegramIp(ipOrHost: String): Boolean {
    val clean = ipOrHost.trim().lowercase()
    if (clean.endsWith(".telegram.org") || clean == "telegram.org") return true
    if (clean.contains(":")) {
      return telegramIpv6Prefixes.any { (prefix, _) -> clean.startsWith(prefix) }
    }
    val ipv4 = parseIpv4ToInt(clean) ?: return false
    return telegramIpv4Cidrs.any { rule -> (ipv4 and rule.maskInt) == rule.networkInt }
  }

  fun inferDcFromIp(ip: String): Int? {
    val clean = ip.trim().lowercase()
    if (clean.contains(":")) {
      return telegramIpv6Prefixes.firstOrNull { (prefix, _) -> clean.startsWith(prefix) }?.second
    }
    val ipv4 = parseIpv4ToInt(clean) ?: return null
    if (clean == "149.154.167.91" || clean == "149.154.167.92") return 4
    return telegramIpv4Cidrs.firstOrNull { rule ->
      rule.dcId != null && (ipv4 and rule.maskInt) == rule.networkInt
    }?.dcId
  }

  fun resolveEndpoints(
    dcId: Int,
    isMedia: Boolean,
    config: ProxyConfig,
  ): List<WsEndpoint> {
    val safeDc = dcId.coerceIn(1, 5)
    val meta = dataCenters.first { it.dcId == safeDc }
    val ipOverride = config.dcIpOverrides[safeDc]?.trim().orEmpty()
    val customSni = config.customSni.trim()
    val endpoints = mutableListOf<WsEndpoint>()

    // Mode 1: Cloudflare Worker Relay (TG-WS-API / worker.js path-based tunneling)
    if (config.routingMode == RoutingMode.CLOUDFLARE_WORKER && config.cloudflareWorkerDomain.isNotBlank()) {
      val (workerHost, workerPort) = parseHostAndPort(config.cloudflareWorkerDomain.trim())
      val cleanCfIp = config.cloudflareCleanIp.trim()
      val dialTarget = cleanCfIp.ifBlank { workerHost }
      val sni = customSni.ifBlank { workerHost }

      val tgSubdomain = if (isMedia) "kws$safeDc-1.web.telegram.org" else "kws$safeDc.web.telegram.org"
      val namedSubdomain = if (isMedia) "${meta.webSubdomain}-1.web.telegram.org" else "${meta.webSubdomain}.web.telegram.org"

      endpoints += WsEndpoint(
        dcId = safeDc,
        isMedia = isMedia,
        host = workerHost,
        connectIp = dialTarget,
        port = workerPort,
        sniHost = sni,
        path = "/$tgSubdomain/apiws",
        routeLabel = if (cleanCfIp.isNotBlank()) "CF-Worker (Clean IP)" else "CF-Worker",
        useTls = true,
      )
      endpoints += WsEndpoint(
        dcId = safeDc,
        isMedia = isMedia,
        host = workerHost,
        connectIp = dialTarget,
        port = workerPort,
        sniHost = sni,
        path = "/$namedSubdomain/apiws",
        routeLabel = "CF-Worker (Alt)",
        useTls = true,
      )
      if (config.enablePlainWs80Fallback) {
        endpoints += WsEndpoint(
          dcId = safeDc,
          isMedia = isMedia,
          host = workerHost,
          connectIp = dialTarget,
          port = 80,
          sniHost = workerHost,
          path = "/$tgSubdomain/apiws",
          routeLabel = "CF-Worker (WS:80)",
          useTls = false,
        )
      }
      return endpoints
    }

    // Mode 2: Custom Domain / Subdomain Proxy
    if (config.routingMode == RoutingMode.CUSTOM_DOMAIN && config.customDomain.isNotBlank()) {
      val (rawHost, customPort) = parseHostAndPort(config.customDomain.trim())
      val tgSub = if (isMedia) "kws$safeDc-1" else "kws$safeDc"
      val expandedHost = rawHost
        .replace("{dc}", safeDc.toString())
        .replace("{DC}", safeDc.toString())
        .replace("{sub}", tgSub)
      val normalizedPath = config.customPath.trim().ifBlank { ProxyConfig.DEFAULT_WS_PATH }
        .let { if (it.startsWith("/")) it else "/$it" }
        .replace("{dc}", safeDc.toString())
        .replace("{media}", if (isMedia) "1" else "0")
        .replace("{host}", "$tgSub.web.telegram.org")

      endpoints += WsEndpoint(
        dcId = safeDc,
        isMedia = isMedia,
        host = expandedHost,
        connectIp = ipOverride.ifBlank { expandedHost },
        port = customPort,
        sniHost = customSni.ifBlank { expandedHost },
        path = normalizedPath,
        routeLabel = "Custom WSS",
        useTls = true,
      )
      if (config.enablePlainWs80Fallback) {
        endpoints += WsEndpoint(
          dcId = safeDc,
          isMedia = isMedia,
          host = expandedHost,
          connectIp = ipOverride.ifBlank { expandedHost },
          port = 80,
          sniHost = expandedHost,
          path = normalizedPath,
          routeLabel = "Custom WS:80",
          useTls = false,
        )
      }
    }

    // Mode 3: Official Telegram WebSocket Domains (primary + named + zws)
    val officialHosts = if (isMedia) {
      listOf(
        "kws$safeDc-1.web.telegram.org",
        "${meta.webSubdomain}-1.web.telegram.org",
        "kws$safeDc.web.telegram.org",
        "zws$safeDc-1.web.telegram.org",
      )
    } else {
      listOf(
        "kws$safeDc.web.telegram.org",
        "${meta.webSubdomain}.web.telegram.org",
        "kws$safeDc-1.web.telegram.org",
        "zws$safeDc.web.telegram.org",
      )
    }

    val effectiveIp = ipOverride.ifBlank { "" }

    for (host in officialHosts) {
      val dialTarget = effectiveIp.ifBlank { host }
      endpoints += WsEndpoint(
        dcId = safeDc,
        isMedia = isMedia,
        host = host,
        connectIp = dialTarget,
        port = 443,
        sniHost = customSni.ifBlank { host },
        path = ProxyConfig.DEFAULT_WS_PATH,
        routeLabel = if (effectiveIp.isNotBlank()) "WSS (DC-IP)" else "WSS (DoH)",
        useTls = true,
      )
    }

    // Plain HTTP Port 80 WebSocket fallback (MTProto E2EE remains intact inside WS frames)
    if (config.enablePlainWs80Fallback) {
      val primaryHost = officialHosts.first()
      val dialTarget = effectiveIp.ifBlank { meta.defaultPrimaryIp }
      endpoints += WsEndpoint(
        dcId = safeDc,
        isMedia = isMedia,
        host = primaryHost,
        connectIp = dialTarget,
        port = 80,
        sniHost = primaryHost,
        path = ProxyConfig.DEFAULT_WS_PATH,
        routeLabel = "WS:80 Fallback",
        useTls = false,
      )
    }

    return endpoints
  }

  fun isValidIpLiteral(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return true
    if (parseIpv4ToInt(trimmed) != null) return true
    if (trimmed.contains(":")) {
      return runCatching { InetAddress.getByName(trimmed) != null }.getOrDefault(false)
    }
    return false
  }

  private fun parseHostAndPort(input: String): Pair<String, Int> {
    val stripped = input
      .removePrefix("https://")
      .removePrefix("http://")
      .removePrefix("wss://")
      .removePrefix("ws://")
      .substringBefore("/")
    val colonIdx = stripped.lastIndexOf(':')
    if (colonIdx > 0 && !stripped.contains(']')) {
      val portCandidate = stripped.substring(colonIdx + 1).toIntOrNull()
      if (portCandidate != null && portCandidate in 1..65535) {
        return stripped.substring(0, colonIdx) to portCandidate
      }
    }
    return stripped to 443
  }

  private fun cidr(ip: String, prefixLen: Int, dcId: Int?): CidrRule {
    val ipInt = parseIpv4ToInt(ip) ?: error("Invalid CIDR IP: $ip")
    val mask = if (prefixLen == 0) 0 else (-1 shl (32 - prefixLen))
    return CidrRule(networkInt = ipInt and mask, maskInt = mask, dcId = dcId)
  }

  fun parseIpv4ToInt(ip: String): Int? {
    val parts = ip.split('.')
    if (parts.size != 4) return null
    var result = 0
    for (part in parts) {
      if (part.isEmpty() || part.length > 3) return null
      val octet = part.toIntOrNull() ?: return null
      if (octet !in 0..255) return null
      result = (result shl 8) or octet
    }
    return result
  }
}
