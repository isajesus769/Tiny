package com.example.core

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection

/**
 * Lightweight DNS-over-HTTPS (DoH) resolver with sinkhole/DNS-poisoning guard.
 * Queries Cloudflare (1.1.1.1) and Google (8.8.8.8) JSON DoH endpoints directly
 * by IP to bypass poisoned ISP DNS resolvers (e.g., 10.10.34.35 sinkholes).
 */
object DohResolver {

  private data class CachedResolution(
    val ips: List<String>,
    val expiresAtMillis: Long,
  )

  private const val CACHE_TTL_MS = 5 * 60 * 1000L
  private val cache = ConcurrentHashMap<String, CachedResolution>()
  private val dataIpRegex = Regex("\"data\"\\s*:\\s*\"([0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,3})\"")

  private val dohProviders = listOf(
    "https://1.1.1.1/dns-query?name=%s&type=A",
    "https://1.0.0.1/dns-query?name=%s&type=A",
    "https://8.8.8.8/resolve?name=%s&type=A",
  )

  /**
   * Returns true if the IPv4 address is private, loopback, link-local,
   * unspecified, or a known ISP censorship sinkhole (e.g., 10.10.34.x).
   */
  fun isSinkholeOrPrivateIp(ip: String): Boolean {
    val clean = ip.trim()
    val ipv4 = TelegramDcCatalog.parseIpv4ToInt(clean) ?: return false
    val first = (ipv4 ushr 24) and 0xFF
    val second = (ipv4 ushr 16) and 0xFF
    return when {
      first == 0 -> true // 0.0.0.0/8
      first == 10 -> true // 10.0.0.0/8 (includes Iran 10.10.34.34/35/36 sinkhole)
      first == 127 -> true // 127.0.0.0/8 loopback
      first == 169 && second == 254 -> true // link-local
      first == 172 && second in 16..31 -> true // 172.16.0.0/12
      first == 192 && second == 168 -> true // 192.168.0.0/16
      first == 100 && second in 64..127 -> true // CGNAT 100.64.0.0/10
      else -> false
    }
  }

  /**
   * Resolves [hostOrIp] to a clean public IP address.
   * - If [hostOrIp] is already an IP literal, returns it immediately.
   * - If [useDoh] is true, tries cached/live DoH first (skipping sinkhole IPs).
   * - Falls back to system DNS only if it yields a non-sinkhole public IP.
   */
  fun resolveCleanIp(hostOrIp: String, useDoh: Boolean): String? {
    val target = hostOrIp.trim()
    if (target.isEmpty()) return null
    if (TelegramDcCatalog.isValidIpLiteral(target)) return target

    val key = target.lowercase()
    val now = System.currentTimeMillis()
    val cached = cache[key]
    if (cached != null && cached.expiresAtMillis > now && cached.ips.isNotEmpty()) {
      return cached.ips.first()
    }

    if (useDoh) {
      val dohIps = queryDoh(target)
      if (dohIps.isNotEmpty()) {
        cache[key] = CachedResolution(dohIps, now + CACHE_TTL_MS)
        return dohIps.first()
      }
    }

    // Fallback to system DNS while strictly guarding against sinkhole responses
    val systemIps = runCatching {
      InetAddress.getAllByName(target)
        .mapNotNull { it.hostAddress }
        .filter { !isSinkholeOrPrivateIp(it) }
    }.getOrDefault(emptyList())

    if (systemIps.isNotEmpty()) {
      cache[key] = CachedResolution(systemIps, now + 60_000L)
      return systemIps.first()
    }
    return null
  }

  /**
   * Checks whether system DNS currently poisons [host] to a private/sinkhole IP.
   */
  fun detectSystemDnsPoisoning(host: String): Boolean {
    return runCatching {
      val addrs = InetAddress.getAllByName(host).mapNotNull { it.hostAddress }
      addrs.isNotEmpty() && addrs.all { isSinkholeOrPrivateIp(it) }
    }.getOrDefault(false)
  }

  private fun queryDoh(host: String): List<String> {
    val encoded = URLEncoder.encode(host, "UTF-8")
    for (template in dohProviders) {
      val urlStr = String.format(template, encoded)
      val ips = runCatching {
        val conn = (URL(urlStr).openConnection() as HttpsURLConnection).apply {
          connectTimeout = 3500
          readTimeout = 3500
          requestMethod = "GET"
          setRequestProperty("Accept", "application/dns-json")
        }
        try {
          if (conn.responseCode != 200) return@runCatching emptyList<String>()
          val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
          parseIpsFromDnsJson(body)
        } finally {
          conn.disconnect()
        }
      }.getOrDefault(emptyList())

      if (ips.isNotEmpty()) return ips
    }
    return emptyList()
  }

  internal fun parseIpsFromDnsJson(json: String): List<String> {
    return dataIpRegex.findAll(json)
      .map { it.groupValues[1] }
      .filter { TelegramDcCatalog.parseIpv4ToInt(it) != null && !isSinkholeOrPrivateIp(it) }
      .distinct()
      .toList()
  }
}
