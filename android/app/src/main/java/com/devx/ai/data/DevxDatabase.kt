package com.devx.ai.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

@Entity(tableName = "knowledge_entries")
data class KnowledgeEntity(
    @PrimaryKey val id: String,
    val title: String,
    val category: String,
    val content: String,
    val sourceUrl: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "chat_sessions")
data class ChatSessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val language: String = "en",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val role: String,
    val content: String,
    val modelUsed: String = "",
    val ragSources: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "audit_logs")
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val action: String,
    val category: String,
    val detail: String,
    val outcome: String = "ok",
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface KnowledgeDao {
    @Query("SELECT * FROM knowledge_entries ORDER BY updatedAt DESC")
    suspend fun getAll(): List<KnowledgeEntity>

    @Query("SELECT * FROM knowledge_entries WHERE category = :category ORDER BY updatedAt DESC")
    suspend fun getByCategory(category: String): List<KnowledgeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: KnowledgeEntity)

    @Query("DELETE FROM knowledge_entries WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM knowledge_entries")
    suspend fun count(): Int
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_sessions ORDER BY updatedAt DESC")
    suspend fun getSessions(): List<ChatSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: ChatSessionEntity)

    @Query("DELETE FROM chat_sessions WHERE id = :id")
    suspend fun deleteSession(id: String)

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC")
    suspend fun getMessages(sessionId: String): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity)

    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId")
    suspend fun deleteMessagesForSession(sessionId: String)
}

@Dao
interface AuditDao {
    @Query("SELECT * FROM audit_logs ORDER BY createdAt DESC LIMIT 50")
    suspend fun recent(): List<AuditLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: AuditLogEntity)
}

@Database(
    entities = [
        KnowledgeEntity::class,
        ChatSessionEntity::class,
        ChatMessageEntity::class,
        AuditLogEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class DevxDatabase : RoomDatabase() {
    abstract fun knowledgeDao(): KnowledgeDao
    abstract fun chatDao(): ChatDao
    abstract fun auditDao(): AuditDao

    companion object {
        @Volatile
        private var INSTANCE: DevxDatabase? = null

        fun getInstance(context: Context): DevxDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DevxDatabase::class.java,
                    "devx_ai_local.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }

        suspend fun seedDefaultsIfEmpty(db: DevxDatabase) {
            if (db.knowledgeDao().count() > 0) return
            val now = System.currentTimeMillis()
            val seeds = listOf(
                KnowledgeEntity(
                    id = "seed-6gb-ram",
                    title = "6GB RAM Android Local Inference Budget",
                    category = "architecture",
                    content = "Target quantized Q4_K_M GGUF models under 2.2 GB (Qwen2.5-Coder 0.5B or 1.5B, Llama-3.2-1B). Keep n_ctx at 2048-4096 and share one loaded LLM across all 8 agent roles.",
                    updatedAt = now
                ),
                KnowledgeEntity(
                    id = "seed-github-security",
                    title = "GitHub Keystore & Token Isolation Policy",
                    category = "decision",
                    content = "GitHub access tokens are stored strictly in Android Keystore EncryptedSharedPreferences and never printed in logs or injected into AI prompts.",
                    updatedAt = now - 1000
                ),
                KnowledgeEntity(
                    id = "seed-apk-workflow",
                    title = "GitHub Actions Node 24 Android APK Build Rules",
                    category = "error_solution",
                    content = "Never reference secrets.* inside if: expressions (use env: + GITHUB_OUTPUT). Use actions/checkout@v6, actions/setup-java@v5, gradle/actions/setup-gradle@v6, actions/upload-artifact@v6, and native ANDROID_HOME sdkmanager.",
                    updatedAt = now - 2000
                )
            )
            seeds.forEach { db.knowledgeDao().upsert(it) }
        }
    }
}
