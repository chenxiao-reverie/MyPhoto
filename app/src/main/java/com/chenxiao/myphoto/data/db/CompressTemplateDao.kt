package com.chenxiao.myphoto.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * CompressTemplateDao（方案书 §13，D18 双组分表）。
 */
@Dao
interface CompressTemplateDao {

    @Query("SELECT * FROM compress_templates ORDER BY sortIndex ASC, id ASC")
    fun observeAll(): Flow<List<CompressTemplate>>

    @Query("SELECT * FROM compress_templates ORDER BY sortIndex ASC, id ASC")
    suspend fun getAll(): List<CompressTemplate>

    @Query("SELECT * FROM compress_templates WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CompressTemplate?

    @Query("SELECT * FROM compress_templates WHERE pinned = 1 ORDER BY sortIndex ASC, id ASC")
    fun observePinned(): Flow<List<CompressTemplate>>

    @Query("SELECT COALESCE(MAX(sortIndex), 0) FROM compress_templates")
    suspend fun maxSortIndex(): Int

    @Insert
    suspend fun insert(template: CompressTemplate): Long

    @Insert
    suspend fun insertAll(templates: List<CompressTemplate>)

    @Update
    suspend fun update(template: CompressTemplate)

    @Update
    suspend fun updateAll(templates: List<CompressTemplate>)

    @Delete
    suspend fun delete(template: CompressTemplate)

    @Query("DELETE FROM compress_templates WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM compress_templates")
    suspend fun count(): Int
}
