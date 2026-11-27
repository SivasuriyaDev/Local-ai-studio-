package com.devx.ai.engine

import android.app.ActivityManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Single shared local GGUF inference engine optimized for 6GB RAM Android smartphones.
 * All specialized DEVX agents share this single instance to prevent OOM conditions.
 */
class LlamaBridge(private val context: Context) {
    private val loadMutex = Mutex()
    @Volatile
    var loadedModelPath: String? = null
        private set

    companion object {
        private const val MIN_FREE_RAM_MB = 900L
        init {
            runCatching { System.loadLibrary("devx_llama") }
        }
    }

    private external fun nativeLoadModel(modelPath: String, nCtx: Int, nThreads: Int): Boolean
    private external fun nativeUnloadModel()

    fun getMemorySnapshotMb(): Pair<Long, Long> {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val availMb = info.availMem / (1024 * 1024)
        val totalMb = info.totalMem / (1024 * 1024)
        return availMb to totalMb
    }

    suspend fun loadModel(file: File, contextLength: Int = 2048, threads: Int = 4): Result<Unit> =
        loadMutex.withLock {
            withContext(Dispatchers.IO) {
                if (!file.exists() || !file.canRead()) {
                    return@withContext Result.failure(IllegalArgumentException("GGUF file not found"))
                }
                val (availMb, _) = getMemorySnapshotMb()
                if (availMb < MIN_FREE_RAM_MB) {
                    return@withContext Result.failure(
                        IllegalStateException("Insufficient free RAM (${availMb}MB available). Unload apps before loading model.")
                    )
                }
                nativeUnloadModel()
                val ok = nativeLoadModel(file.absolutePath, contextLength.coerceIn(512, 8192), threads)
                if (!ok) {
                    loadedModelPath = null
                    return@withContext Result.failure(IllegalStateException("llama.cpp rejected model file"))
                }
                loadedModelPath = file.absolutePath
                Result.success(Unit)
            }
        }

    suspend fun unloadModel() = loadMutex.withLock {
        withContext(Dispatchers.IO) {
            nativeUnloadModel()
            loadedModelPath = null
        }
    }
}
