package com.chenxiao.myphoto.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chenxiao.myphoto.data.repository.StatsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** P6 统计中心 VM：聚合快照由 Room Flow 驱动，扫描/回收站写入后自动刷新。 */
@HiltViewModel
class StatsViewModel @Inject constructor(statsRepository: StatsRepository) : ViewModel() {
    val snapshot: StateFlow<StatsRepository.Snapshot> = statsRepository.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsRepository.Snapshot())
}
