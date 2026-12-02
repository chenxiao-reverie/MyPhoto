package com.chenxiao.myphoto.data.di

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.chenxiao.myphoto.data.db.SeedData

/**
 * Room onCreate 注入内置 seed（生产与单测共用同一逻辑，保证验证的就是线上行为）。
 */
object SeedCallback : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        SeedData.sizeTemplates.forEach { t ->
            db.execSQL(
                "INSERT INTO size_templates (name, rulesJson, isBuiltin, pinned, sortIndex) " +
                    "VALUES ('${t.name.replace("'", "''")}', " +
                    "'${t.rulesJson.replace("'", "''")}', " +
                    "${if (t.isBuiltin) 1 else 0}, ${if (t.pinned) 1 else 0}, ${t.sortIndex})"
            )
        }
    }
}
