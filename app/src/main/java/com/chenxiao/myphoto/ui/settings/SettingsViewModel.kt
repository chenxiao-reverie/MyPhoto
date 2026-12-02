package com.chenxiao.myphoto.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.settings.SanitizeOutputMode
import com.chenxiao.myphoto.data.settings.SanitizeSaveLocation
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** P8 设置页 VM（M6-T2：净化输出方式 / 另存位置；完整 P8 归 M8-T2。v1.5：三态策略服务净化） */
@HiltViewModel
class SettingsViewModel @Inject constructor(private val appSettings: AppSettings) : ViewModel() {

    val outputMode: StateFlow<SanitizeOutputMode> = appSettings.sanitizeOutputMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SanitizeOutputMode.ASK)

    val saveLocation: StateFlow<SanitizeSaveLocation> = appSettings.sanitizeSaveLocation
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SanitizeSaveLocation.SUFFIX)

    val retentionDays: StateFlow<Int?> = appSettings.retentionDays
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings.DEFAULT_DAYS)

    fun setOutputMode(mode: SanitizeOutputMode) = viewModelScope.launch { appSettings.setSanitizeOutputMode(mode) }
    fun setSaveLocation(loc: SanitizeSaveLocation) = viewModelScope.launch { appSettings.setSanitizeSaveLocation(loc) }
    fun setRetentionDays(days: Int?) = viewModelScope.launch { appSettings.setRetentionDays(days) }
}
