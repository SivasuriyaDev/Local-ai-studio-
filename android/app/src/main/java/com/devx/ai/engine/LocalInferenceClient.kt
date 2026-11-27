package com.devx.ai.engine

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.ConnectException
import java.util.concurrent.TimeUnit

data class ActiveRuntimeState(
    val connected: Boolean = false,
    val mode: String = "none", // "none" | "local_http" | "native_gguf"
    val modelName: String = "",
    val endpointUrl: String = "",
    val estimatedRamMb: Int = 0,
    val statusMessage: String = "No local model loaded. Download & load a GGUF model below, or connect a local server."
)

data class ChatTurn(
    val role: String,
    val content: String
)

class LocalInferenceClient(private val context: Context) {
    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var activeDownloadCall: Call? = null

    fun getModelsDir(): File {
        val dir = File(context.getExternalFilesDir("models") ?: context.filesDir, "gguf")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun listDownloadedGgufFiles(): List<File> {
        return getModelsDir()
            .listFiles { f -> f.isFile && f.name.endsWith(".gguf", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    suspend fun importUriToModelsDir(uri: Uri, rawName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = rawName
                .substringAfterLast('/')
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .let { if (it.endsWith(".gguf", ignoreCase = true)) it else "$it.gguf" }
            val outFile = File(getModelsDir(), safeName)
            val tmpFile = File(getModelsDir(), "$safeName.part")
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Could not open selected GGUF file.")
            input.use { ins ->
                FileOutputStream(tmpFile).use { outs ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n == -1) break
                        outs.write(buf, 0, n)
                    }
                }
            }
            if (outFile.exists()) outFile.delete()
            tmpFile.renameTo(outFile)
            outFile
        }
    }

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    suspend fun autoDetectLocalServer(): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        val candidates = listOf(
            "http://127.0.0.1:8080",
            "http://127.0.0.1:11434",
            "http://127.0.0.1:1234"
        )
        for (url in candidates) {
            val res = probeLocalServer(url)
            if (res.isSuccess) {
                return@withContext Result.success(url to res.getOrThrow())
            }
        }
        Result.failure(
            IllegalStateException(
                "No local server found on ports 8080, 11434, or 1234. Use the built-in GGUF model engine below (no server needed), or enter your PC/Termux IP address."
            )
        )
    }

    suspend fun probeLocalServer(baseUrl: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = normalizeUrl(baseUrl)
            require(clean.isNotBlank()) { "Enter a server URL such as http://127.0.0.1:8080" }

            // 1. OpenAI-compatible /v1/models (llama-server, LM Studio, Ollama v0.1.24+)
            val openAiTry = runCatching {
                val req = Request.Builder().url("$clean/v1/models").get().build()
                probeClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    val json = JSONObject(body)
                    val data = json.optJSONArray("data")
                    if (data != null && data.length() > 0) {
                        data.getJSONObject(0).optString("id", "local-gguf")
                    } else {
                        "local-gguf"
                    }
                }
            }
            if (openAiTry.isSuccess) return@runCatching openAiTry.getOrThrow()

            // 2. Native Ollama /api/tags fallback
            val ollamaTry = runCatching {
                val req = Request.Builder().url("$clean/api/tags").get().build()
                probeClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val models = json.optJSONArray("models")
                    if (models != null && models.length() > 0) {
                        models.getJSONObject(0).optString("name", "ollama-local")
                    } else {
                        throw IllegalStateException("Ollama is running at $clean, but has no pulled models yet.")
                    }
                }
            }
            if (ollamaTry.isSuccess) return@runCatching ollamaTry.getOrThrow()

            // 3. llama-server /health fallback
            val healthTry = runCatching {
                val req = Request.Builder().url("$clean/health").get().build()
                probeClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) "llama-server-local" else throw IllegalStateException("HTTP ${resp.code}")
                }
            }
            if (healthTry.isSuccess) return@runCatching healthTry.getOrThrow()

            val rootEx = openAiTry.exceptionOrNull()
            if (rootEx is ConnectException || rootEx?.message?.contains("Failed to connect", ignoreCase = true) == true) {
                throw IllegalStateException(
                    "Nothing is listening at $clean. Download & load a built-in GGUF model below (runs directly inside DEVX AI), or start llama-server/Ollama first."
                )
            }
            throw IllegalStateException("Could not reach $clean (${rootEx?.message ?: "connection failed"})")
        }
    }

    suspend fun chatCompletion(
        endpointUrl: String,
        modelName: String,
        messages: List<ChatTurn>,
        temperature: Float,
        maxTokens: Int
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = normalizeUrl(endpointUrl)
            val msgArr = JSONArray()
            messages.forEach { m ->
                msgArr.put(JSONObject().put("role", m.role).put("content", m.content))
            }

            // Try OpenAI-compatible /v1/chat/completions first
            val payload = JSONObject()
                .put("model", modelName.ifBlank { "local-gguf" })
                .put("messages", msgArr)
                .put("temperature", temperature.toDouble())
                .put("max_tokens", maxTokens)
                .put("stream", false)

            val req = Request.Builder()
                .url("$clean/v1/chat/completions")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val json = JSONObject(raw)
                    val choices = json.optJSONArray("choices")
                    val reply = choices?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
                    if (reply.isNotBlank()) return@runCatching reply
                }
            }

            // Fallback to native Ollama /api/chat
            val ollamaPayload = JSONObject()
                .put("model", modelName.ifBlank { "llama3.2:1b" })
                .put("messages", msgArr)
                .put("stream", false)
            val ollamaReq = Request.Builder()
                .url("$clean/api/chat")
                .post(ollamaPayload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(ollamaReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Local inference failed (HTTP ${resp.code}): ${raw.take(180)}")
                }
                val json = JSONObject(raw)
                val reply = json.optJSONObject("message")?.optString("content").orEmpty()
                reply.ifBlank { "(Empty response from local runtime)" }
            }
        }
    }

    suspend fun downloadModel(
        item: GgufCatalogItem,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val outFile = File(getModelsDir(), item.fileName)
            val tmpFile = File(getModelsDir(), "${item.fileName}.part")
            val req = Request.Builder().url(item.downloadUrl).get().build()
            val call = client.newCall(req)
            activeDownloadCall = call
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Download HTTP ${resp.code}")
                    }
                    val body = resp.body ?: throw IllegalStateException("Empty response body")
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        FileOutputStream(tmpFile).use { output ->
                            val buf = ByteArray(64 * 1024)
                            var downloaded = 0L
                            var lastPct = -1
                            while (true) {
                                val read = input.read(buf)
                                if (read == -1) break
                                output.write(buf, 0, read)
                                downloaded += read
                                if (total > 0) {
                                    val pct = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        onProgress(pct)
                                    }
                                }
                            }
                        }
                    }
                }
                if (outFile.exists()) outFile.delete()
                tmpFile.renameTo(outFile)
                onProgress(100)
                outFile
            } finally {
                activeDownloadCall = null
            }
        }
    }

    fun cancelDownload() {
        activeDownloadCall?.cancel()
        activeDownloadCall = null
    }
}
