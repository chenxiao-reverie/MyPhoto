package com.chenxiao.myphoto.ui.template

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chenxiao.myphoto.data.db.CompressTemplate
import com.chenxiao.myphoto.data.db.PhotoFormats
import com.chenxiao.myphoto.data.db.Platforms
import com.chenxiao.myphoto.data.db.FitModes
import com.chenxiao.myphoto.data.repository.TemplateRepository
import com.chenxiao.myphoto.data.template.CompressTemplateValidation
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** P4c 压缩模板编辑器 VM（M6-T3） */
@HiltViewModel
class CompressTemplateEditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repo: TemplateRepository
) : ViewModel() {

    val templateId: Long = savedStateHandle.get<Long>(ARG_ID) ?: -1L
    val isNew get() = templateId == -1L

    private val _draft = MutableStateFlow(blank())
    val draft: StateFlow<CompressTemplate> = _draft.asStateFlow()

    private val _isBuiltin = MutableStateFlow(false)
    val isBuiltin: StateFlow<Boolean> = _isBuiltin.asStateFlow()

    private val _validation = MutableStateFlow(emptyList<String>())
    val validation: StateFlow<List<String>> = _validation.asStateFlow()

    init {
        if (!isNew) {
            viewModelScope.launch {
                repo.getCompressTemplate(templateId)?.let {
                    _draft.value = it
                    _isBuiltin.value = it.isBuiltin
                }
            }
        }
    }

    fun update(transform: (CompressTemplate) -> CompressTemplate) {
        val next = transform(_draft.value)
        _draft.value = next
        _validation.value = CompressTemplateValidation.validate(next)
    }

    suspend fun save() {
        val current = _draft.value
        if (!CompressTemplateValidation.isValid(current)) return
        if (isNew) repo.createCompressTemplate(current) else repo.updateCompressTemplate(current)
    }

    companion object {
        const val ARG_ID = "templateId"
        const val NEW_ID = -1L

        fun blank() = CompressTemplate(
            name = "", platform = Platforms.CUSTOM,
            photoFormat = PhotoFormats.JPEG, jpegQuality = 85,
            targetWidth = 1080, targetHeight = 0, fitMode = FitModes.SCALE, targetSizeKb = 0,
            videoWidth = 0, videoHeight = 0, videoBitrateMbps = 8, videoKeepAudio = true
        )
    }
}
