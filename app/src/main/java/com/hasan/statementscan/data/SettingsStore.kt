package com.hasan.statementscan.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class EngineType { VISION, OFFLINE }

data class Settings(
    val engine: EngineType = EngineType.VISION,
    val model: String = DEFAULT_MODEL,
    val apiKey: String = "",
    val preprocess: Boolean = true
) {
    companion object {
        /** Latest Sonnet model id at the time of writing; editable in Settings. */
        const val DEFAULT_MODEL = "claude-sonnet-5-5"
    }
}

/** Non-secret settings in plain prefs; the API key only in EncryptedSharedPreferences. */
class SettingsStore(context: Context) {
    private val plain: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val secure: SharedPreferences? = try {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "secure_settings", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        null // keystore problem: the key is then kept in memory only, never in plain text
    }
    private var memoryKey = ""

    private val _state = MutableStateFlow(load())
    val state: StateFlow<Settings> = _state

    private fun load() = Settings(
        engine = runCatching { EngineType.valueOf(plain.getString("engine", "VISION")!!) }.getOrDefault(EngineType.VISION),
        model = plain.getString("model", Settings.DEFAULT_MODEL).orEmpty().ifBlank { Settings.DEFAULT_MODEL },
        apiKey = secure?.getString("api_key", "") ?: memoryKey,
        preprocess = plain.getBoolean("preprocess", true)
    )

    fun save(s: Settings) {
        plain.edit()
            .putString("engine", s.engine.name)
            .putString("model", s.model.trim().ifBlank { Settings.DEFAULT_MODEL })
            .putBoolean("preprocess", s.preprocess)
            .apply()
        if (secure != null) secure.edit().putString("api_key", s.apiKey.trim()).apply() else memoryKey = s.apiKey.trim()
        _state.value = load()
    }
}
