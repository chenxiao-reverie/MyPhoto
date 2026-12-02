package com.chenxiao.myphoto.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import com.chenxiao.myphoto.data.settings.CompressSaveLocation
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** P8 设置页 VM（M6-T2：压缩输出方式 / 另存位置；完整 P8 归 M8-T2） */
@HiltViewModel
class SettingsViewModel @Inject constructor(private val appSettings: AppSettings) : ViewModel() {

    val outputMode: StateFlow<CompressOutputMode> = appSettings.compressOutputMode
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), CompressOutputMode.ASK)

    val saveLocation: StateFlow<CompressSaveLocation> = appSettings.compressSaveLocation
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), CompressSaveLocation.SUFFIX)

    val retentionDays: StateFlow<Int?> = appSettings.retentionDays
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), AppSettings.DEFAULT_DAYS)

    fun setOutputMode(mode: CompressOutputMode) = viewModelScope.launch { appSettings.setCompressOutputMode(mode) }
    fun setSaveLocation(loc: CompressSaveLocation) = viewModelScope.launch { appSettings.setCompressSaveLocation(loc) }
    fun setRetentionDays(days: Int?) = viewModelScope.launch { appSettings.setRetentionDays(days) }
}
