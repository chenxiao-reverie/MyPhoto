package com.chenxiao.myphoto.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * SizeTemplateDao（方案书 §13）。列表顺序 = sortIndex（D19：拖拽排序回写）。
 */
@Dao
interface SizeTemplateDao {

    @Query("SELECT * FROM size_templates ORDER BY sortIndex ASC, id ASC")
    fun observeAll(): Flow<List<SizeTemplate>>

    @Query("SELECT * FROM size_templates ORDER BY sortIndex ASC, id ASC")
    suspend fun getAll(): List<SizeTemplate>

    @Query("SELECT * FROM size_templates WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SizeTemplate?

    @Query("SELECT * FROM size_templates WHERE pinned = 1 ORDER BY sortIndex ASC, id ASC")
    fun observePinned(): Flow<List<SizeTemplate>>

    @Query("SELECT COALESCE(MAX(sortIndex), 0) FROM size_templates")
    suspend fun maxSortIndex(): Int

    @Insert
    suspend fun insert(template: SizeTemplate): Long

    @Insert
    suspend fun insertAll(templates: List<SizeTemplate>)

    @Update
    suspend fun update(template: SizeTemplate)

    @Update
    suspend fun updateAll(templates: List<SizeTemplate>)

    @Delete
    suspend fun delete(template: SizeTemplate)

    @Query("DELETE FROM size_templates WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM size_templates")
    suspend fun count(): Int
}
