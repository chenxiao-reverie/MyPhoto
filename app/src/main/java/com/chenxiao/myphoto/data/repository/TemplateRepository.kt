package com.chenxiao.myphoto.data.repository

import androidx.room.withTransaction
import com.chenxiao.myphoto.data.db.CompressTemplate
import com.chenxiao.myphoto.data.db.CompressTemplateDao
import com.chenxiao.myphoto.data.db.MyPhotoDatabase
import com.chenxiao.myphoto.data.db.SeedData
import com.chenxiao.myphoto.data.db.SizeRule
import com.chenxiao.myphoto.data.db.SizeRulesCodec
import com.chenxiao.myphoto.data.db.SizeTemplate
import com.chenxiao.myphoto.data.db.SizeTemplateDao
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 模板管理数据出口（M2-T2，方案书 §16.4 / D18 / D19）：
 * 大小筛选模板完整 CRUD + 拖拽排序回写 sortIndex + 恢复默认 seed（落末位）；
 * 发布压缩组本期仅列表/置顶/排序（CRUD 编辑器属 M6-T3）。
 */
@Singleton
class TemplateRepository @Inject constructor(
    private val db: MyPhotoDatabase,
    private val sizeDao: SizeTemplateDao,
    private val compressDao: CompressTemplateDao
) {
    // ---- 大小筛选组 ----
    fun observeSizeTemplates(): Flow<List<SizeTemplate>> = sizeDao.observeAll()

    suspend fun getSizeTemplate(id: Long): SizeTemplate? = sizeDao.getById(id)

    /** 新建：追加到列表末位（空表从 0 起，不留空洞） */
    suspend fun createSizeTemplate(name: String, rules: List<SizeRule>, pinned: Boolean): Long {
        val idx = sizeDao.getAll().let { if (it.isEmpty()) 0 else it.maxOf { t -> t.sortIndex } + 1 }
        return sizeDao.insert(
            SizeTemplate(name = name.trim(), rulesJson = SizeRulesCodec.encode(rules), pinned = pinned, sortIndex = idx)
        )
    }

    /** 编辑：保留 id / isBuiltin / sortIndex（内置可编辑，D11） */
    suspend fun updateSizeRules(id: Long, name: String, rules: List<SizeRule>, pinned: Boolean) {
        val old = sizeDao.getById(id) ?: return
        sizeDao.update(
            old.copy(name = name.trim(), rulesJson = SizeRulesCodec.encode(rules), pinned = pinned)
        )
    }

    suspend fun renameSizeTemplate(id: Long, name: String) {
        val old = sizeDao.getById(id) ?: return
        sizeDao.update(old.copy(name = name.trim()))
    }

    suspend fun setSizePinned(id: Long, pinned: Boolean) {
        val old = sizeDao.getById(id) ?: return
        sizeDao.update(old.copy(pinned = pinned))
    }

    /** 复制：名称加「副本」后缀，pinned 关闭（避免主页胶囊重复），落末位 */
    suspend fun duplicateSizeTemplate(id: Long): Long {
        val src = sizeDao.getById(id) ?: return -1L
        val all = sizeDao.getAll()
        val idx = if (all.isEmpty()) 0 else all.maxOf { it.sortIndex } + 1
        return sizeDao.insert(
            src.copy(id = 0, name = "${src.name} 副本", isBuiltin = false, pinned = false, sortIndex = idx)
        )
    }

    suspend fun deleteSizeTemplate(id: Long) = sizeDao.deleteById(id)

    /** 拖拽落点回写 sortIndex = 列表下标（D19：顺序完全由拖拽决定） */
    suspend fun reorderSizeTemplates(orderedIds: List<Long>) {
        db.withTransaction {
            val byId = sizeDao.getAll().associateBy { it.id }
            sizeDao.updateAll(
                orderedIds.mapNotNull { byId[it] }.mapIndexed { index, t -> t.copy(sortIndex = index) }
            )
        }
    }

    /**
     * 恢复内置大小模板：按名称去重，缺失的 seed 重建为 isBuiltin=true/pinned=true，sortIndex 置于列表末位。
     * @return 重建数量
     */
    suspend fun restoreSizeDefaults(): Int {
        var created = 0
        db.withTransaction {
            val existing = sizeDao.getAll()
            val existingNames = existing.map { it.name }.toSet()
            var idx = if (existing.isEmpty()) -1 else existing.maxOf { it.sortIndex }
            SeedData.sizeTemplates.filter { it.name !in existingNames }.forEach { seed ->
                idx += 1
                sizeDao.insert(seed.copy(sortIndex = idx))
                created += 1
            }
        }
        return created
    }

    // ---- 发布压缩组（本期：列表 / 置顶 / 排序 / 恢复默认）----
    fun observeCompressTemplates(): Flow<List<CompressTemplate>> = compressDao.observeAll()

    suspend fun getCompressTemplate(id: Long): CompressTemplate? = compressDao.getById(id)

    /** 新建压缩模板：落列表末位；自定义模板 isBuiltin=false */
    suspend fun createCompressTemplate(template: CompressTemplate): Long {
        val idx = compressDao.getAll().let { if (it.isEmpty()) 0 else it.maxOf { t -> t.sortIndex } + 1 }
        return compressDao.insert(
            template.copy(id = 0, name = template.name.trim(), isBuiltin = false, sortIndex = idx)
        )
    }

    /** 编辑：保留 id / isBuiltin / sortIndex（内置可编辑，D11） */
    suspend fun updateCompressTemplate(template: CompressTemplate) {
        val old = compressDao.getById(template.id) ?: return
        compressDao.update(
            template.copy(
                name = template.name.trim(),
                isBuiltin = old.isBuiltin,
                sortIndex = old.sortIndex
            )
        )
    }

    suspend fun deleteCompressTemplate(id: Long) = compressDao.deleteById(id)

    suspend fun setCompressPinned(id: Long, pinned: Boolean) {
        val old = compressDao.getById(id) ?: return
        compressDao.update(old.copy(pinned = pinned))
    }

    suspend fun reorderCompressTemplates(orderedIds: List<Long>) {
        db.withTransaction {
            val byId = compressDao.getAll().associateBy { it.id }
            compressDao.updateAll(
                orderedIds.mapNotNull { byId[it] }.mapIndexed { index, t -> t.copy(sortIndex = index) }
            )
        }
    }

    /** 恢复内置压缩模板：按名称去重重建缺失 seed，sortIndex 置于列表末位 */
    suspend fun restoreCompressDefaults(): Int {
        var created = 0
        db.withTransaction {
            val existing = compressDao.getAll()
            val existingNames = existing.map { it.name }.toSet()
            var idx = if (existing.isEmpty()) -1 else existing.maxOf { it.sortIndex }
            SeedData.compressTemplates.filter { it.name !in existingNames }.forEach { seed ->
                idx += 1
                compressDao.insert(seed.copy(sortIndex = idx))
                created += 1
            }
        }
        return created
    }
}
