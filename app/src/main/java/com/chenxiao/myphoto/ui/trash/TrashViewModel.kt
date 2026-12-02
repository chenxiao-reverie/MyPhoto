package com.chenxiao.myphoto.ui.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chenxiao.myphoto.data.db.MediaDao
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.repository.TrashRepository
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.trash.TrashRetention
import com.chenxiao.myphoto.data.trash.TrashScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * P7 回收站 ViewModel（UI 规格 §4.P7）：
 * 列表（trashedAt 倒序）+ 保留期横幅（剩余天数 / 临期计数 / 修改保留期）+ 多选 + 恢复 / 彻底删除 / 清空；
 * 结果以 Snackbar 文案反馈。二次确认弹窗的开合由 Screen 持有，ViewModel 只执行已确认的操作。
 */
@HiltViewModel
class TrashViewModel @Inject constructor(
    private val trashRepository: TrashRepository,
    private val settings: AppSettings,
    private val trashScheduler: TrashScheduler,
    private val mediaDao: MediaDao
) : ViewModel() {

    private val _selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedIds: StateFlow<Set<Long>> = _selectedIds.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val items: StateFlow<List<MediaItem>> = trashRepository.observeTrashed()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 保留期天数（null = 永久），M4-T2 */
    val retentionDays: StateFlow<Int?> = settings.retentionDays
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings.DEFAULT_DAYS)

    /** 临期（剩余 ≤3 天）文件数，驱动横幅 dangerWeak 变体 */
    val expiringSoon: StateFlow<Int> = combine(items, retentionDays) { list, days ->
        if (days == null) 0
        else {
            val now = System.currentTimeMillis()
            list.count { TrashRetention.remainingDays(it, days, now) in 1..TrashRetention.WARN_DAYS }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** 长按 / 多选态点行：切换勾选 */
    fun toggleSelection(id: Long) {
        _selectedIds.value = _selectedIds.value.let { if (id in it) it - id else it + id }
    }

    fun selectAll(ids: List<Long>) {
        _selectedIds.value = _selectedIds.value + ids
    }

    fun clearSelection() {
        _selectedIds.value = emptySet()
    }

    /** 修改保留期（P7 横幅「修改」→ 单选对话框）；改后立即触发一次保留期检查 */
    fun setRetentionDays(days: Int?) {
        viewModelScope.launch {
            settings.setRetentionDays(days)
            trashScheduler.checkNow()
        }
    }

    /** 通知权限是否已请求过（只弹一次系统弹窗） */
    fun notificationPromptShown(): Boolean = settings.notificationPromptShown()

    fun markNotificationPromptShown() = settings.markNotificationPromptShown()

    /** 即时恢复（无二次确认）。Snackbar：单选「已恢复到原位置」，多选「已恢复 N 项到原位置」 */
    fun restore(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val result = trashRepository.restore(ids.toList())
            _selectedIds.value = emptySet()
            _messages.tryEmit(
                when {
                    result.failed > 0 ->
                        "无法恢复：${result.error ?: "未知原因"}（${result.failed} 项失败）"
                    result.done == 1 -> "已恢复到原位置"
                    else -> "已恢复 ${result.done} 项到原位置"
                }
            )
        }
    }

    /** 彻底删除（调用前 Screen 已二次确认） */
    fun deleteForever(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val result = trashRepository.deleteForever(ids.toList())
            _selectedIds.value = _selectedIds.value - ids
            _messages.tryEmit(
                when {
                    result.failed > 0 ->
                        "无法彻底删除：${result.error ?: "未知原因"}（${result.failed} 项失败）"
                    else -> "已彻底删除 ${result.done} 项"
                }
            )
        }
    }

    /** 彻底清空（调用前 Screen 已二次确认） */
    fun emptyTrash() {
        viewModelScope.launch {
            val result = trashRepository.emptyTrash()
            _selectedIds.value = emptySet()
            _messages.tryEmit(
                when {
                    result.failed > 0 ->
                        "无法清空：${result.error ?: "未知原因"}（${result.failed} 项失败）"
                    else -> "回收站已清空（${result.done} 项）"
                }
            )
        }
    }

    /**
     * 调试（仅 debug 包溢出菜单可见）：把最早移入的一项「移入时间」回拨 N 天，
     * 用于真机观察「临期提醒」与「到期删除」而无需等待真实保留期；回拨后立即触发一次检查。
     */
    fun backdateOldestBy(days: Int) {
        viewModelScope.launch {
            val oldest = items.value.minByOrNull { it.trashedAt ?: Long.MAX_VALUE } ?: return@launch
            val shifted = (oldest.trashedAt ?: System.currentTimeMillis()) - days * TrashRetention.DAY_MS
            mediaDao.updateAll(listOf(oldest.copy(trashedAt = shifted)))
            trashScheduler.checkNow()
            _messages.tryEmit("调试：最早一项移入时间已回拨 $days 天")
        }
    }
}
