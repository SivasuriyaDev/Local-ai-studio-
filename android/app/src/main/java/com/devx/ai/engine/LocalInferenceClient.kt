package com.devx.ai.engine

import android.content.Context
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
import java.util.concurrent.TimeUnit

data class ActiveRuntimeState(
    val connected: Boolean = false,
    val mode: String = "none", // "none" | "local_http" | "native_gguf"
    val modelName: String = "",
    val endpointUrl: String = "",
    val estimatedRamMb: Int = 0,
    val statusMessage: String = "No local model loaded. Import a GGUF file or connect Termux llama-server / Ollama."
)

data class ChatTurn(
    val role: String,
    val content: String
)

class LocalInferenceClient(private val context: Context) {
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

    suspend fun probeLocalServer(baseUrl: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = baseUrl.trim().trimEnd('/')
            require(clean.startsWith("http://") || clean.startsWith("https://")) {
                "URL must start with http:// or https://"
            }
            // Try OpenAI-compatible /v1/models first (llama-server & Ollama both support it)
            val req = Request.Builder().url("$clean/v1/models").get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Server responded HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val data = json.optJSONArray("data")
                val modelId = if (data != null && data.length() > 0) {
                    data.getJSONObject(0).optString("id", "local-gguf")
                } else {
                    "local-gguf"
                }
                modelId
            }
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
            val clean = endpointUrl.trim().trimEnd('/')
            val msgArr = JSONArray()
            messages.forEach { m ->
                msgArr.put(JSONObject().put("role", m.role).put("content", m.content))
            }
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
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Local inference failed (HTTP ${resp.code}): ${raw.take(180)}")
                }
                val json = JSONObject(raw)
                val choices = json.optJSONArray("choices")
                val reply = choices?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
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
