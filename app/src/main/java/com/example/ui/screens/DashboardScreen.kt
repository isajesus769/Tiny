package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ProxyConfig
import com.example.data.ProxyRuntimeState
import com.example.data.ProxyStatus
import com.example.data.RoutingMode
import com.example.ui.components.LtrMonoText
import com.example.ui.components.StatusBeaconBadge
import com.example.ui.components.TechnicalCard
import com.example.ui.components.TelemetryMetricTile
import com.example.ui.components.ThroughputSparklineCard
import com.example.ui.i18n.LocalTinyStrings
import com.example.ui.i18n.TelemetryFormatter
import kotlinx.coroutines.delay

@Composable
fun DashboardScreen(
  config: ProxyConfig,
  runtime: ProxyRuntimeState,
  needsRestart: Boolean,
  onStartClick: () -> Unit,
  onStopClick: () -> Unit,
  onRestartClick: () -> Unit,
  onOpenTelegramLink: (String) -> Unit,
  onCopyLink: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val strings = LocalTinyStrings.current
  val colors = MaterialTheme.colorScheme
  val isRunning = runtime.status == ProxyStatus.RUNNING
  val isStarting = runtime.status == ProxyStatus.STARTING

  var useMtprotoLink by rememberSaveable { mutableStateOf(false) }
  var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

  LaunchedEffect(isRunning) {
    while (isRunning) {
      nowMillis = System.currentTimeMillis()
      delay(1000L)
    }
  }

  val activeTelegramUri = if (useMtprotoLink) config.mtprotoLink else config.socksLink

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
      // Restart Banner if config changed while active
      item(key = "restart_banner") {
        AnimatedVisibility(visible = needsRestart && isRunning) {
          TechnicalCard(
            containerColor = colors.tertiaryContainer,
            borderColor = colors.tertiary.copy(alpha = 0.55f),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = strings.restartToApplyBanner,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onTertiaryContainer,
                modifier = Modifier.weight(1f),
              )
              Spacer(Modifier.width(8.dp))
              TextButton(
                onClick = onRestartClick,
                modifier = Modifier.testTag("restart_proxy_button"),
              ) {
                Icon(
                  imageVector = Icons.Default.Refresh,
                  contentDescription = strings.restartProxy,
                  tint = colors.tertiary,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(strings.restartProxy, color = colors.tertiary)
              }
            }
          }
        }
      }

      // Hero Power & Status Control Card
      item(key = "hero_power_card") {
        val glowColor by animateColorAsState(
          targetValue = when (runtime.status) {
            ProxyStatus.RUNNING -> colors.secondary
            ProxyStatus.STARTING -> colors.primary
            ProxyStatus.ERROR -> colors.error
            ProxyStatus.STOPPED -> colors.primary.copy(alpha = 0.35f)
          },
          animationSpec = spring(),
          label = "hero_glow",
        )

        TechnicalCard(
          borderColor = if (isRunning) colors.secondary.copy(alpha = 0.5f) else colors.outlineVariant,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .drawBehind {
                drawCircle(
                  brush = Brush.radialGradient(
                    colors = listOf(glowColor.copy(alpha = if (isRunning) 0.22f else 0.08f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.32f),
                    radius = size.width * 0.65f,
                  ),
                )
              }
              .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              StatusBeaconBadge(status = runtime.status)
              LtrMonoText(
                text = if (isRunning) TelemetryFormatter.formatUptime(runtime.startedAtMillis, nowMillis) else "00:00:00",
                color = if (isRunning) colors.secondary else colors.onSurfaceVariant,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
              )
            }

            // Endpoint & Transport Summary Row
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.surfaceContainerLowest)
                .border(1.dp, colors.outlineVariant.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                  text = strings.localEndpoint,
                  style = MaterialTheme.typography.labelMedium,
                  color = colors.onSurfaceVariant,
                )
                LtrMonoText(
                  text = "${config.bindHost}:${config.port}",
                  color = colors.primary,
                  fontSize = 17.sp,
                  fontWeight = FontWeight.Bold,
                )
              }

              Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Text(
                  text = strings.routingActiveLabel,
                  style = MaterialTheme.typography.labelMedium,
                  color = colors.onSurfaceVariant,
                )
                Text(
                  text = when (config.routingMode) {
                    RoutingMode.CLOUDFLARE_WORKER -> strings.routeCloudflareWorker
                    RoutingMode.CUSTOM_DOMAIN -> strings.routeCustomDomain
                    RoutingMode.OFFICIAL_WSS -> strings.routeOfficialWss
                  },
                  style = MaterialTheme.typography.labelLarge,
                  color = colors.onSurface,
                )
                val bypassSummary = buildList {
                  if (config.enableDoh) add("DoH")
                  if (config.enableTlsFragment) add("Frag")
                  if (config.enablePlainWs80Fallback) add("WS:80")
                }.joinToString(" · ")
                if (bypassSummary.isNotEmpty()) {
                  LtrMonoText(
                    text = bypassSummary,
                    color = colors.secondary,
                    fontSize = 10.sp,
                  )
                }
              }
            }

            // Error display if bind failed
            if (runtime.status == ProxyStatus.ERROR && !runtime.errorMessage.isNullOrBlank()) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(10.dp))
                  .background(colors.errorContainer)
                  .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Default.Info,
                  contentDescription = null,
                  tint = colors.error,
                  modifier = Modifier.size(18.dp),
                )
                LtrMonoText(
                  text = runtime.errorMessage,
                  color = colors.onErrorContainer,
                  fontSize = 11.sp,
                  maxLines = 3,
                )
              }
            }

            // Primary Start / Stop Action Button
            Button(
              onClick = {
                if (isRunning || isStarting) onStopClick() else onStartClick()
              },
              modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("power_toggle_button"),
              shape = RoundedCornerShape(14.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = if (isRunning || isStarting) colors.errorContainer else colors.primary,
                contentColor = if (isRunning || isStarting) colors.error else colors.onPrimary,
              ),
            ) {
              Icon(
                imageVector = Icons.Default.PowerSettingsNew,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
              )
              Spacer(Modifier.width(10.dp))
              Text(
                text = if (isRunning || isStarting) strings.stopProxy else strings.startProxy,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
              )
            }
          }
        }
      }

      // One-Tap Telegram Integration Card
      item(key = "telegram_connect_card") {
        TechnicalCard {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = strings.oneTapConnectTitle,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
              )
              Text(
                text = strings.oneTapConnectHint,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              FilterChip(
                selected = !useMtprotoLink,
                onClick = { useMtprotoLink = false },
                label = { Text(strings.socksModeChip) },
                modifier = Modifier.testTag("mode_socks5_chip"),
              )
              FilterChip(
                selected = useMtprotoLink,
                onClick = { useMtprotoLink = true },
                label = { Text(strings.mtprotoModeChip) },
                modifier = Modifier.testTag("mode_mtproto_chip"),
              )
            }

            Box(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.surfaceContainerLowest)
                .border(1.dp, colors.outlineVariant.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
              LtrMonoText(
                text = activeTelegramUri,
                color = colors.onSurfaceVariant,
                fontSize = 11.sp,
                maxLines = 2,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Button(
                onClick = { onOpenTelegramLink(activeTelegramUri) },
                modifier = Modifier
                  .weight(1.4f)
                  .height(48.dp)
                  .testTag("open_telegram_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                  containerColor = colors.secondary,
                  contentColor = colors.onSecondary,
                ),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Filled.Send,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(strings.openInTelegram, fontWeight = FontWeight.SemiBold)
              }

              OutlinedButton(
                onClick = { onCopyLink(activeTelegramUri) },
                modifier = Modifier
                  .weight(1f)
                  .height(48.dp)
                  .testTag("copy_link_button"),
                shape = RoundedCornerShape(12.dp),
              ) {
                Icon(
                  imageVector = Icons.Default.ContentCopy,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(strings.copyLink)
              }
            }
          }
        }
      }

      // Live Throughput Chart
      item(key = "throughput_chart") {
        ThroughputSparklineCard(
          samples = runtime.speedHistory,
          currentDownBps = runtime.currentSpeedDownBps,
          currentUpBps = runtime.currentSpeedUpBps,
          isRunning = isRunning,
        )
      }

      // Telemetry Counters 2x2 Grid
      item(key = "telemetry_grid") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            TelemetryMetricTile(
              icon = Icons.Default.WifiTethering,
              label = strings.activeTunnels,
              value = runtime.activeConnections.toString(),
              subtitle = "${strings.totalTunnels}: ${runtime.totalConnections}",
              accentColor = colors.secondary,
              modifier = Modifier.weight(1f),
            )
            TelemetryMetricTile(
              icon = Icons.Default.Hub,
              label = strings.wsTunnels,
              value = runtime.wsConnections.toString(),
              subtitle = "${strings.tcpFallbacks}: ${runtime.tcpFallbackConnections}",
              accentColor = colors.primary,
              modifier = Modifier.weight(1f),
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            TelemetryMetricTile(
              icon = Icons.Default.SwapVert,
              label = strings.totalDownloaded,
              value = TelemetryFormatter.formatBytes(runtime.totalBytesDown),
              subtitle = "↑ ${TelemetryFormatter.formatBytes(runtime.totalBytesUp)}",
              accentColor = colors.secondary,
              modifier = Modifier.weight(1f),
            )
            TelemetryMetricTile(
              icon = Icons.Default.Schedule,
              label = strings.sessionUptime,
              value = if (isRunning) {
                TelemetryFormatter.formatUptime(runtime.startedAtMillis, nowMillis)
              } else {
                "--:--:--"
              },
              subtitle = if (config.enableWsPool) "POOL: ON" else "POOL: OFF",
              accentColor = colors.tertiary,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }

      // Quick Settings Tile Tip
      item(key = "quick_tile_tip") {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceContainerHigh.copy(alpha = 0.55f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Box(
            modifier = Modifier
              .size(28.dp)
              .clip(CircleShape)
              .background(colors.primaryContainer),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Default.Info,
              contentDescription = null,
              tint = colors.primary,
              modifier = Modifier.size(16.dp),
            )
          }
          Text(
            text = strings.quickTileTip,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
          )
        }
      }
    }
  }
}
