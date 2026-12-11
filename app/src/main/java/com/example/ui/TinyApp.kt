package com.example.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.NetworkPing
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppLanguage
import com.example.data.ProxyStatus
import com.example.ui.components.LtrMonoText
import com.example.ui.i18n.LocalTinyStrings
import com.example.ui.screens.ConfigScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DcDiagnosticsScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.theme.TinyTheme
import kotlinx.coroutines.launch

private enum class TinyTab(
  val tag: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
) {
  DASHBOARD("nav_dashboard", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
  DCS("nav_dcs", Icons.Filled.NetworkPing, Icons.Outlined.NetworkPing),
  LOGS("nav_logs", Icons.Filled.Terminal, Icons.Outlined.Terminal),
  CONFIG("nav_config", Icons.Filled.Settings, Icons.Outlined.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TinyApp(
  viewModel: TinyViewModel,
) {
  val config by viewModel.config.collectAsStateWithLifecycle()
  val runtime by viewModel.runtime.collectAsStateWithLifecycle()
  val logs by viewModel.logs.collectAsStateWithLifecycle()
  val dcProbes by viewModel.dcProbes.collectAsStateWithLifecycle()
  val diagnosis by viewModel.diagnosis.collectAsStateWithLifecycle()
  val isProbingAll by viewModel.isProbingAll.collectAsStateWithLifecycle()
  val needsRestart by viewModel.needsRestart.collectAsStateWithLifecycle()

  TinyTheme(
    darkTheme = config.darkTheme,
    language = config.language,
  ) {
    val strings = LocalTinyStrings.current
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    var currentTab by rememberSaveable { mutableStateOf(TinyTab.DASHBOARD) }

    BackHandler(enabled = currentTab != TinyTab.DASHBOARD) {
      currentTab = TinyTab.DASHBOARD
    }

    fun showMessage(msg: String) {
      coroutineScope.launch {
        snackbarHostState.currentSnackbarData?.dismiss()
        snackbarHostState.showSnackbar(msg)
      }
    }

    fun copyToClipboard(label: String, text: String, toast: String) {
      val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
      cm.setPrimaryClip(ClipData.newPlainText(label, text))
      showMessage(toast)
    }

    fun openTelegramDeepLink(uriString: String) {
      val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      runCatching {
        context.startActivity(intent)
      }.onFailure {
        copyToClipboard("Tiny Proxy", uriString, strings.telegramNotFoundFallback)
      }
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
      contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
      if (!granted) {
        showMessage(strings.notificationPermDenied)
      }
      viewModel.startProxy()
    }

    fun startProxyWithPermissionCheck() {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val granted = ContextCompat.checkSelfPermission(
          context,
          Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
          notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
          return
        }
      }
      viewModel.startProxy()
    }

    fun tabLabel(tab: TinyTab): String = when (tab) {
      TinyTab.DASHBOARD -> strings.navDashboard
      TinyTab.DCS -> strings.navDcs
      TinyTab.LOGS -> strings.navLogs
      TinyTab.CONFIG -> strings.navConfig
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
      val useNavRail = maxWidth >= 600.dp

      Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = colors.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
          TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
              containerColor = colors.surfaceContainerLow,
              titleContentColor = colors.onSurface,
            ),
            title = {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Box(
                  modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                      when (runtime.status) {
                        ProxyStatus.RUNNING -> colors.secondary
                        ProxyStatus.STARTING -> colors.primary
                        ProxyStatus.ERROR -> colors.error
                        ProxyStatus.STOPPED -> colors.onSurfaceVariant.copy(alpha = 0.45f)
                      }
                    )
                )
                Column {
                  Text(
                    text = strings.appName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                  )
                  Text(
                    text = strings.appSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                  )
                }
              }
            },
            actions = {
              Surface(
                onClick = { viewModel.toggleLanguage() },
                shape = RoundedCornerShape(10.dp),
                color = colors.surfaceContainerHigh,
                modifier = Modifier
                  .padding(horizontal = 12.dp)
                  .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp))
                  .testTag("topbar_language_toggle"),
              ) {
                Box(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                  contentAlignment = Alignment.Center,
                ) {
                  LtrMonoText(
                    text = if (config.language == AppLanguage.FA) "EN" else "FA",
                    color = colors.primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                  )
                }
              }
            },
          )
        },
        bottomBar = {
          if (!useNavRail) {
            NavigationBar(
              containerColor = colors.surfaceContainerLow,
              tonalElevation = 0.dp,
            ) {
              TinyTab.entries.forEach { tab ->
                val selected = currentTab == tab
                NavigationBarItem(
                  selected = selected,
                  onClick = { currentTab = tab },
                  icon = {
                    Icon(
                      imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                      contentDescription = tabLabel(tab),
                    )
                  },
                  label = { Text(tabLabel(tab)) },
                  modifier = Modifier.testTag(tab.tag),
                )
              }
            }
          }
        },
      ) { innerPadding ->
        Row(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        ) {
          if (useNavRail) {
            NavigationRail(
              containerColor = colors.surfaceContainerLow,
              modifier = Modifier.fillMaxHeight(),
            ) {
              Spacer(Modifier.size(12.dp))
              TinyTab.entries.forEach { tab ->
                val selected = currentTab == tab
                NavigationRailItem(
                  selected = selected,
                  onClick = { currentTab = tab },
                  icon = {
                    Icon(
                      imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                      contentDescription = tabLabel(tab),
                    )
                  },
                  label = { Text(tabLabel(tab)) },
                  modifier = Modifier.testTag(tab.tag),
                )
              }
            }
          }

          Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
            when (currentTab) {
              TinyTab.DASHBOARD -> DashboardScreen(
                config = config,
                runtime = runtime,
                needsRestart = needsRestart,
                onStartClick = { startProxyWithPermissionCheck() },
                onStopClick = { viewModel.stopProxy() },
                onRestartClick = { viewModel.restartProxy() },
                onOpenTelegramLink = { uri -> openTelegramDeepLink(uri) },
                onCopyLink = { uri -> copyToClipboard("Tiny Proxy Link", uri, strings.copiedToClipboard) },
              )
              TinyTab.DCS -> DcDiagnosticsScreen(
                probes = dcProbes,
                diagnosis = diagnosis,
                isProbingAll = isProbingAll,
                onProbeAll = { viewModel.probeAllDcs() },
                onProbeSingle = { dcId -> viewModel.probeSingleDc(dcId) },
                onEnableDirectBypass = { viewModel.enableDirectBypassAndReprobe() },
                onOpenWorkerConfig = { currentTab = TinyTab.CONFIG },
              )
              TinyTab.LOGS -> LogsScreen(
                logs = logs,
                onCopyAllLogs = { content ->
                  copyToClipboard("Tiny Proxy Logs", content, strings.logsCopied)
                },
                onClearLogs = { viewModel.clearLogs() },
              )
              TinyTab.CONFIG -> ConfigScreen(
                config = config,
                onSaveConfig = { updated -> viewModel.saveConfig(updated) },
                onRegenerateSecret = { viewModel.regenerateSecret() },
                onResetDcDefaults = { viewModel.resetDcDefaults() },
                onLanguageChange = { lang -> viewModel.setLanguage(lang) },
                onDarkThemeChange = { dark -> viewModel.setDarkTheme(dark) },
                onCopyWorkerScript = { script ->
                  copyToClipboard("Tiny worker.js", script, strings.workerScriptCopied)
                },
                onShowMessage = { msg -> showMessage(msg) },
              )
            }
          }
        }
      }
    }
  }
}
