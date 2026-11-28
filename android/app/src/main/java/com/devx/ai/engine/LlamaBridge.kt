package com.devx.ai.engine

import android.app.ActivityManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * JNI callback invoked from C++ on every generated token (raw UTF-8 bytes, never Modified UTF-8).
 */
fun interface TokenStreamCallback {
    fun onToken(bytes: ByteArray)
}

/**
 * Single shared on-device llama.cpp GGUF inference engine optimized for 6GB RAM Android smartphones.
 * Supports real token-by-token streaming, instant cancellation, auto chat templates per model family,
 * and safe UTF-8 decoding for English, Tamil, and code output.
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
        private const val MIN_FREE_RAM_MB = 450L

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
    private external fun nativeGetLastErrorBytes(): ByteArray
    private external fun nativeRequestStop()
    private external fun nativeLoadModel(modelPath: String, nCtx: Int, nThreads: Int): Boolean
    private external fun nativeGenerateStream(
        promptBytes: ByteArray,
        maxTokens: Int,
        temperature: Float,
        callback: TokenStreamCallback?
    ): ByteArray
    private external fun nativeUnloadModel()

    fun isNativeEngineAvailable(): Boolean {
        if (!ensureNativeLibLoaded()) return false
        return runCatching { nativeIsEngineCompiled() }.getOrDefault(false)
    }

    fun stopGeneration() {
        if (nativeLibLoaded) {
            runCatching { nativeRequestStop() }
        }
    }

    private fun readNativeError(): String {
        if (!nativeLibLoaded) return ""
        return runCatching {
            String(nativeGetLastErrorBytes(), Charsets.UTF_8).trim()
        }.getOrDefault("")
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
                            "Built-in llama.cpp native library is not compiled in this APK. Rebuild via GitHub Actions or connect a local server."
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
                    val detail = readNativeError().ifBlank { "Check that ${file.name} is a valid Q4_K_M GGUF file." }
                    return@withContext Result.failure(
                        IllegalStateException("Could not load ${file.name}: $detail")
                    )
                }
                loadedModelPath = file.absolutePath
                loadedModelName = file.name
                Result.success(file.name)
            }
        }

    suspend fun generateStream(
        messages: List<ChatTurn>,
        temperature: Float = 0.35f,
        maxTokens: Int = 768,
        onProgress: (partialText: String, tokenCount: Int, tokensPerSec: Float) -> Unit = { _, _, _ -> }
    ): Result<String> = loadMutex.withLock {
        withContext(Dispatchers.IO) {
            if (loadedModelPath.isNullOrBlank() || !isNativeEngineAvailable()) {
                return@withContext Result.failure(IllegalStateException("No native GGUF model loaded."))
            }

            val formattedPrompt = formatPromptForModel(loadedModelName, messages)
            val promptBytes = formattedPrompt.toByteArray(Charsets.UTF_8)
            val startMs = System.currentTimeMillis()
            val byteBuffer = ByteArrayOutputStream()
            var tokenCount = 0

            val cb = TokenStreamCallback { chunkBytes ->
                if (chunkBytes.isNotEmpty()) {
                    byteBuffer.write(chunkBytes)
                    tokenCount += 1
                    val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000f
                    val tps = tokenCount / elapsedSec
                    val textSoFar = stripTrailingStopMarkers(String(byteBuffer.toByteArray(), Charsets.UTF_8))
                    onProgress(textSoFar, tokenCount, tps)
                }
            }

            val finalBytes = runCatching {
                nativeGenerateStream(
                    promptBytes = promptBytes,
                    maxTokens = maxTokens.coerceIn(24, 2048),
                    temperature = temperature.coerceIn(0f, 1.5f),
                    callback = cb
                )
            }.getOrElse { ex ->
                return@withContext Result.failure(ex)
            }

            val finalText = stripTrailingStopMarkers(String(finalBytes, Charsets.UTF_8)).trim()
            if (finalText.isEmpty()) {
                val nativeErr = readNativeError()
                val msg = if (nativeErr.isNotBlank()) {
                    "Native engine error: $nativeErr"
                } else {
                    "Model returned an empty response. Try tapping 'Test AI' in Models, lowering context length, or increasing temperature slightly (0.3-0.6)."
                }
                Result.failure(IllegalStateException(msg))
            } else {
                Result.success(finalText)
            }
        }
    }

    suspend fun generate(
        messages: List<ChatTurn>,
        temperature: Float = 0.35f,
        maxTokens: Int = 768
    ): Result<String> = generateStream(messages, temperature, maxTokens)

    suspend fun quickSelfTest(
        onProgress: (partialText: String, tokenCount: Int, tokensPerSec: Float) -> Unit = { _, _, _ -> }
    ): Result<String> {
        return generateStream(
            messages = listOf(
                ChatTurn("system", "You are DEVX AI. Reply concisely."),
                ChatTurn("user", "Reply with: DEVX AI local engine is working!")
            ),
            temperature = 0.2f,
            maxTokens = 48,
            onProgress = onProgress
        )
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

    private fun stripTrailingStopMarkers(text: String): String {
        var out = text
        val markers = listOf("<|im_end|>", "<|eot_id|>", "<end_of_turn>", "<|end|>", "<|endoftext|>", "</s>")
        for (m in markers) {
            val idx = out.indexOf(m)
            if (idx >= 0) {
                out = out.substring(0, idx)
            }
        }
        return out
    }

    /**
     * Formats multi-turn messages using the exact chat template expected by the loaded GGUF model family
     * (Llama-3.2, Gemma, Phi-3/4, Mistral/TinyLlama, or Qwen2.5/SmolLM ChatML).
     */
    private fun formatPromptForModel(modelName: String, messages: List<ChatTurn>): String {
        val lower = modelName.lowercase()
        val sb = StringBuilder()

        when {
            lower.contains("llama-3") || lower.contains("llama3") -> {
                sb.append("<|begin_of_text|>")
                for (turn in messages) {
                    val role = when (turn.role.lowercase()) {
                        "system" -> "system"
                        "assistant" -> "assistant"
                        else -> "user"
                    }
                    sb.append("<|start_header_id|>").append(role).append("<|end_header_id|>\n\n")
                    sb.append(turn.content.trim()).append("<|eot_id|>")
                }
                sb.append("<|start_header_id|>assistant<|end_header_id|>\n\n")
            }

            lower.contains("gemma") -> {
                var systemPrefix = ""
                for (turn in messages) {
                    when (turn.role.lowercase()) {
                        "system" -> systemPrefix = turn.content.trim()
                        "assistant" -> {
                            sb.append("<start_of_turn>model\n")
                            sb.append(turn.content.trim()).append("<end_of_turn>\n")
                        }
                        else -> {
                            sb.append("<start_of_turn>user\n")
                            if (systemPrefix.isNotBlank()) {
                                sb.append(systemPrefix).append("\n\n")
                                systemPrefix = ""
                            }
                            sb.append(turn.content.trim()).append("<end_of_turn>\n")
                        }
                    }
                }
                sb.append("<start_of_turn>model\n")
            }

            lower.contains("phi-3") || lower.contains("phi3") || lower.contains("phi-4") -> {
                for (turn in messages) {
                    val role = when (turn.role.lowercase()) {
                        "system" -> "system"
                        "assistant" -> "assistant"
                        else -> "user"
                    }
                    sb.append("<|").append(role).append("|>\n")
                    sb.append(turn.content.trim()).append("<|end|>\n")
                }
                sb.append("<|assistant|>\n")
            }

            lower.contains("mistral") || lower.contains("tinyllama") -> {
                var systemPrefix = ""
                for (turn in messages) {
                    when (turn.role.lowercase()) {
                        "system" -> systemPrefix = turn.content.trim()
                        "assistant" -> sb.append(turn.content.trim()).append("</s>\n")
                        else -> {
                            sb.append("[INST] ")
                            if (systemPrefix.isNotBlank()) {
                                sb.append(systemPrefix).append("\n\n")
                                systemPrefix = ""
                            }
                            sb.append(turn.content.trim()).append(" [/INST]\n")
                        }
                    }
                }
            }

            else -> {
                // Qwen2.5-Coder, SmolLM, DeepSeek, ChatML standard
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
            }
        }
        return sb.toString()
    }
}
