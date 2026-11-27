package com.devx.ai.github

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class GitHubUserProfile(
    val login: String,
    val name: String,
    val publicRepos: Int
)

data class GitHubRepoItem(
    val fullName: String,
    val htmlUrl: String,
    val description: String,
    val isPrivate: Boolean,
    val stars: Int,
    val language: String
)

class GitHubApiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private fun buildRequest(url: String, token: String?): Request {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "DEVX-AI-Android")
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        return builder.build()
    }

    suspend fun verifyUser(token: String): Result<GitHubUserProfile> = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(buildRequest("https://api.github.com/user", token)).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("GitHub token rejected (HTTP ${resp.code})")
                }
                val j = JSONObject(resp.body?.string().orEmpty())
                GitHubUserProfile(
                    login = j.getString("login"),
                    name = j.optString("name").ifBlank { j.getString("login") },
                    publicRepos = j.optInt("public_repos", 0)
                )
            }
        }
    }

    suspend fun listPersonalRepos(token: String): Result<List<GitHubRepoItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://api.github.com/user/repos?sort=updated&per_page=20&affiliation=owner,collaborator"
            client.newCall(buildRequest(url, token)).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("GitHub HTTP ${resp.code}")
                val arr = JSONArray(resp.body?.string().orEmpty())
                parseRepoArray(arr)
            }
        }
    }

    suspend fun searchRepositories(query: String, token: String?): Result<List<GitHubRepoItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val q = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "https://api.github.com/search/repositories?q=$q&sort=stars&per_page=15"
            client.newCall(buildRequest(url, token)).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Search HTTP ${resp.code}")
                val items = JSONObject(resp.body?.string().orEmpty()).optJSONArray("items") ?: JSONArray()
                parseRepoArray(items)
            }
        }
    }

    private fun parseRepoArray(arr: JSONArray): List<GitHubRepoItem> {
        val list = mutableListOf<GitHubRepoItem>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(
                GitHubRepoItem(
                    fullName = o.optString("full_name"),
                    htmlUrl = o.optString("html_url"),
                    description = o.optString("description", "").takeIf { it != "null" } ?: "",
                    isPrivate = o.optBoolean("private", false),
                    stars = o.optInt("stargazers_count", 0),
                    language = o.optString("language", "").takeIf { it != "null" } ?: ""
                )
            )
        }
        return list
    }
}
