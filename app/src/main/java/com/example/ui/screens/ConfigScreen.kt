package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.TelegramDcCatalog
import com.example.data.AppLanguage
import com.example.data.ProxyConfig
import com.example.data.RoutingMode
import com.example.ui.components.LtrMonoText
import com.example.ui.components.TechnicalCard
import com.example.ui.i18n.LocalTinyStrings
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun ConfigScreen(
  config: ProxyConfig,
  onSaveConfig: (ProxyConfig) -> Unit,
  onRegenerateSecret: () -> Unit,
  onResetDcDefaults: () -> Unit,
  onLanguageChange: (AppLanguage) -> Unit,
  onDarkThemeChange: (Boolean) -> Unit,
  onCopyWorkerScript: (String) -> Unit,
  onShowMessage: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val strings = LocalTinyStrings.current
  val colors = MaterialTheme.colorScheme

  var bindHost by remember(config.bindHost) { mutableStateOf(config.bindHost) }
  var portText by remember(config.port) { mutableStateOf(config.port.toString()) }
  var routingMode by remember(config.routingMode) { mutableStateOf(config.routingMode) }
  var workerDomain by remember(config.cloudflareWorkerDomain) { mutableStateOf(config.cloudflareWorkerDomain) }
  var cfCleanIp by remember(config.cloudflareCleanIp) { mutableStateOf(config.cloudflareCleanIp) }
  var customDomain by remember(config.customDomain) { mutableStateOf(config.customDomain) }
  var customPath by remember(config.customPath) { mutableStateOf(config.customPath) }
  var customSni by remember(config.customSni) { mutableStateOf(config.customSni) }
  var dc1Ip by remember(config.dcIpOverrides) { mutableStateOf(config.dcIpOverrides[1].orEmpty()) }
  var dc2Ip by remember(config.dcIpOverrides) { mutableStateOf(config.dcIpOverrides[2].orEmpty()) }
  var dc3Ip by remember(config.dcIpOverrides) { mutableStateOf(config.dcIpOverrides[3].orEmpty()) }
  var dc4Ip by remember(config.dcIpOverrides) { mutableStateOf(config.dcIpOverrides[4].orEmpty()) }
  var dc5Ip by remember(config.dcIpOverrides) { mutableStateOf(config.dcIpOverrides[5].orEmpty()) }
  var enableTlsFragment by remember(config.enableTlsFragment) { mutableStateOf(config.enableTlsFragment) }
  var tlsFragmentSize by remember(config.tlsFragmentSize) { mutableIntStateOf(config.tlsFragmentSize) }
  var enableDoh by remember(config.enableDoh) { mutableStateOf(config.enableDoh) }
  var enablePlainWs80 by remember(config.enablePlainWs80Fallback) { mutableStateOf(config.enablePlainWs80Fallback) }
  var enableWsPool by remember(config.enableWsPool) { mutableStateOf(config.enableWsPool) }
  var enableTcpFallback by remember(config.enableTcpFallback) { mutableStateOf(config.enableTcpFallback) }
  var useWakeLock by remember(config.useWakeLock) { mutableStateOf(config.useWakeLock) }
  var autoStartOnBoot by remember(config.autoStartOnBoot) { mutableStateOf(config.autoStartOnBoot) }
  var validationError by remember { mutableStateOf<String?>(null) }
  var showWorkerGuideDialog by remember { mutableStateOf(false) }

  LaunchedEffect(config.dcIpOverrides) {
    dc1Ip = config.dcIpOverrides[1].orEmpty()
    dc2Ip = config.dcIpOverrides[2].orEmpty()
    dc3Ip = config.dcIpOverrides[3].orEmpty()
    dc4Ip = config.dcIpOverrides[4].orEmpty()
    dc5Ip = config.dcIpOverrides[5].orEmpty()
  }

  val monoFieldStyle = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    fontSize = 13.sp,
    color = colors.onSurface,
  )

  fun validateAndSave() {
    val parsedPort = portText.trim().toIntOrNull()
    if (parsedPort == null || parsedPort !in 1024..65535) {
      validationError = strings.invalidPortError
      return
    }
    if (routingMode == RoutingMode.CLOUDFLARE_WORKER) {
      if (workerDomain.trim().isEmpty()) {
        validationError = strings.workerDomainRequiredError
        return
      }
      if (!TelegramDcCatalog.isValidIpLiteral(cfCleanIp.trim())) {
        validationError = strings.invalidCfIpError
        return
      }
    }
    if (routingMode == RoutingMode.CUSTOM_DOMAIN && customDomain.trim().isEmpty()) {
      validationError = strings.customDomainRequiredError
      return
    }
    val overrides = mapOf(
      1 to dc1Ip.trim(),
      2 to dc2Ip.trim(),
      3 to dc3Ip.trim(),
      4 to dc4Ip.trim(),
      5 to dc5Ip.trim(),
    )
    if (overrides.values.any { !TelegramDcCatalog.isValidIpLiteral(it) }) {
      validationError = strings.invalidIpError
      return
    }

    validationError = null
    onSaveConfig(
      config.copy(
        bindHost = bindHost,
        port = parsedPort,
        routingMode = routingMode,
        cloudflareWorkerDomain = workerDomain.trim(),
        cloudflareCleanIp = cfCleanIp.trim(),
        customDomain = customDomain.trim(),
        customPath = customPath.trim().ifBlank { ProxyConfig.DEFAULT_WS_PATH },
        customSni = customSni.trim(),
        dcIpOverrides = overrides,
        enableTlsFragment = enableTlsFragment,
        tlsFragmentSize = tlsFragmentSize,
        enableDoh = enableDoh,
        enablePlainWs80Fallback = enablePlainWs80,
        enableWsPool = enableWsPool,
        enableTcpFallback = enableTcpFallback,
        useWakeLock = useWakeLock,
        autoStartOnBoot = autoStartOnBoot,
      )
    )
    onShowMessage(strings.settingsSaved)
  }

  if (showWorkerGuideDialog) {
    AlertDialog(
      onDismissRequest = { showWorkerGuideDialog = false },
      title = { Text(strings.workerGuideTitle, style = MaterialTheme.typography.titleMedium) },
      text = {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = strings.workerGuideSteps,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
          )
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(max = 220.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(colors.surfaceContainerLowest)
              .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp))
              .padding(10.dp)
              .verticalScroll(rememberScrollState()),
          ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
              Text(
                text = TelegramDcCatalog.CLOUDFLARE_WORKER_JS,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                color = colors.primary,
              )
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onCopyWorkerScript(TelegramDcCatalog.CLOUDFLARE_WORKER_JS)
            showWorkerGuideDialog = false
          },
          modifier = Modifier.testTag("copy_worker_script_button"),
        ) {
          Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text(strings.copyWorkerScript)
        }
      },
      dismissButton = {
        TextButton(onClick = { showWorkerGuideDialog = false }) {
          Text(strings.closeDialog)
        }
      },
    )
  }

  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter,
  ) {
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .widthIn(max = 760.dp),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      // Section 1: Routing & Cloudflare Worker / Custom Domain
      item(key = "section_routing") {
        ConfigSectionCard(
          icon = Icons.Default.CloudQueue,
          title = strings.sectionRouting,
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            FilterChip(
              selected = routingMode == RoutingMode.OFFICIAL_WSS,
              onClick = { routingMode = RoutingMode.OFFICIAL_WSS },
              label = { Text(strings.routeOfficialWss) },
              modifier = Modifier.testTag("route_official_chip"),
            )
            FilterChip(
              selected = routingMode == RoutingMode.CLOUDFLARE_WORKER,
              onClick = { routingMode = RoutingMode.CLOUDFLARE_WORKER },
              label = { Text(strings.routeCloudflareWorker) },
              modifier = Modifier.testTag("route_worker_chip"),
            )
            FilterChip(
              selected = routingMode == RoutingMode.CUSTOM_DOMAIN,
              onClick = { routingMode = RoutingMode.CUSTOM_DOMAIN },
              label = { Text(strings.routeCustomDomain) },
              modifier = Modifier.testTag("route_custom_chip"),
            )
          }

          if (routingMode == RoutingMode.CLOUDFLARE_WORKER) {
            LtrFieldWrapper {
              OutlinedTextField(
                value = workerDomain,
                onValueChange = { workerDomain = it },
                label = { Text(strings.workerDomainLabel) },
                placeholder = { Text(strings.workerDomainHint) },
                textStyle = monoFieldStyle,
                singleLine = true,
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("worker_domain_input"),
              )
            }
            LtrFieldWrapper {
              OutlinedTextField(
                value = cfCleanIp,
                onValueChange = { cfCleanIp = it },
                label = { Text(strings.workerCleanIpLabel) },
                placeholder = { Text(strings.workerCleanIpHint) },
                textStyle = monoFieldStyle,
                singleLine = true,
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("worker_clean_ip_input"),
              )
            }
            OutlinedButton(
              onClick = { showWorkerGuideDialog = true },
              modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .testTag("open_worker_guide_button"),
              shape = RoundedCornerShape(10.dp),
            ) {
              Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text(strings.workerGuideButton)
            }
          }

          if (routingMode == RoutingMode.CUSTOM_DOMAIN) {
            LtrFieldWrapper {
              OutlinedTextField(
                value = customDomain,
                onValueChange = { customDomain = it },
                label = { Text(strings.customDomainLabel) },
                placeholder = { Text(strings.customDomainHint) },
                textStyle = monoFieldStyle,
                singleLine = true,
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("custom_domain_input"),
              )
            }
            LtrFieldWrapper {
              OutlinedTextField(
                value = customPath,
                onValueChange = { customPath = it },
                label = { Text(strings.customPathLabel) },
                textStyle = monoFieldStyle,
                singleLine = true,
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("custom_path_input"),
              )
            }
          }

          LtrFieldWrapper {
            OutlinedTextField(
              value = customSni,
              onValueChange = { customSni = it },
              label = { Text(strings.customSniLabel) },
              placeholder = { Text(strings.customSniHint) },
              textStyle = monoFieldStyle,
              singleLine = true,
              modifier = Modifier
                .fillMaxWidth()
                .testTag("custom_sni_input"),
            )
          }
        }
      }

      // Section 2: DPI & Censorship Bypass
      item(key = "section_bypass") {
        ConfigSectionCard(
          icon = Icons.Default.Shield,
          title = strings.sectionBypass,
        ) {
          ConfigToggleRow(
            title = strings.enableTlsFragmentTitle,
            subtitle = strings.enableTlsFragmentDesc,
            checked = enableTlsFragment,
            onCheckedChange = { enableTlsFragment = it },
            tag = "toggle_tls_fragment",
          )
          if (enableTlsFragment) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = strings.tlsFragmentSizeLabel,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.weight(1f),
              )
              listOf(12, 20, 40).forEach { chunk ->
                FilterChip(
                  selected = tlsFragmentSize == chunk,
                  onClick = { tlsFragmentSize = chunk },
                  label = { LtrMonoText("${chunk}B", fontSize = 11.sp) },
                )
              }
            }
          }
          HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
          ConfigToggleRow(
            title = strings.enableDohTitle,
            subtitle = strings.enableDohDesc,
            checked = enableDoh,
            onCheckedChange = { enableDoh = it },
            tag = "toggle_doh",
          )
          HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
          ConfigToggleRow(
            title = strings.enablePlainWs80Title,
            subtitle = strings.enablePlainWs80Desc,
            checked = enablePlainWs80,
            onCheckedChange = { enablePlainWs80 = it },
            tag = "toggle_ws80_fallback",
          )
        }
      }

      // Section 3: Local Listener
      item(key = "section_listener") {
        ConfigSectionCard(
          icon = Icons.Default.Router,
          title = strings.sectionListener,
        ) {
          Text(
            text = strings.bindHostLabel,
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurfaceVariant,
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            FilterChip(
              selected = bindHost == "127.0.0.1",
              onClick = { bindHost = "127.0.0.1" },
              label = { Text(strings.bindLocalOnly) },
              modifier = Modifier.testTag("bind_local_chip"),
            )
            FilterChip(
              selected = bindHost == "0.0.0.0",
              onClick = { bindHost = "0.0.0.0" },
              label = { Text(strings.bindLanAll) },
              modifier = Modifier.testTag("bind_lan_chip"),
            )
          }

          LtrFieldWrapper {
            OutlinedTextField(
              value = portText,
              onValueChange = { input ->
                if (input.length <= 5 && input.all { it.isDigit() }) {
                  portText = input
                }
              },
              label = { Text(strings.listenPortLabel) },
              textStyle = monoFieldStyle,
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("port_input"),
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = strings.mtprotoSecretLabel,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
              )
              Spacer(Modifier.height(4.dp))
              LtrMonoText(
                text = "dd${config.mtprotoSecret}",
                color = colors.primary,
                fontSize = 11.sp,
                maxLines = 2,
              )
            }
            IconButton(
              onClick = onRegenerateSecret,
              modifier = Modifier.testTag("regenerate_secret_button"),
            ) {
              Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = strings.regenerateSecret,
                tint = colors.primary,
              )
            }
          }
        }
      }

      // Section 4: Per-DC IP Overrides (--dc-ip)
      item(key = "section_dc_overrides") {
        ConfigSectionCard(
          icon = Icons.Default.Dns,
          title = strings.sectionDcOverrides,
          headerTrailing = {
            TextButton(
              onClick = onResetDcDefaults,
              modifier = Modifier.testTag("reset_dc_defaults_button"),
            ) {
              Text(strings.resetDcDefaults)
            }
          },
        ) {
          Text(
            text = strings.dcOverridesDesc,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
          )

          DcIpRow("DC1", "Pluto", dc1Ip, { dc1Ip = it }, strings.dcOverrideHint, monoFieldStyle)
          DcIpRow("DC2", "Venus", dc2Ip, { dc2Ip = it }, strings.dcOverrideHint, monoFieldStyle)
          DcIpRow("DC3", "Aurora", dc3Ip, { dc3Ip = it }, strings.dcOverrideHint, monoFieldStyle)
          DcIpRow("DC4", "Vesta", dc4Ip, { dc4Ip = it }, strings.dcOverrideHint, monoFieldStyle)
          DcIpRow("DC5", "Flora", dc5Ip, { dc5Ip = it }, strings.dcOverrideHint, monoFieldStyle)
        }
      }

      // Section 5: Engine Resilience & System
      item(key = "section_behavior") {
        ConfigSectionCard(
          icon = Icons.Default.Tune,
          title = strings.sectionBehavior,
        ) {
          ConfigToggleRow(
            title = strings.enableWsPoolTitle,
            subtitle = strings.enableWsPoolDesc,
            checked = enableWsPool,
            onCheckedChange = { enableWsPool = it },
            tag = "toggle_ws_pool",
          )
          HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
          ConfigToggleRow(
            title = strings.enableTcpFallbackTitle,
            subtitle = strings.enableTcpFallbackDesc,
            checked = enableTcpFallback,
            onCheckedChange = { enableTcpFallback = it },
            tag = "toggle_tcp_fallback",
          )
          HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
          ConfigToggleRow(
            title = strings.wakeLockTitle,
            subtitle = strings.wakeLockDesc,
            checked = useWakeLock,
            onCheckedChange = { useWakeLock = it },
            tag = "toggle_wake_lock",
          )
          HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
          ConfigToggleRow(
            title = strings.autoStartBootTitle,
            subtitle = strings.autoStartBootDesc,
            checked = autoStartOnBoot,
            onCheckedChange = { autoStartOnBoot = it },
            tag = "toggle_autostart_boot",
          )
        }
      }

      // Section 6: Language & Theme
      item(key = "section_appearance") {
        ConfigSectionCard(
          icon = Icons.Default.Palette,
          title = strings.sectionAppearance,
        ) {
          Text(
            text = strings.languageLabel,
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
              selected = config.language == AppLanguage.FA,
              onClick = { onLanguageChange(AppLanguage.FA) },
              label = { Text("فارسی (RTL)") },
              modifier = Modifier.testTag("lang_fa_chip"),
            )
            FilterChip(
              selected = config.language == AppLanguage.EN,
              onClick = { onLanguageChange(AppLanguage.EN) },
              label = { Text("English (LTR)") },
              modifier = Modifier.testTag("lang_en_chip"),
            )
          }

          Text(
            text = strings.themeLabel,
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
              selected = config.darkTheme,
              onClick = { onDarkThemeChange(true) },
              label = { Text(strings.darkMode) },
              modifier = Modifier.testTag("theme_dark_chip"),
            )
            FilterChip(
              selected = !config.darkTheme,
              onClick = { onDarkThemeChange(false) },
              label = { Text(strings.lightMode) },
              modifier = Modifier.testTag("theme_light_chip"),
            )
          }
        }
      }

      // Validation Error & Save Action
      item(key = "save_section") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          if (validationError != null) {
            Text(
              text = validationError.orEmpty(),
              style = MaterialTheme.typography.bodySmall,
              color = colors.error,
              modifier = Modifier.padding(horizontal = 4.dp),
            )
          }

          Button(
            onClick = { validateAndSave() },
            modifier = Modifier
              .fillMaxWidth()
              .height(52.dp)
              .testTag("save_config_button"),
            shape = RoundedCornerShape(14.dp),
          ) {
            Icon(
              imageVector = Icons.Default.Save,
              contentDescription = null,
              modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
              text = strings.saveSettings,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
          }
          Spacer(Modifier.height(12.dp))
        }
      }
    }
  }
}

@Composable
private fun ConfigSectionCard(
  icon: ImageVector,
  title: String,
  headerTrailing: (@Composable () -> Unit)? = null,
  content: @Composable () -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  TechnicalCard {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(20.dp),
          )
          Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
          )
        }
        headerTrailing?.invoke()
      }
      content()
    }
  }
}

@Composable
private fun DcIpRow(
  dcLabel: String,
  dcName: String,
  value: String,
  onValueChange: (String) -> Unit,
  placeholder: String,
  textStyle: TextStyle,
) {
  LtrFieldWrapper {
    OutlinedTextField(
      value = value,
      onValueChange = onValueChange,
      label = { Text("$dcLabel — $dcName") },
      placeholder = { Text(placeholder) },
      textStyle = textStyle,
      singleLine = true,
      modifier = Modifier
        .fillMaxWidth()
        .testTag("dc_ip_${dcLabel.lowercase()}_input"),
    )
  }
}

@Composable
private fun ConfigToggleRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  tag: String,
) {
  val colors = MaterialTheme.colorScheme
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(
      modifier = Modifier
        .weight(1f)
        .padding(end = 12.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = colors.onSurface,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant,
      )
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = Modifier.testTag(tag),
    )
  }
}

@Composable
private fun LtrFieldWrapper(content: @Composable () -> Unit) {
  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    content()
  }
}
