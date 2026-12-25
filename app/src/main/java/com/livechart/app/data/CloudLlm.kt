package com.livechart.app.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Optional cloud AI using the user's own API key. Any OpenAI-compatible
 * chat-completions endpoint works (OpenAI, Google Gemini, Groq, OpenRouter, ...).
 * The key is stored encrypted with the Android Keystore and only sent to that provider.
 */
object CloudLlm {
    data class Provider(val name: String, val baseUrl: String, val model: String, val keyUrl: String)

    val PROVIDERS = listOf(
        Provider("Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.0-flash", "https://aistudio.google.com/app/apikey"),
        Provider("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini", "https://platform.openai.com/api-keys"),
        Provider("Groq", "https://api.groq.com/openai/v1", "llama-3.1-8b-instant", "https://console.groq.com/keys"),
        Provider("OpenRouter", "https://openrouter.ai/api/v1", "meta-llama/llama-3.1-8b-instruct", "https://openrouter.ai/keys"),
        Provider("Custom", "", "", ""),
    )

    data class Config(val provider: String, val baseUrl: String, val model: String, val key: String) {
        val ready get() = key.isNotBlank() && baseUrl.startsWith("https://") && model.isNotBlank()
    }

    /**
     * Encrypted storage for the key, or null when the phone's keystore does not work. The key is then never stored
     * (it used to fall back to a plain file). A key left in that old plain file is moved into encrypted storage once
     * that works, and the plain copy is wiped.
     */
    private fun prefs(ctx: Context): android.content.SharedPreferences? {
        val enc = safely {
            EncryptedSharedPreferences.create(
                ctx, "cloud_ai",
                MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrNull()
        val plain = ctx.getSharedPreferences("cloud_ai_plain", Context.MODE_PRIVATE)
        if (plain.all.isNotEmpty()) {
            if (enc != null) {
                val e = enc.edit()
                plain.all.forEach { (k, v) -> if (v is String) e.putString(k, v) }
                e.commit()
            }
            // Never keep a key in plain text, even if it cannot be moved.
            plain.edit().clear().commit()
        }
        return enc
    }

    /** False when this phone cannot store the key encrypted; the key box then explains why it cannot be saved. */
    fun secureStorage(ctx: Context): Boolean = prefs(ctx) != null

    fun load(ctx: Context): Config {
        val p = prefs(ctx) ?: return Config(PROVIDERS[0].name, PROVIDERS[0].baseUrl, PROVIDERS[0].model, "")
        val prov = p.getString("provider", PROVIDERS[0].name)!!
        val d = PROVIDERS.firstOrNull { it.name == prov } ?: PROVIDERS[0]
        return Config(prov, p.getString("baseUrl", d.baseUrl)!!, p.getString("model", d.model)!!, p.getString("key", "")!!)
    }

    /** Returns false when the key could not be stored securely (it is then used for this session only). */
    fun save(ctx: Context, c: Config): Boolean {
        val p = prefs(ctx) ?: return false
        p.edit().putString("provider", c.provider).putString("baseUrl", c.baseUrl.trimEnd('/')).putString("model", c.model.trim())
            .putString("key", c.key.trim()).apply()
        return true
    }

    fun clearKey(ctx: Context) { prefs(ctx)?.edit()?.remove("key")?.apply() }

    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    suspend fun ask(c: Config, system: String, user: String): String = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("model", c.model)
            .put("temperature", 0.3)
            .put("max_tokens", 500)
            .put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", system)).put(JSONObject().put("role", "user").put("content", user)))
        var last: Exception? = null
        repeat(3) { attempt ->
            if (attempt > 0) kotlinx.coroutines.delay(1500L shl (attempt - 1))
            try {
                val req = Request.Builder().url(c.baseUrl.trimEnd('/') + "/chat/completions")
                    .header("Authorization", "Bearer ${c.key}")
                    .header("Content-Type", "application/json")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                http.newCall(req).execute().use { r ->
                    val txt = r.body?.string().orEmpty()
                    if (r.code == 401 || r.code == 403) throw IllegalStateException("The API key was rejected (HTTP ${r.code}). Check it in AI settings.")
                    if (r.code == 429 || r.code >= 500) throw java.io.IOException("Provider busy (HTTP ${r.code})")
                    if (!r.isSuccessful) throw IllegalStateException("AI provider error HTTP ${r.code}: " + txt.take(200))
                    return@withContext JSONObject(txt).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content").trim()
                }
            } catch (e: IllegalStateException) {
                throw e
            } catch (e: Exception) { e.rethrowIfCancelled();
                last = e
            }
        }
        throw IllegalStateException("Could not reach the AI provider after 3 tries (${last?.message}).")
    }
}
