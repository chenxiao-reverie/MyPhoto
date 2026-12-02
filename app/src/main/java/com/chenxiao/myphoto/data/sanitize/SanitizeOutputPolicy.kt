package com.chenxiao.myphoto.data.sanitize

import com.chenxiao.myphoto.data.repository.TrashRepository
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.settings.SanitizeOutputMode
import com.chenxiao.myphoto.data.settings.SanitizeSaveLocation
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 净化输出落盘策略（方案书 v1.4 §16.8 重定义 / UI 规格 v1.5）：
 * 原 CompressOutputPolicy（M6-T2 压缩设施）随压缩功能整体移除后改名净化专用，
 * 三态语义与 ASK→SAVE_AS 兜底口径不变，M7 净化行为零回归。
 * - SAVE_AS：原图不动，输出到 _sanitized 后缀（原目录）或 MyPhotoSanitized 统一目录
 * - OVERWRITE：原图先移入回收站（可逆），净化产物落到原路径
 * - ASK 不是落盘方式，只作为「是否弹窗询问」的设置策略；落到本层时兜底为 SAVE_AS（绝不静默覆盖原图）
 *
 * 存量兼容（v1.5 用户裁决）：prefs key 沿用 compress_output_mode / compress_save_location 不变。
 */
@Singleton
class SanitizeOutputPolicy @Inject constructor(
    private val appSettings: AppSettings,
    private val trashRepository: TrashRepository
) {

    data class Plan(
        val mode: SanitizeOutputMode,
        val finalPath: String,
        val tempPath: String,
        val trashOriginal: Boolean
    )

    /** 按显式 mode 生成落盘计划；requested 为空时取设置默认，ASK 一律兜底 SAVE_AS */
    suspend fun planFor(sourcePath: String, requested: SanitizeOutputMode? = null): Plan {
        val mode = resolveMode(requested, appSettings.sanitizeOutputModeSync())
        val src = File(sourcePath)
        return when (mode) {
            SanitizeOutputMode.OVERWRITE -> Plan(
                mode = mode,
                finalPath = sourcePath,
                // 临时文件写同目录，避免覆盖原图前原图已搬走导致中间状态丢失
                tempPath = File(src.parentFile, ".${src.nameWithoutExtension}.compressing.${src.extension}").path,
                trashOriginal = true
            )
            SanitizeOutputMode.SAVE_AS -> {
                val target = when (appSettings.sanitizeSaveLocationSync()) {
                    SanitizeSaveLocation.SUFFIX -> File(
                        src.parentFile,
                        "${src.nameWithoutExtension}_sanitized.${src.extension}"
                    )
                    SanitizeSaveLocation.UNIFIED -> File(
                        File(src.parentFile, "MyPhotoSanitized"),
                        src.name
                    )
                }
                Plan(mode, target.path, target.path, false)
            }
            SanitizeOutputMode.ASK -> error("resolveMode 已把 ASK 兜底为 SAVE_AS")
        }
    }

    /**
     * 覆盖模式落盘前把原图移入回收站。传 mediaItemId（Room id），
     * 由 TrashRepository 做同卷 rename + 行标记，用户可从回收站恢复，可逆。
     */
    suspend fun prepareOverwrite(mediaItemId: Long): TrashRepository.MoveResult =
        trashRepository.moveToTrash(listOf(mediaItemId))

    companion object {
        /** 纯函数便于单测：ASK 不是落盘方式，兜底 SAVE_AS 保证不静默覆盖原图 */
        fun resolveMode(requested: SanitizeOutputMode?, configured: SanitizeOutputMode): SanitizeOutputMode {
            val chosen = requested ?: configured
            return if (chosen == SanitizeOutputMode.ASK) SanitizeOutputMode.SAVE_AS else chosen
        }
    }
}
