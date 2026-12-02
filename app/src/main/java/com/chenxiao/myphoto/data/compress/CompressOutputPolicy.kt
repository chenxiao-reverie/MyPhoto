package com.chenxiao.myphoto.data.compress

import com.chenxiao.myphoto.data.repository.TrashRepository
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import com.chenxiao.myphoto.data.settings.CompressSaveLocation
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 压缩输出三态落盘策略（M6-T2，D14 / 方案书 §16.8）：
 * - SAVE_AS：原图不动，输出到 _compressed 后缀（原目录）或统一目录
 * - OVERWRITE：原图先移入回收站（可逆），压缩产物落到原路径
 * - ASK：由 UI 每次询问后显式传入 mode，不应到达本策略的 ASK 分支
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

    /** 按显式 mode 生成落盘计划；ASK 时回退到设置里的默认值 */
    suspend fun planFor(sourcePath: String, requested: CompressOutputMode? = null): Plan {
        val configured = appSettings.compressOutputModeSync()
        val mode = when (val chosen = requested ?: configured) {
            CompressOutputMode.ASK -> if (configured == CompressOutputMode.ASK) {
                CompressOutputMode.SAVE_AS // ASK 必须由 UI 询问后显式传入；兜底不覆盖原图
            } else configured
            else -> chosen
        }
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
            CompressOutputMode.ASK -> error("unreachable")
        }
    }

    /**
     * 覆盖模式落盘前把原图移入回收站。传 mediaItemId（Room id），
     * 由 TrashRepository 做同卷 rename + 行标记，用户可从回收站恢复，可逆。
     */
    suspend fun prepareOverwrite(mediaItemId: Long): TrashRepository.MoveResult =
        trashRepository.moveToTrash(listOf(mediaItemId))
}
