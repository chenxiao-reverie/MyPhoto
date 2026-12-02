package com.chenxiao.myphoto.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * MyPhoto 数据库（方案书 §15：一次建齐，避免后续迁移）。
 * schema 导出目录 app/schemas（版本演进依据）。
 */
@Database(
    entities = [MediaItem::class, SizeTemplate::class, CompressTemplate::class],
    version = 1,
    exportSchema = true
)
abstract class MyPhotoDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao
    abstract fun sizeTemplateDao(): SizeTemplateDao
    abstract fun compressTemplateDao(): CompressTemplateDao
    abstract fun statsDao(): StatsDao

    companion object {
        const val NAME = "myphoto.db"
    }
}
