package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ProxyStatus
import com.example.data.SpeedSample
import com.example.ui.i18n.LocalTinyStrings
import com.example.ui.i18n.TelemetryFormatter
import com.example.ui.theme.JetBrainsMonoFontFamily

/**
 * Renders technical monospace strings (IPs, ports, latencies, speeds) strictly
 * left-to-right so numeric tokens never scramble inside Persian RTL layouts.
 */
@Composable
fun LtrMonoText(
  text: String,
  modifier: Modifier = Modifier,
  color: Color = MaterialTheme.colorScheme.onSurface,
  fontSize: TextUnit = 13.sp,
  fontWeight: FontWeight = FontWeight.Medium,
  maxLines: Int = 1,
) {
  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Text(
      text = text,
      modifier = modifier,
      color = color,
      fontFamily = JetBrainsMonoFontFamily,
      fontSize = fontSize,
      fontWeight = fontWeight,
      maxLines = maxLines,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
fun StatusBeaconBadge(
  status: ProxyStatus,
  modifier: Modifier = Modifier,
) {
  val strings = LocalTinyStrings.current
  val colors = MaterialTheme.colorScheme

  val (accent, container, label) = when (status) {
    ProxyStatus.RUNNING -> Triple(colors.secondary, colors.secondaryContainer, strings.statusOnline)
    ProxyStatus.STARTING -> Triple(colors.primary, colors.primaryContainer, strings.statusStarting)
    ProxyStatus.ERROR -> Triple(colors.error, colors.errorContainer, strings.statusError)
    ProxyStatus.STOPPED -> Triple(colors.onSurfaceVariant, colors.surfaceContainerHigh, strings.statusOffline)
  }

  val pulse = rememberInfiniteTransition(label = "status_pulse")
  val pulseAlpha by pulse.animateFloat(
    initialValue = 1f,
    targetValue = 0.25f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "pulse_alpha",
  )

  Row(
    modifier = modifier
      .clip(RoundedCornerShape(50))
      .background(container)
      .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(50))
      .padding(horizontal = 12.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Box(
      modifier = Modifier
        .size(8.dp)
        .clip(CircleShape)
        .background(
          if (status == ProxyStatus.RUNNING || status == ProxyStatus.STARTING) {
            accent.copy(alpha = pulseAlpha)
          } else {
            accent
          }
        )
    )
    Text(
      text = label,
      style = MaterialTheme.typography.labelLarge,
      color = accent,
    )
  }
}

@Composable
fun TechnicalCard(
  modifier: Modifier = Modifier,
  containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
  borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
  content: @Composable () -> Unit,
) {
  Surface(
    modifier = modifier,
    shape = MaterialTheme.shapes.large,
    color = containerColor,
    border = BorderStroke(1.dp, borderColor),
    content = content,
  )
}

@Composable
fun TelemetryMetricTile(
  icon: ImageVector,
  label: String,
  value: String,
  accentColor: Color,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
) {
  TechnicalCard(modifier = modifier) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = icon,
          contentDescription = label,
          tint = accentColor,
          modifier = Modifier.size(16.dp),
        )
        Text(
          text = label,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      LtrMonoText(
        text = value,
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
      )
      if (!subtitle.isNullOrBlank()) {
        LtrMonoText(
          text = subtitle,
          color = accentColor,
          fontSize = 11.sp,
          fontWeight = FontWeight.Medium,
        )
      }
    }
  }
}

@Composable
fun ThroughputSparklineCard(
  samples: List<SpeedSample>,
  currentDownBps: Long,
  currentUpBps: Long,
  isRunning: Boolean,
  modifier: Modifier = Modifier,
) {
  val strings = LocalTinyStrings.current
  val colors = MaterialTheme.colorScheme
  val rxColor = colors.secondary
  val txColor = colors.primary
  val gridColor = colors.outlineVariant.copy(alpha = 0.6f)

  val peakBps = samples.maxOfOrNull { maxOf(it.downBps, it.upBps) }?.coerceAtLeast(16 * 1024L)
    ?: (64 * 1024L)

  TechnicalCard(modifier = modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = strings.liveThroughputTitle,
          style = MaterialTheme.typography.titleMedium,
          color = colors.onSurface,
        )
        LtrMonoText(
          text = "MAX ${TelemetryFormatter.formatSpeed(peakBps)}",
          color = colors.onSurfaceVariant,
          fontSize = 11.sp,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        SpeedLegendChip(
          dotColor = rxColor,
          label = strings.downloadSpeed,
          speedText = TelemetryFormatter.formatSpeed(currentDownBps),
          modifier = Modifier.weight(1f),
        )
        SpeedLegendChip(
          dotColor = txColor,
          label = strings.uploadSpeed,
          speedText = TelemetryFormatter.formatSpeed(currentUpBps),
          modifier = Modifier.weight(1f),
        )
      }

      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(132.dp)
          .clip(RoundedCornerShape(12.dp))
          .background(colors.surfaceContainerLowest)
          .border(1.dp, colors.outlineVariant.copy(alpha = 0.55f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
      ) {
        Canvas(
          modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = 10.dp)
        ) {
          val w = size.width
          val h = size.height
          if (w <= 0f || h <= 0f) return@Canvas

          // Horizontal NOC reference gridlines
          val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
          for (i in 1..3) {
            val y = h * (i / 4f)
            drawLine(
              color = gridColor,
              start = Offset(0f, y),
              end = Offset(w, y),
              strokeWidth = 1f,
              pathEffect = dashEffect,
            )
          }

          if (samples.size < 2) return@Canvas

          val stepX = w / (samples.size - 1).coerceAtLeast(1)

          fun drawSeries(values: List<Long>, strokeColor: Color) {
            val linePath = Path()
            val fillPath = Path()

            values.forEachIndexed { idx, bps ->
              val x = idx * stepX
              val ratio = (bps.toFloat() / peakBps.toFloat()).coerceIn(0f, 1f)
              val y = h - (ratio * (h - 6f)) - 3f

              if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
              } else {
                val prevX = (idx - 1) * stepX
                val prevRatio = (values[idx - 1].toFloat() / peakBps.toFloat()).coerceIn(0f, 1f)
                val prevY = h - (prevRatio * (h - 6f)) - 3f
                val midX = (prevX + x) / 2f
                linePath.cubicTo(midX, prevY, midX, y, x, y)
                fillPath.cubicTo(midX, prevY, midX, y, x, y)
              }
            }

            fillPath.lineTo(w, h)
            fillPath.close()

            drawPath(
              path = fillPath,
              brush = Brush.verticalGradient(
                colors = listOf(strokeColor.copy(alpha = 0.28f), Color.Transparent),
                startY = 0f,
                endY = h,
              ),
            )

            drawPath(
              path = linePath,
              color = strokeColor,
              style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
          }

          drawSeries(samples.map { it.downBps }, rxColor)
          drawSeries(samples.map { it.upBps }, txColor)
        }

        if (!isRunning && samples.all { it.downBps == 0L && it.upBps == 0L }) {
          Text(
            text = strings.chartIdleHint,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun SpeedLegendChip(
  dotColor: Color,
  label: String,
  speedText: String,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier
      .clip(RoundedCornerShape(10.dp))
      .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f))
      .padding(horizontal = 10.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(
        modifier = Modifier
          .size(8.dp)
          .clip(CircleShape)
          .background(dotColor)
      )
      Spacer(Modifier.width(6.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    LtrMonoText(
      text = speedText,
      color = MaterialTheme.colorScheme.onSurface,
      fontSize = 12.sp,
      fontWeight = FontWeight.SemiBold,
    )
  }
}
