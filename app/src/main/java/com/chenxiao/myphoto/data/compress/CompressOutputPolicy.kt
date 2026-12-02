package com.chenxiao.myphoto.data.compress

import com.chenxiao.myphoto.data.repository.TrashRepository
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import com.chenxiao.myphoto.data.settings.CompressSaveLocation
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 压缩输出落盘策略（M6-T2，D14 / 方案书 §16.8 / UI 规格 §5）：
 * - SAVE_AS：原图不动，输出到 _compressed 后缀（原目录）或统一目录
 * - OVERWRITE：原图先移入回收站（可逆），压缩产物落到原路径
 * - ASK 不是落盘方式，只作为「是否弹窗询问」的设置策略；落到本层时兜底为 SAVE_AS（绝不静默覆盖原图）
 */
@Singleton
class CompressOutputPolicy @Inject constructor(
    private val appSettings: AppSettings,
    private val trashRepository: TrashRepository
) {

    data class Plan(
        val mode: CompressOutputMode,
        val finalPath: String,
        val tempPath: String,
        val trashOriginal: Boolean
    )

    /** 按显式 mode 生成落盘计划；requested 为空时取设置默认，ASK 一律兜底 SAVE_AS */
    suspend fun planFor(sourcePath: String, requested: CompressOutputMode? = null): Plan {
        val mode = resolveMode(requested, appSettings.compressOutputModeSync())
        val src = File(sourcePath)
        return when (mode) {
            CompressOutputMode.OVERWRITE -> Plan(
                mode = mode,
                finalPath = sourcePath,
                // 临时文件写同目录，避免覆盖原图前原图已搬走导致中间状态丢失
                tempPath = File(src.parentFile, ".${src.nameWithoutExtension}.compressing.${src.extension}").path,
                trashOriginal = true
            )
            CompressOutputMode.SAVE_AS -> {
                val target = when (appSettings.compressSaveLocationSync()) {
                    CompressSaveLocation.SUFFIX -> File(
                        src.parentFile,
                        "${src.nameWithoutExtension}_compressed.${src.extension}"
                    )
                    CompressSaveLocation.UNIFIED -> File(
                        File(src.parentFile, "MyPhotoCompressed"),
                        src.name
                    )
                }
                Plan(mode, target.path, target.path, false)
            }
            CompressOutputMode.ASK -> error("resolveMode 已把 ASK 兜底为 SAVE_AS")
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
        fun resolveMode(requested: CompressOutputMode?, configured: CompressOutputMode): CompressOutputMode {
            val chosen = requested ?: configured
            return if (chosen == CompressOutputMode.ASK) CompressOutputMode.SAVE_AS else chosen
        }
    }
}
