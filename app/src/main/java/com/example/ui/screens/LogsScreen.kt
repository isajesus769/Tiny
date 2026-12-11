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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.LogEntry
import com.example.data.LogLevel
import com.example.ui.components.TechnicalCard
import com.example.ui.i18n.LocalTinyStrings
import com.example.ui.i18n.TelemetryFormatter
import com.example.ui.theme.JetBrainsMonoFontFamily

private enum class LogFilter {
  ALL,
  WS,
  WARN,
  ERROR,
}

@Composable
fun LogsScreen(
  logs: List<LogEntry>,
  onCopyAllLogs: (String) -> Unit,
  onClearLogs: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val strings = LocalTinyStrings.current
  val colors = MaterialTheme.colorScheme

  var selectedFilter by rememberSaveable { mutableStateOf(LogFilter.ALL) }
  var autoScroll by rememberSaveable { mutableStateOf(true) }

  val filteredLogs by remember(logs, selectedFilter) {
    derivedStateOf {
      when (selectedFilter) {
        LogFilter.ALL -> logs
        LogFilter.WS -> logs.filter { it.level == LogLevel.WS }
        LogFilter.WARN -> logs.filter { it.level == LogLevel.WARN }
        LogFilter.ERROR -> logs.filter { it.level == LogLevel.ERROR }
      }
    }
  }

  val listState = rememberLazyListState()

  LaunchedEffect(filteredLogs.size, autoScroll) {
    if (autoScroll && filteredLogs.isNotEmpty()) {
      listState.animateScrollToItem(filteredLogs.lastIndex)
    }
  }

  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter,
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .widthIn(max = 860.dp)
        .padding(horizontal = 16.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      // Toolbar: Filters + Actions
      TechnicalCard {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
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
                imageVector = Icons.Default.Terminal,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = strings.logsTitle,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
              )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
              IconButton(
                onClick = { autoScroll = !autoScroll },
                modifier = Modifier.testTag("logs_autoscroll_button"),
              ) {
                Icon(
                  imageVector = if (autoScroll) Icons.Default.Pause else Icons.Default.PlayArrow,
                  contentDescription = if (autoScroll) strings.pauseScroll else strings.resumeScroll,
                  tint = if (autoScroll) colors.primary else colors.onSurfaceVariant,
                )
              }
              IconButton(
                onClick = {
                  val formatted = filteredLogs.joinToString("\n") { entry ->
                    val ts = TelemetryFormatter.formatTimestamp(entry.timestampMillis)
                    val dc = entry.dcTag?.let { " [$it]" }.orEmpty()
                    "$ts [${entry.level.name}]$dc ${entry.message}"
                  }
                  onCopyAllLogs(formatted)
                },
                enabled = filteredLogs.isNotEmpty(),
                modifier = Modifier.testTag("logs_copy_button"),
              ) {
                Icon(
                  imageVector = Icons.Default.ContentCopy,
                  contentDescription = strings.copyLogs,
                  tint = colors.onSurfaceVariant,
                )
              }
              IconButton(
                onClick = onClearLogs,
                enabled = logs.isNotEmpty(),
                modifier = Modifier.testTag("logs_clear_button"),
              ) {
                Icon(
                  imageVector = Icons.Default.DeleteSweep,
                  contentDescription = strings.clearLogs,
                  tint = colors.error,
                )
              }
            }
          }

          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            FilterChip(
              selected = selectedFilter == LogFilter.ALL,
              onClick = { selectedFilter = LogFilter.ALL },
              label = { Text("${strings.filterAll} (${logs.size})") },
              modifier = Modifier.testTag("log_filter_all"),
            )
            FilterChip(
              selected = selectedFilter == LogFilter.WS,
              onClick = { selectedFilter = LogFilter.WS },
              label = { Text(strings.filterWs) },
              modifier = Modifier.testTag("log_filter_ws"),
            )
            FilterChip(
              selected = selectedFilter == LogFilter.WARN,
              onClick = { selectedFilter = LogFilter.WARN },
              label = { Text(strings.filterWarn) },
              modifier = Modifier.testTag("log_filter_warn"),
            )
            FilterChip(
              selected = selectedFilter == LogFilter.ERROR,
              onClick = { selectedFilter = LogFilter.ERROR },
              label = { Text(strings.filterError) },
              modifier = Modifier.testTag("log_filter_error"),
            )
          }
        }
      }

      // Console Output Container (always LTR for crisp technical log alignment)
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f)
          .clip(RoundedCornerShape(16.dp))
          .background(colors.surfaceContainerLowest)
          .border(1.dp, colors.outlineVariant, RoundedCornerShape(16.dp)),
      ) {
        if (filteredLogs.isEmpty()) {
          Column(
            modifier = Modifier
              .align(Alignment.Center)
              .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              imageVector = Icons.Default.Terminal,
              contentDescription = null,
              tint = colors.onSurfaceVariant.copy(alpha = 0.5f),
              modifier = Modifier.size(44.dp),
            )
            Text(
              text = strings.logsEmptyTitle,
              style = MaterialTheme.typography.titleMedium,
              color = colors.onSurface,
            )
            Text(
              text = strings.logsEmptySubtitle,
              style = MaterialTheme.typography.bodySmall,
              color = colors.onSurfaceVariant,
            )
          }
        } else {
          CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            LazyColumn(
              state = listState,
              modifier = Modifier.fillMaxSize(),
              contentPadding = PaddingValues(12.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              items(filteredLogs, key = { it.id }) { entry ->
                LogLineRow(entry = entry)
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun LogLineRow(entry: LogEntry) {
  val colors = MaterialTheme.colorScheme
  val levelColor = when (entry.level) {
    LogLevel.WS -> colors.primary
    LogLevel.INFO -> colors.secondary
    LogLevel.WARN -> colors.tertiary
    LogLevel.ERROR -> colors.error
  }

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(8.dp))
      .background(colors.surfaceContainer.copy(alpha = 0.45f))
      .padding(horizontal = 8.dp, vertical = 6.dp),
    verticalAlignment = Alignment.Top,
  ) {
    Text(
      text = TelemetryFormatter.formatTimestamp(entry.timestampMillis),
      fontFamily = JetBrainsMonoFontFamily,
      fontSize = 10.sp,
      color = colors.onSurfaceVariant,
    )
    Spacer(Modifier.width(6.dp))
    Text(
      text = entry.level.name.padEnd(4),
      fontFamily = JetBrainsMonoFontFamily,
      fontSize = 10.sp,
      fontWeight = FontWeight.Bold,
      color = levelColor,
    )
    if (!entry.dcTag.isNullOrBlank()) {
      Spacer(Modifier.width(6.dp))
      Text(
        text = "[${entry.dcTag}]",
        fontFamily = JetBrainsMonoFontFamily,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        color = colors.primary,
      )
    }
    Spacer(Modifier.width(6.dp))
    Text(
      text = entry.message,
      fontFamily = JetBrainsMonoFontFamily,
      fontSize = 11.sp,
      lineHeight = 15.sp,
      color = colors.onSurface,
      modifier = Modifier.weight(1f),
    )
  }
}
