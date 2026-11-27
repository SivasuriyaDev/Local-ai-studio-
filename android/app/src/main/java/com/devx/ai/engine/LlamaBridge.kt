package com.devx.ai.engine

import android.app.ActivityManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Single shared on-device llama.cpp GGUF inference engine optimized for 6GB RAM Android smartphones.
 * All specialized DEVX agents share this single instance to prevent OOM conditions.
 */
class LlamaBridge(private val context: Context) {
    private val loadMutex = Mutex()

    @Volatile
    var loadedModelPath: String? = null
        private set

    @Volatile
    var loadedModelName: String = ""
        private set

    companion object {
        private const val MIN_FREE_RAM_MB = 650L
        @Volatile
        private var nativeLibAttempted: Boolean = false
        @Volatile
        private var nativeLibLoaded: Boolean = false

        @Synchronized
        private fun ensureNativeLibLoaded(): Boolean {
            if (!nativeLibAttempted) {
                nativeLibAttempted = true
                nativeLibLoaded = runCatching {
                    System.loadLibrary("devx_llama")
                    true
                }.getOrDefault(false)
            }
            return nativeLibLoaded
        }
    }

    private external fun nativeIsEngineCompiled(): Boolean
    private external fun nativeLoadModel(modelPath: String, nCtx: Int, nThreads: Int): Boolean
    private external fun nativeGenerate(prompt: String, maxTokens: Int, temperature: Float): String
    private external fun nativeUnloadModel()

    fun isNativeEngineAvailable(): Boolean {
        if (!ensureNativeLibLoaded()) return false
        return runCatching { nativeIsEngineCompiled() }.getOrDefault(false)
    }

    fun getMemorySnapshotMb(): Pair<Long, Long> {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val availMb = info.availMem / (1024 * 1024)
        val totalMb = info.totalMem / (1024 * 1024)
        return availMb to totalMb
    }

    suspend fun loadModel(file: File, contextLength: Int = 2048, threads: Int = 4): Result<String> =
        loadMutex.withLock {
            withContext(Dispatchers.IO) {
                if (!file.exists() || !file.canRead()) {
                    return@withContext Result.failure(IllegalArgumentException("GGUF file not found on device."))
                }
                if (!isNativeEngineAvailable()) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "Built-in llama.cpp native library is not compiled in this APK. Rebuild with GitHub Actions workflow v2.1+ or connect a local server URL."
                        )
                    )
                }
                val (availMb, _) = getMemorySnapshotMb()
                if (availMb < MIN_FREE_RAM_MB) {
                    return@withContext Result.failure(
                        IllegalStateException("Low free RAM (${availMb}MB free). Close background apps before loading GGUF model.")
                    )
                }
                runCatching { nativeUnloadModel() }
                val safeCtx = contextLength.coerceIn(512, 4096)
                val safeThreads = threads.coerceIn(1, 6)
                val ok = runCatching {
                    nativeLoadModel(file.absolutePath, safeCtx, safeThreads)
                }.getOrDefault(false)
                if (!ok) {
                    loadedModelPath = null
                    loadedModelName = ""
                    return@withContext Result.failure(
                        IllegalStateException("llama.cpp could not load ${file.name}. Verify the file is a valid Q4_K_M GGUF model.")
                    )
                }
                loadedModelPath = file.absolutePath
                loadedModelName = file.name
                Result.success(file.name)
            }
        }

    suspend fun generate(
        messages: List<ChatTurn>,
        temperature: Float = 0.35f,
        maxTokens: Int = 512
    ): Result<String> = loadMutex.withLock {
        withContext(Dispatchers.IO) {
            if (loadedModelPath.isNullOrBlank() || !isNativeEngineAvailable()) {
                return@withContext Result.failure(IllegalStateException("No native GGUF model loaded."))
            }
            val prompt = formatChatMlPrompt(messages)
            val raw = runCatching {
                nativeGenerate(prompt, maxTokens.coerceIn(32, 1024), temperature.coerceIn(0f, 1.5f))
            }.getOrElse { ex ->
                return@withContext Result.failure(ex)
            }
            val cleaned = raw.trim()
            if (cleaned.isEmpty()) {
                Result.failure(IllegalStateException("Model returned an empty response. Try lowering context length or reloading the GGUF model."))
            } else {
                Result.success(cleaned)
            }
        }
    }

    suspend fun unloadModel() = loadMutex.withLock {
        withContext(Dispatchers.IO) {
            if (nativeLibLoaded) {
                runCatching { nativeUnloadModel() }
            }
            loadedModelPath = null
            loadedModelName = ""
        }
    }

    private fun formatChatMlPrompt(messages: List<ChatTurn>): String {
        val sb = StringBuilder()
        for (turn in messages) {
            val role = when (turn.role.lowercase()) {
                "system" -> "system"
                "assistant" -> "assistant"
                else -> "user"
            }
            sb.append("<|im_start|>").append(role).append('\n')
            sb.append(turn.content.trim()).append("<|im_end|>\n")
        }
        sb.append("<|im_start|>assistant\n")
        return sb.toString()
    }
}
