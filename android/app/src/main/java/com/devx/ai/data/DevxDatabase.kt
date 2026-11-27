package com.devx.ai.data

import androidx.room.*

@Entity(tableName = "knowledge_entries")
data class KnowledgeEntity(
    @PrimaryKey val id: String,
    val title: String,
    val category: String,
    val content: String,
    val updatedAt: Long
)

@Dao
interface KnowledgeDao {
    @Query("SELECT * FROM knowledge_entries ORDER BY updatedAt DESC")
    suspend fun getAll(): List<KnowledgeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: KnowledgeEntity)

    @Query("DELETE FROM knowledge_entries WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Database(entities = [KnowledgeEntity::class], version = 1, exportSchema = false)
abstract class DevxDatabase : RoomDatabase() {
    abstract fun knowledgeDao(): KnowledgeDao
}
