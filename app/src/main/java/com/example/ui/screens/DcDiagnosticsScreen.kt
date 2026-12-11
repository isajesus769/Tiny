package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DcProbeResult
import com.example.data.DcProbeStatus
import com.example.data.NetworkBlockDiagnosis
import com.example.ui.components.LtrMonoText
import com.example.ui.components.TechnicalCard
import com.example.ui.i18n.LocalTinyStrings

@Composable
fun DcDiagnosticsScreen(
  probes: List<DcProbeResult>,
  diagnosis: NetworkBlockDiagnosis,
  isProbingAll: Boolean,
  onProbeAll: () -> Unit,
  onProbeSingle: (Int) -> Unit,
  onEnableDirectBypass: () -> Unit,
  onOpenWorkerConfig: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val strings = LocalTinyStrings.current
  val colors = MaterialTheme.colorScheme

  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter,
  ) {
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .widthIn(max = 760.dp),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item(key = "dc_header") {
        TechnicalCard {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Box(
                modifier = Modifier
                  .size(38.dp)
                  .clip(RoundedCornerShape(10.dp))
                  .background(colors.primaryContainer),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = Icons.Default.Speed,
                  contentDescription = null,
                  tint = colors.primary,
                  modifier = Modifier.size(22.dp),
                )
              }
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = strings.dcDiagnosticsTitle,
                  style = MaterialTheme.typography.titleMedium,
                  color = colors.onSurface,
                )
                Text(
                  text = strings.dcDiagnosticsSubtitle,
                  style = MaterialTheme.typography.bodySmall,
                  color = colors.onSurfaceVariant,
                )
              }
            }

            Button(
              onClick = onProbeAll,
              enabled = !isProbingAll,
              modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("probe_all_dcs_button"),
              shape = RoundedCornerShape(12.dp),
            ) {
              if (isProbingAll) {
                CircularProgressIndicator(
                  modifier = Modifier.size(18.dp),
                  strokeWidth = 2.dp,
                  color = colors.onPrimary,
                )
                Spacer(Modifier.width(10.dp))
                Text(strings.testingDcs, fontWeight = FontWeight.SemiBold)
              } else {
                Icon(
                  imageVector = Icons.Default.NetworkPing,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(strings.testAllDcs, fontWeight = FontWeight.SemiBold)
              }
            }
          }
        }
      }

      // Actionable Network Blockage Diagnosis Card
      item(key = "diagnosis_card") {
        AnimatedVisibility(visible = diagnosis != NetworkBlockDiagnosis.NONE) {
          val (title, body, isWorkerAction) = when (diagnosis) {
            NetworkBlockDiagnosis.DNS_POISONING ->
              Triple(strings.diagDnsPoisonTitle, strings.diagDnsPoisonBody, false)
            NetworkBlockDiagnosis.TLS_SNI_DPI ->
              Triple(strings.diagTlsDpiTitle, strings.diagTlsDpiBody, false)
            NetworkBlockDiagnosis.TELEGRAM_IP_BLOCKED ->
              Triple(strings.diagIpBlockedTitle, strings.diagIpBlockedBody, true)
            NetworkBlockDiagnosis.WORKER_MISCONFIGURED ->
              Triple(strings.diagWorkerErrorTitle, strings.diagWorkerErrorBody, true)
            NetworkBlockDiagnosis.NONE -> Triple("", "", false)
          }

          TechnicalCard(
            containerColor = colors.tertiaryContainer,
            borderColor = colors.tertiary.copy(alpha = 0.6f),
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Default.WarningAmber,
                  contentDescription = null,
                  tint = colors.tertiary,
                  modifier = Modifier.size(20.dp),
                )
                Text(
                  text = title,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  color = colors.onTertiaryContainer,
                )
              }
              Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onTertiaryContainer.copy(alpha = 0.9f),
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                if (!isWorkerAction) {
                  Button(
                    onClick = onEnableDirectBypass,
                    modifier = Modifier
                      .weight(1f)
                      .testTag("diag_enable_bypass_button"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                      containerColor = colors.tertiary,
                      contentColor = colors.onTertiary,
                    ),
                  ) {
                    Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.diagEnableDirectBypassAction, style = MaterialTheme.typography.labelLarge)
                  }
                }
                Button(
                  onClick = onOpenWorkerConfig,
                  modifier = Modifier
                    .weight(1f)
                    .testTag("diag_open_worker_button"),
                  shape = RoundedCornerShape(10.dp),
                  colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                  ),
                ) {
                  Icon(Icons.Default.CloudQueue, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text(strings.diagOpenWorkerSetupAction, style = MaterialTheme.typography.labelLarge)
                }
              }
            }
          }
        }
      }

      items(probes, key = { it.dcId }) { dc ->
        DcProbeCard(
          probe = dc,
          onProbeSingle = { onProbeSingle(dc.dcId) },
        )
      }
    }
  }
}

@Composable
private fun DcProbeCard(
  probe: DcProbeResult,
  onProbeSingle: () -> Unit,
) {
  val strings = LocalTinyStrings.current
  val colors = MaterialTheme.colorScheme

  val (statusAccent, statusBg, statusText) = when (probe.status) {
    DcProbeStatus.REACHABLE -> Triple(colors.secondary, colors.secondaryContainer, strings.dcReachable)
    DcProbeStatus.FAILED -> Triple(colors.error, colors.errorContainer, strings.dcFailed)
    DcProbeStatus.PROBING -> Triple(colors.primary, colors.primaryContainer, strings.dcProbing)
    DcProbeStatus.IDLE -> Triple(colors.onSurfaceVariant, colors.surfaceContainerHigh, strings.dcIdle)
  }

  val latencyColor = when {
    probe.latencyMs == null -> colors.onSurfaceVariant
    probe.latencyMs < 180L -> colors.secondary
    probe.latencyMs < 400L -> colors.tertiary
    else -> colors.error
  }

  TechnicalCard(
    borderColor = if (probe.status == DcProbeStatus.REACHABLE) {
      colors.secondary.copy(alpha = 0.4f)
    } else {
      colors.outlineVariant
    },
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Box(
            modifier = Modifier
              .size(40.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(statusBg)
              .border(1.dp, statusAccent.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
          ) {
            LtrMonoText(
              text = "DC${probe.dcId}",
              color = statusAccent,
              fontSize = 13.sp,
              fontWeight = FontWeight.Bold,
            )
          }

          Column {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = probe.dcName,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
              )
              Box(
                modifier = Modifier
                  .size(6.dp)
                  .clip(CircleShape)
                  .background(statusAccent)
              )
              Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = statusAccent,
              )
            }
            Text(
              text = probe.region,
              style = MaterialTheme.typography.bodySmall,
              color = colors.onSurfaceVariant,
            )
          }
        }

        if (probe.status == DcProbeStatus.PROBING) {
          CircularProgressIndicator(
            modifier = Modifier.size(22.dp),
            strokeWidth = 2.dp,
            color = colors.primary,
          )
        } else if (probe.latencyMs != null) {
          Column(horizontalAlignment = Alignment.End) {
            LtrMonoText(
              text = "${probe.latencyMs} ms",
              color = latencyColor,
              fontSize = 16.sp,
              fontWeight = FontWeight.Bold,
            )
            if (probe.httpCode != null) {
              LtrMonoText(
                text = "HTTP ${probe.httpCode}",
                color = statusAccent,
                fontSize = 10.sp,
              )
            }
          }
        }
      }

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(10.dp))
          .background(colors.surfaceContainerLowest)
          .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          LtrMonoText(
            text = probe.targetHost,
            color = colors.onSurface,
            fontSize = 11.sp,
          )
          LtrMonoText(
            text = "${strings.resolvedIpLabel}: ${probe.resolvedIp}",
            color = colors.onSurfaceVariant,
            fontSize = 10.sp,
          )
          if (!probe.detail.isNullOrBlank()) {
            LtrMonoText(
              text = probe.detail,
              color = statusAccent,
              fontSize = 10.sp,
              maxLines = 2,
            )
          }
        }

        Spacer(Modifier.width(8.dp))

        OutlinedButton(
          onClick = onProbeSingle,
          enabled = probe.status != DcProbeStatus.PROBING,
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          modifier = Modifier
            .height(36.dp)
            .testTag("probe_dc_${probe.dcId}_button"),
          shape = RoundedCornerShape(8.dp),
        ) {
          Icon(
            imageVector = Icons.Default.PlayArrow,
            contentDescription = strings.dcTapToTest,
            modifier = Modifier.size(14.dp),
          )
          Spacer(Modifier.width(4.dp))
          Text(strings.dcTapToTest, style = MaterialTheme.typography.labelMedium)
        }
      }
    }
  }
}
