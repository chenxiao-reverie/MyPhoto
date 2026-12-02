package com.chenxiao.myphoto.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * MyPhoto 数据库（方案书 §15：一次建齐，避免后续迁移）。
 * schema 导出目录 app/schemas（版本演进依据）。
 *
 * v1.5（压缩功能整体移除）：version 1→2，Migration(1,2) DROP TABLE compress_templates。
 * 这是「一期无迁移原则」的既定例外——压缩模板表随功能删除，存量库必须落地销毁该表
 * （方案书 v1.4 / 任务书 v1.5 §9.3 用户裁决记录）。
 */
@Database(
    entities = [MediaItem::class, SizeTemplate::class],
    version = 2,
    exportSchema = true
)
abstract class MyPhotoDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao
    abstract fun sizeTemplateDao(): SizeTemplateDao
    abstract fun statsDao(): StatsDao

    companion object {
        const val NAME = "myphoto.db"

        /** v1→v2：压缩模板表随压缩功能整体移除（任务书 v1.5 裁决） */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS compress_templates")
            }
        }
    }
}
