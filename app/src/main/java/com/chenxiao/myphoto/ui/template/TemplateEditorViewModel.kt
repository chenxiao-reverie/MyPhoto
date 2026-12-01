package com.chenxiao.myphoto.ui.template

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chenxiao.myphoto.data.repository.TemplateRepository
import com.chenxiao.myphoto.data.template.RuleDraft
import com.chenxiao.myphoto.data.template.TemplateDraft
import com.chenxiao.myphoto.data.template.TemplateDraftCodec
import com.chenxiao.myphoto.data.template.TemplateValidation
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * P4b 规则编辑器 VM（M2-T2，UI 规格 §4.P4b）：
 * 草稿 = 名称 + 置顶 + 规则行；校验行内红字不弹窗；保存按类别展开为 SizeRule 落库。
 */
@HiltViewModel
class TemplateEditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repo: TemplateRepository
) : ViewModel() {

    companion object {
        const val ARG_TEMPLATE_ID = "templateId"
        const val NEW_TEMPLATE_ID = -1L
    }

    /** null = 新建 */
    val templateId: Long? = savedStateHandle.get<Long>(ARG_TEMPLATE_ID)?.takeIf { it >= 0 }
    val isNew: Boolean get() = templateId == null

    private val _isBuiltin = MutableStateFlow(false)
    val isBuiltin: StateFlow<Boolean> = _isBuiltin.asStateFlow()

    private val _draft = MutableStateFlow(TemplateDraft())
    val draft: StateFlow<TemplateDraft> = _draft.asStateFlow()

    val validation: StateFlow<TemplateValidation> = _draft
        .map { TemplateDraftCodec.validate(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TemplateValidation())

    private var saving = false

    init {
        templateId?.let { id ->
            viewModelScope.launch {
                repo.getSizeTemplate(id)?.let { t ->
                    _isBuiltin.value = t.isBuiltin
                    _draft.value = TemplateDraftCodec.fromTemplate(t)
                }
            }
        }
    }

    fun setName(name: String) = _draft.update { it.copy(name = name.take(30)) }

    fun setPinned(pinned: Boolean) = _draft.update { it.copy(pinned = pinned) }

    fun updateRule(index: Int, rule: RuleDraft) = _draft.update { d ->
        if (index !in d.rules.indices) d else d.copy(rules = d.rules.toMutableList().also { it[index] = rule })
    }

    fun addRule() = _draft.update { it.copy(rules = it.rules + RuleDraft()) }

    fun removeRule(index: Int) = _draft.update { d ->
        if (d.rules.size <= 1 || index !in d.rules.indices) d
        else d.copy(rules = d.rules.filterIndexed { i, _ -> i != index })
    }

    /** 保存（校验通过才可点）：新建追加末位；编辑保留 isBuiltin/sortIndex */
    fun save(onDone: () -> Unit) {
        if (!validation.value.isValid || saving) return
        saving = true
        val d = _draft.value
        val rules = TemplateDraftCodec.toRules(d)
        viewModelScope.launch {
            try {
                val id = templateId
                if (id == null) repo.createSizeTemplate(d.name, rules, d.pinned)
                else repo.updateSizeRules(id, d.name, rules, d.pinned)
                onDone()
            } finally {
                saving = false
            }
        }
    }
}
