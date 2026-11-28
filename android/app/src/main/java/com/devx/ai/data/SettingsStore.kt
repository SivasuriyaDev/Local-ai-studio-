package com.devx.ai.data

import android.content.Context

data class DevxSettings(
    val offlineMode: Boolean = false,
    val darkTheme: Boolean = false,
    val lastProjectId: String = "",
    val lastChatSessionId: String = "",
    val lastGgufPath: String = "",
    val askBeforeExternalDownload: Boolean = true,
    val askBeforeGitPush: Boolean = true,
    val askBeforeDeleteFiles: Boolean = true,
    val askBeforeDestructiveTerminal: Boolean = true,
    val contextLength: Int = 2048,
    val temperature: Float = 0.35f,
    val maxTokens: Int = 768,
    val threads: Int = 4,
    val localEndpointUrl: String = "http://127.0.0.1:8080"
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("devx_ai_settings", Context.MODE_PRIVATE)

    fun load(): DevxSettings = DevxSettings(
        offlineMode = prefs.getBoolean("offlineMode", false),
        darkTheme = prefs.getBoolean("darkTheme", false),
        lastProjectId = prefs.getString("lastProjectId", "") ?: "",
        lastChatSessionId = prefs.getString("lastChatSessionId", "") ?: "",
        lastGgufPath = prefs.getString("lastGgufPath", "") ?: "",
        askBeforeExternalDownload = prefs.getBoolean("askBeforeExternalDownload", true),
        askBeforeGitPush = prefs.getBoolean("askBeforeGitPush", true),
        askBeforeDeleteFiles = prefs.getBoolean("askBeforeDeleteFiles", true),
        askBeforeDestructiveTerminal = prefs.getBoolean("askBeforeDestructiveTerminal", true),
        contextLength = prefs.getInt("contextLength", 2048),
        temperature = prefs.getFloat("temperature", 0.35f),
        maxTokens = prefs.getInt("maxTokens", 768),
        threads = prefs.getInt("threads", 4),
        localEndpointUrl = prefs.getString("localEndpointUrl", "http://127.0.0.1:8080")
            ?: "http://127.0.0.1:8080"
    )

    fun save(s: DevxSettings) {
        prefs.edit()
            .putBoolean("offlineMode", s.offlineMode)
            .putBoolean("darkTheme", s.darkTheme)
            .putString("lastProjectId", s.lastProjectId)
            .putString("lastChatSessionId", s.lastChatSessionId)
            .putString("lastGgufPath", s.lastGgufPath)
            .putBoolean("askBeforeExternalDownload", s.askBeforeExternalDownload)
            .putBoolean("askBeforeGitPush", s.askBeforeGitPush)
            .putBoolean("askBeforeDeleteFiles", s.askBeforeDeleteFiles)
            .putBoolean("askBeforeDestructiveTerminal", s.askBeforeDestructiveTerminal)
            .putInt("contextLength", s.contextLength)
            .putFloat("temperature", s.temperature)
            .putInt("maxTokens", s.maxTokens)
            .putInt("threads", s.threads)
            .putString("localEndpointUrl", s.localEndpointUrl)
            .apply()
    }
}
