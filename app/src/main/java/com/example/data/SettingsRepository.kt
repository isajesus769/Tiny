package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.security.SecureRandom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.tinyDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "tiny_proxy_preferences"
)

class SettingsRepository(private val context: Context) {

  private object Keys {
    val BIND_HOST = stringPreferencesKey("bind_host")
    val PORT = intPreferencesKey("port")
    val MTPROTO_SECRET = stringPreferencesKey("mtproto_secret")
    val ROUTING_MODE = stringPreferencesKey("routing_mode")
    val CF_WORKER_DOMAIN = stringPreferencesKey("cf_worker_domain")
    val CF_CLEAN_IP = stringPreferencesKey("cf_clean_ip")
    val CUSTOM_DOMAIN = stringPreferencesKey("custom_domain")
    val CUSTOM_PATH = stringPreferencesKey("custom_path")
    val CUSTOM_SNI = stringPreferencesKey("custom_sni")
    val DC1_IP = stringPreferencesKey("dc1_ip")
    val DC2_IP = stringPreferencesKey("dc2_ip")
    val DC3_IP = stringPreferencesKey("dc3_ip")
    val DC4_IP = stringPreferencesKey("dc4_ip")
    val DC5_IP = stringPreferencesKey("dc5_ip")
    val ENABLE_TLS_FRAGMENT = booleanPreferencesKey("enable_tls_fragment")
    val TLS_FRAGMENT_SIZE = intPreferencesKey("tls_fragment_size")
    val ENABLE_DOH = booleanPreferencesKey("enable_doh")
    val ENABLE_PLAIN_WS80 = booleanPreferencesKey("enable_plain_ws80")
    val ENABLE_WS_POOL = booleanPreferencesKey("enable_ws_pool")
    val ENABLE_TCP_FALLBACK = booleanPreferencesKey("enable_tcp_fallback")
    val USE_WAKE_LOCK = booleanPreferencesKey("use_wake_lock")
    val AUTO_START_ON_BOOT = booleanPreferencesKey("auto_start_on_boot")
    val LANGUAGE = stringPreferencesKey("language")
    val DARK_THEME = booleanPreferencesKey("dark_theme")
  }

  val configFlow: Flow<ProxyConfig> = context.tinyDataStore.data.map { prefs ->
    val savedSecret = prefs[Keys.MTPROTO_SECRET]
    val routingMode = prefs[Keys.ROUTING_MODE]?.let { raw ->
      runCatching { RoutingMode.valueOf(raw) }.getOrNull()
    } ?: RoutingMode.OFFICIAL_WSS
    val language = prefs[Keys.LANGUAGE]?.let { raw ->
      runCatching { AppLanguage.valueOf(raw) }.getOrNull()
    } ?: AppLanguage.FA

    ProxyConfig(
      bindHost = prefs[Keys.BIND_HOST] ?: ProxyConfig.DEFAULT_BIND_HOST,
      port = prefs[Keys.PORT] ?: ProxyConfig.DEFAULT_PORT,
      mtprotoSecret = if (!savedSecret.isNullOrBlank() && savedSecret.length == 32) {
        savedSecret
      } else {
        ProxyConfig.DEFAULT_SECRET_PLACEHOLDER
      },
      routingMode = routingMode,
      cloudflareWorkerDomain = prefs[Keys.CF_WORKER_DOMAIN] ?: "",
      cloudflareCleanIp = prefs[Keys.CF_CLEAN_IP] ?: "",
      customDomain = prefs[Keys.CUSTOM_DOMAIN] ?: "",
      customPath = prefs[Keys.CUSTOM_PATH] ?: ProxyConfig.DEFAULT_WS_PATH,
      customSni = prefs[Keys.CUSTOM_SNI] ?: "",
      dcIpOverrides = mapOf(
        1 to (prefs[Keys.DC1_IP] ?: ProxyConfig.DEFAULT_DC_IP_OVERRIDES[1].orEmpty()),
        2 to (prefs[Keys.DC2_IP] ?: ProxyConfig.DEFAULT_DC_IP_OVERRIDES[2].orEmpty()),
        3 to (prefs[Keys.DC3_IP] ?: ProxyConfig.DEFAULT_DC_IP_OVERRIDES[3].orEmpty()),
        4 to (prefs[Keys.DC4_IP] ?: ProxyConfig.DEFAULT_DC_IP_OVERRIDES[4].orEmpty()),
        5 to (prefs[Keys.DC5_IP] ?: ProxyConfig.DEFAULT_DC_IP_OVERRIDES[5].orEmpty()),
      ),
      enableTlsFragment = prefs[Keys.ENABLE_TLS_FRAGMENT] ?: true,
      tlsFragmentSize = (prefs[Keys.TLS_FRAGMENT_SIZE] ?: ProxyConfig.DEFAULT_TLS_FRAGMENT_SIZE)
        .coerceIn(8, 128),
      enableDoh = prefs[Keys.ENABLE_DOH] ?: true,
      enablePlainWs80Fallback = prefs[Keys.ENABLE_PLAIN_WS80] ?: true,
      enableWsPool = prefs[Keys.ENABLE_WS_POOL] ?: true,
      enableTcpFallback = prefs[Keys.ENABLE_TCP_FALLBACK] ?: true,
      useWakeLock = prefs[Keys.USE_WAKE_LOCK] ?: true,
      autoStartOnBoot = prefs[Keys.AUTO_START_ON_BOOT] ?: false,
      language = language,
      darkTheme = prefs[Keys.DARK_THEME] ?: true,
    )
  }

  suspend fun ensureSecretInitialized() {
    context.tinyDataStore.edit { prefs ->
      val existing = prefs[Keys.MTPROTO_SECRET]
      if (existing.isNullOrBlank() || existing.length != 32) {
        prefs[Keys.MTPROTO_SECRET] = generateRandomHexSecret()
      }
    }
  }

  suspend fun getCurrentConfig(): ProxyConfig {
    ensureSecretInitialized()
    return configFlow.first()
  }

  suspend fun saveConfig(config: ProxyConfig) {
    context.tinyDataStore.edit { prefs ->
      prefs[Keys.BIND_HOST] = config.bindHost.trim().ifBlank { ProxyConfig.DEFAULT_BIND_HOST }
      prefs[Keys.PORT] = config.port.coerceIn(1024, 65535)
      val cleanSecret = config.mtprotoSecret.trim().lowercase()
      prefs[Keys.MTPROTO_SECRET] =
        if (cleanSecret.matches(HEX_32_REGEX)) cleanSecret else generateRandomHexSecret()
      prefs[Keys.ROUTING_MODE] = config.routingMode.name
      prefs[Keys.CF_WORKER_DOMAIN] = config.cloudflareWorkerDomain.trim()
      prefs[Keys.CF_CLEAN_IP] = config.cloudflareCleanIp.trim()
      prefs[Keys.CUSTOM_DOMAIN] = config.customDomain.trim()
      prefs[Keys.CUSTOM_PATH] = normalizePath(config.customPath)
      prefs[Keys.CUSTOM_SNI] = config.customSni.trim()
      prefs[Keys.DC1_IP] = config.dcIpOverrides[1]?.trim().orEmpty()
      prefs[Keys.DC2_IP] = config.dcIpOverrides[2]?.trim().orEmpty()
      prefs[Keys.DC3_IP] = config.dcIpOverrides[3]?.trim().orEmpty()
      prefs[Keys.DC4_IP] = config.dcIpOverrides[4]?.trim().orEmpty()
      prefs[Keys.DC5_IP] = config.dcIpOverrides[5]?.trim().orEmpty()
      prefs[Keys.ENABLE_TLS_FRAGMENT] = config.enableTlsFragment
      prefs[Keys.TLS_FRAGMENT_SIZE] = config.tlsFragmentSize.coerceIn(8, 128)
      prefs[Keys.ENABLE_DOH] = config.enableDoh
      prefs[Keys.ENABLE_PLAIN_WS80] = config.enablePlainWs80Fallback
      prefs[Keys.ENABLE_WS_POOL] = config.enableWsPool
      prefs[Keys.ENABLE_TCP_FALLBACK] = config.enableTcpFallback
      prefs[Keys.USE_WAKE_LOCK] = config.useWakeLock
      prefs[Keys.AUTO_START_ON_BOOT] = config.autoStartOnBoot
      prefs[Keys.LANGUAGE] = config.language.name
      prefs[Keys.DARK_THEME] = config.darkTheme
    }
  }

  suspend fun setLanguage(language: AppLanguage) {
    context.tinyDataStore.edit { prefs ->
      prefs[Keys.LANGUAGE] = language.name
    }
  }

  suspend fun setDarkTheme(dark: Boolean) {
    context.tinyDataStore.edit { prefs ->
      prefs[Keys.DARK_THEME] = dark
    }
  }

  suspend fun regenerateSecret(): String {
    val newSecret = generateRandomHexSecret()
    context.tinyDataStore.edit { prefs ->
      prefs[Keys.MTPROTO_SECRET] = newSecret
    }
    return newSecret
  }

  suspend fun resetDcOverridesToDefaults() {
    context.tinyDataStore.edit { prefs ->
      prefs[Keys.DC1_IP] = ProxyConfig.DEFAULT_DC_IP_OVERRIDES[1].orEmpty()
      prefs[Keys.DC2_IP] = ProxyConfig.DEFAULT_DC_IP_OVERRIDES[2].orEmpty()
      prefs[Keys.DC3_IP] = ProxyConfig.DEFAULT_DC_IP_OVERRIDES[3].orEmpty()
      prefs[Keys.DC4_IP] = ProxyConfig.DEFAULT_DC_IP_OVERRIDES[4].orEmpty()
      prefs[Keys.DC5_IP] = ProxyConfig.DEFAULT_DC_IP_OVERRIDES[5].orEmpty()
    }
  }

  companion object {
    private val HEX_32_REGEX = Regex("^[0-9a-f]{32}$")
    private val secureRandom = SecureRandom()

    fun generateRandomHexSecret(): String {
      val bytes = ByteArray(16)
      secureRandom.nextBytes(bytes)
      return bytes.joinToString("") { "%02x".format(it) }
    }

    fun normalizePath(raw: String): String {
      val trimmed = raw.trim()
      if (trimmed.isEmpty()) return ProxyConfig.DEFAULT_WS_PATH
      return if (trimmed.startsWith("/")) trimmed else "/$trimmed"
    }
  }
}
