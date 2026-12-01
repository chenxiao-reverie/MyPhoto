package com.chenxiao.myphoto

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chenxiao.myphoto.data.repository.MediaRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Activity 级全局状态（底栏回收站小圆点等跨 Tab 数据）。
 */
@HiltViewModel
class AppViewModel @Inject constructor(
    mediaRepository: MediaRepository
) : ViewModel() {
    val trashCount = mediaRepository.observeTrashCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
}
