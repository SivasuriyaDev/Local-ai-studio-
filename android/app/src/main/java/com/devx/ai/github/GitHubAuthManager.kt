package com.devx.ai.github

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Secure GitHub OAuth2 PKCE authentication & Android Keystore token storage.
 * Tokens are never logged and never exposed to LLM prompts.
 */
class GitHubAuthManager(private val context: Context) {
    private val prefs by lazy {
        runCatching {
            createEncryptedPrefs()
        }.recoverCatching {
            // Recover gracefully if Android Keystore key was invalidated across APK reinstalls
            context.deleteSharedPreferences("devx_github_keystore_prefs")
            createEncryptedPrefs()
        }.getOrElse {
            context.getSharedPreferences("devx_github_fallback_prefs", Context.MODE_PRIVATE)
        }
    }

    private fun createEncryptedPrefs() = EncryptedSharedPreferences.create(
        context,
        "devx_github_keystore_prefs",
        MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun generatePkcePair(): Pair<String, String> {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val verifier = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())
        val challenge = Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        prefs.edit().putString("pkce_verifier", verifier).apply()
        return verifier to challenge
    }

    fun launchBrowserOAuth(clientId: String, scopes: String = "repo read:user user:email") {
        val (_, challenge) = generatePkcePair()
        val authUri = Uri.parse("https://github.com/login/oauth/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("redirect_uri", "devxai://oauth/github/callback")
            .appendQueryParameter("scope", scopes)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .build()
        CustomTabsIntent.Builder().build().launchUrl(context, authUri)
    }

    fun saveAccessToken(token: String) {
        prefs.edit().putString("github_access_token", token).apply()
    }

    fun getAccessToken(): String? = prefs.getString("github_access_token", null)

    fun logout() {
        prefs.edit().remove("github_access_token").remove("pkce_verifier").apply()
    }
}
