package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.DcDiagnosticsEngine
import com.example.core.ProxyRuntimeRegistry
import com.example.data.AppLanguage
import com.example.data.DcProbeResult
import com.example.data.DcProbeStatus
import com.example.data.LogEntry
import com.example.data.NetworkBlockDiagnosis
import com.example.data.ProxyConfig
import com.example.data.ProxyRuntimeState
import com.example.data.ProxyStatus
import com.example.data.SettingsRepository
import com.example.service.ProxyServiceController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class TinyViewModel(application: Application) : AndroidViewModel(application) {

  private val repository = SettingsRepository(application.applicationContext)

  val config: StateFlow<ProxyConfig> = repository.configFlow.stateIn(
    scope = viewModelScope,
    started = SharingStarted.Eagerly,
    initialValue = ProxyConfig(),
  )

  val runtime: StateFlow<ProxyRuntimeState> = ProxyRuntimeRegistry.state

  val logs: StateFlow<List<LogEntry>> = ProxyRuntimeRegistry.logs

  private val _dcProbes = MutableStateFlow(
    DcDiagnosticsEngine.initialResults(ProxyConfig(), AppLanguage.FA)
  )
  val dcProbes: StateFlow<List<DcProbeResult>> = _dcProbes.asStateFlow()

  private val _diagnosis = MutableStateFlow(NetworkBlockDiagnosis.NONE)
  val diagnosis: StateFlow<NetworkBlockDiagnosis> = _diagnosis.asStateFlow()

  private val _isProbingAll = MutableStateFlow(false)
  val isProbingAll: StateFlow<Boolean> = _isProbingAll.asStateFlow()

  private val _needsRestart = MutableStateFlow(false)
  val needsRestart: StateFlow<Boolean> = _needsRestart.asStateFlow()

  init {
    viewModelScope.launch {
      repository.ensureSecretInitialized()
    }
    viewModelScope.launch {
      config.collect { latestConfig ->
        _dcProbes.update { current ->
          val refreshed = DcDiagnosticsEngine.initialResults(latestConfig, latestConfig.language)
          refreshed.map { fresh ->
            val old = current.firstOrNull { it.dcId == fresh.dcId }
            if (old != null && old.status != DcProbeStatus.IDLE && old.targetHost == fresh.targetHost) {
              old.copy(region = fresh.region)
            } else {
              fresh
            }
          }
        }
      }
    }
  }

  fun startProxy() {
    _needsRestart.value = false
    ProxyServiceController.start(getApplication())
  }

  fun stopProxy() {
    _needsRestart.value = false
    ProxyServiceController.stop(getApplication())
  }

  fun restartProxy() {
    _needsRestart.value = false
    ProxyServiceController.restart(getApplication())
  }

  fun toggleLanguage() {
    val next = if (config.value.language == AppLanguage.FA) AppLanguage.EN else AppLanguage.FA
    setLanguage(next)
  }

  fun setLanguage(language: AppLanguage) {
    viewModelScope.launch {
      repository.setLanguage(language)
    }
  }

  fun setDarkTheme(dark: Boolean) {
    viewModelScope.launch {
      repository.setDarkTheme(dark)
    }
  }

  fun saveConfig(updated: ProxyConfig) {
    viewModelScope.launch {
      val wasRunning = runtime.value.status == ProxyStatus.RUNNING
      repository.saveConfig(updated)
      _diagnosis.value = NetworkBlockDiagnosis.NONE
      if (wasRunning) {
        _needsRestart.value = true
      }
    }
  }

  fun enableDirectBypassAndReprobe() {
    viewModelScope.launch {
      val current = config.value
      val boosted = current.copy(
        enableDoh = true,
        enableTlsFragment = true,
        tlsFragmentSize = 20,
        enablePlainWs80Fallback = true,
      )
      repository.saveConfig(boosted)
      if (runtime.value.status == ProxyStatus.RUNNING) {
        ProxyServiceController.restart(getApplication())
      }
      probeAllDcs(overrideConfig = boosted)
    }
  }

  fun regenerateSecret() {
    viewModelScope.launch {
      val wasRunning = runtime.value.status == ProxyStatus.RUNNING
      repository.regenerateSecret()
      if (wasRunning) {
        _needsRestart.value = true
      }
    }
  }

  fun resetDcDefaults() {
    viewModelScope.launch {
      val wasRunning = runtime.value.status == ProxyStatus.RUNNING
      repository.resetDcOverridesToDefaults()
      if (wasRunning) {
        _needsRestart.value = true
      }
    }
  }

  fun probeAllDcs(overrideConfig: ProxyConfig? = null) {
    if (_isProbingAll.value) return
    val currentConfig = overrideConfig ?: config.value
    _isProbingAll.value = true
    _diagnosis.value = NetworkBlockDiagnosis.NONE

    _dcProbes.value = DcDiagnosticsEngine.initialResults(currentConfig, currentConfig.language).map {
      it.copy(status = DcProbeStatus.PROBING, latencyMs = null, httpCode = null, detail = null)
    }

    viewModelScope.launch {
      try {
        val (_, diag) = DcDiagnosticsEngine.probeAllDcs(
          config = currentConfig,
          language = currentConfig.language,
          onResultUpdated = { result ->
            _dcProbes.update { list ->
              list.map { if (it.dcId == result.dcId) result else it }
            }
          },
        )
        _diagnosis.value = diag
      } finally {
        _isProbingAll.value = false
      }
    }
  }

  fun probeSingleDc(dcId: Int) {
    val currentConfig = config.value
    _dcProbes.update { list ->
      list.map {
        if (it.dcId == dcId) {
          it.copy(status = DcProbeStatus.PROBING, latencyMs = null, httpCode = null, detail = null)
        } else {
          it
        }
      }
    }

    viewModelScope.launch {
      val result = DcDiagnosticsEngine.probeSingleDc(dcId, currentConfig, currentConfig.language)
      _dcProbes.update { list ->
        list.map { if (it.dcId == dcId) result else it }
      }
      if (result.status == DcProbeStatus.REACHABLE) {
        _diagnosis.value = NetworkBlockDiagnosis.NONE
      }
    }
  }

  fun clearLogs() {
    ProxyRuntimeRegistry.clearLogs()
  }
}
