package com.devx.ai.research

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class ResearchItem(
    val id: String,
    val source: String,
    val name: String,
    val url: String,
    val description: String,
    val license: String,
    val meta: String
)

class ResearchClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun search(query: String, source: String = "all"): Result<List<ResearchItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val q = URLEncoder.encode(query.trim(), "UTF-8")
            val results = mutableListOf<ResearchItem>()

            if (source == "all" || source == "github") {
                runCatching {
                    val req = Request.Builder()
                        .url("https://api.github.com/search/repositories?q=$q&per_page=6")
                        .header("User-Agent", "DEVX-AI-Android")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val items = JSONObject(resp.body?.string().orEmpty()).optJSONArray("items") ?: JSONArray()
                            for (i in 0 until items.length()) {
                                val o = items.getJSONObject(i)
                                val lic = o.optJSONObject("license")?.optString("spdx_id") ?: "Unknown"
                                results.add(
                                    ResearchItem(
                                        id = "gh-${o.optLong("id")}",
                                        source = "GitHub",
                                        name = o.optString("full_name"),
                                        url = o.optString("html_url"),
                                        description = o.optString("description", "").takeIf { it != "null" } ?: "Open-source repository",
                                        license = lic,
                                        meta = "${o.optInt("stargazers_count")} stars · ${o.optString("language", "Multi")}"
                                    )
                                )
                            }
                        }
                    }
                }
            }

            if (source == "all" || source == "huggingface") {
                runCatching {
                    val req = Request.Builder()
                        .url("https://huggingface.co/api/models?search=$q+gguf&limit=6")
                        .header("User-Agent", "DEVX-AI-Android")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val arr = JSONArray(resp.body?.string().orEmpty())
                            for (i in 0 until arr.length()) {
                                val o = arr.getJSONObject(i)
                                val id = o.optString("id")
                                results.add(
                                    ResearchItem(
                                        id = "hf-$id",
                                        source = "HuggingFace GGUF",
                                        name = id,
                                        url = "https://huggingface.co/$id",
                                        description = "Quantized GGUF model weights for llama.cpp offline inference.",
                                        license = "Open Weights",
                                        meta = "${o.optInt("downloads", 0)} downloads"
                                    )
                                )
                            }
                        }
                    }
                }
            }

            if (source == "all" || source == "npm") {
                runCatching {
                    val req = Request.Builder()
                        .url("https://registry.npmjs.org/-/v1/search?text=$q&size=5")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val objs = JSONObject(resp.body?.string().orEmpty()).optJSONArray("objects") ?: JSONArray()
                            for (i in 0 until objs.length()) {
                                val pkg = objs.getJSONObject(i).getJSONObject("package")
                                val name = pkg.optString("name")
                                results.add(
                                    ResearchItem(
                                        id = "npm-$name",
                                        source = "npm",
                                        name = name,
                                        url = pkg.optJSONObject("links")?.optString("npm") ?: "https://www.npmjs.com/package/$name",
                                        description = pkg.optString("description", "JavaScript/TypeScript package"),
                                        license = "Registry",
                                        meta = "v${pkg.optString("version")}"
                                    )
                                )
                            }
                        }
                    }
                }
            }

            results
        }
    }
}
