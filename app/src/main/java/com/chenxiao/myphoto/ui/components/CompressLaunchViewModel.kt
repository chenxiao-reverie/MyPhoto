package com.chenxiao.myphoto.ui.components

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chenxiao.myphoto.data.db.CompressTemplate
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.tasks.CompressTaskStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 压缩启动器的共享 VM（P1/P3 共用）：模板列表 / 设置 / 任务队列 */
@HiltViewModel
class CompressLaunchViewModel @Inject constructor(
    val settings: AppSettings,
    val store: CompressTaskStore,
    templateRepository: com.chenxiao.myphoto.data.repository.TemplateRepository
) : ViewModel() {

    val templates: StateFlow<List<CompressTemplate>> = templateRepository.observeCompressTemplates()
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())

    fun rememberMode(mode: com.chenxiao.myphoto.data.settings.CompressOutputMode) {
        viewModelScope.launch { settings.setCompressOutputMode(mode) }
    }
}
