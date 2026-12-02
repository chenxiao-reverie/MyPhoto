package com.chenxiao.myphoto.data.filter

import kotlinx.serialization.Serializable

/**
 * 机型下钻的单位：cameraMake + cameraModel 联合键。
 * 空串代表 EXIF 未写机型（统计里显示「未知机型」）；落 SQL 时与 COALESCE(cameraMake,'') 对齐。
 */
@Serializable
data class CameraRef(val make: String = "", val model: String = "") {
    val isUnknown get() = make.isEmpty() && model.isEmpty()
}
