package com.vani.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.store by preferencesDataStore("vani_settings")

/** AES-GCM with a non-exportable Android Keystore key. Secrets are never logged. */
object SecretBox {
    private const val ALIAS = "vani_secret_key"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return g.generateKey()
    }
    fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }
    fun decrypt(blob: String): String? = runCatching {
        val b = Base64.decode(blob, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b.copyOfRange(0, 12))) }
        String(c.doFinal(b.copyOfRange(12, b.size)))
    }.getOrNull()
}

const val DEFAULT_CHAT_MODEL = "gemini-3.5-flash-lite"
const val DEFAULT_LIVE_MODEL = "gemini-4-live"

/** Gemini Live models offered in Settings (they are not returned by ListModels, so the list is fixed). */
val LIVE_MODELS = listOf(
    "gemini-4-live" to "Gemini 4 Live: newest native-audio voice model",
    "gemini-3.8-live" to "Gemini 3.8 Live",
    "gemini-3.8-live-extended-thinking" to "Gemini 3.8 Live with extended thinking (slower, reasons more)",
    "gemini-2.5-flash-native-audio-preview-12-2025" to "Gemini 2.5 Flash native audio (older, previous default)",
)

data class Prefs(
    val silenceSec: Float = 1.5f,
    val model: String = DEFAULT_CHAT_MODEL,
    val wakeEnabled: Boolean = false,
    val wakeSensitivity: Float = 0.6f,
    val volumeDoubleDown: Boolean = true,
    val volumeUpDown: Boolean = false,
    val floatingButton: Boolean = false,
    val confirmRisky: Boolean = true,
    val hasGeminiKey: Boolean = false,
    val hasPicoKey: Boolean = false,
    val wakeModelPath: String = "",
        val externalTriggers: Boolean = true,
            val liveModel: String = DEFAULT_LIVE_MODEL,
    /** "porcupine" (Picovoice, needs AccessKey + .ppn) or "oww" (openWakeWord, free, TFLite files in assets/oww). */
    val wakeEngine: String = "porcupine",
    val owwThreshold: Float = 0.5f,
)

class SettingsRepo(private val ctx: Context) {
    private object K {
        val silence = floatPreferencesKey("silence"); val model = stringPreferencesKey("model")
        val wake = booleanPreferencesKey("wake"); val sens = floatPreferencesKey("sens")
        val volDD = booleanPreferencesKey("voldd"); val volUD = booleanPreferencesKey("volud")
        val float = booleanPreferencesKey("float"); val confirm = booleanPreferencesKey("confirm")
        val gKey = stringPreferencesKey("gemini_key_enc"); val pKey = stringPreferencesKey("pico_key_enc")
        val wakeModel = stringPreferencesKey("wake_model"); val liveModel = stringPreferencesKey("live_model")
                val ext = booleanPreferencesKey("ext_triggers")
        val wakeEngine = stringPreferencesKey("wake_engine"); val owwThr = floatPreferencesKey("oww_threshold")
    }
    val prefs: Flow<Prefs> = ctx.store.data.map { p ->
        Prefs(p[K.silence] ?: 1.5f, p[K.model] ?: DEFAULT_CHAT_MODEL, p[K.wake] ?: false, p[K.sens] ?: 0.6f,
            p[K.volDD] ?: true, p[K.volUD] ?: false, p[K.float] ?: false, p[K.confirm] ?: true,
            p[K.gKey] != null, p[K.pKey] != null, p[K.wakeModel] ?: "", p[K.ext] ?: true, p[K.liveModel] ?: DEFAULT_LIVE_MODEL,
            p[K.wakeEngine] ?: "porcupine", p[K.owwThr] ?: 0.5f)
    }
    suspend fun edit(f: (MutablePreferences) -> Unit) { ctx.store.edit { f(it) } }
    suspend fun setSilence(v: Float) = edit { it[K.silence] = v.coerceIn(0.5f, 10f) }
    suspend fun setModel(v: String) = edit { it[K.model] = v }
        suspend fun liveModelNow(): String = prefs.first().liveModel
        suspend fun setLiveModel(v: String) = edit { it[K.liveModel] = v.trim().removePrefix("models/") }
    suspend fun setWake(v: Boolean) = edit { it[K.wake] = v }
    suspend fun setWakeEngine(v: String) = edit { it[K.wakeEngine] = if (v == "oww") "oww" else "porcupine" }
    suspend fun setOwwThreshold(v: Float) = edit { it[K.owwThr] = v.coerceIn(0.1f, 0.95f) }
    suspend fun setSens(v: Float) = edit { it[K.sens] = v }
    suspend fun setVolDD(v: Boolean) = edit { it[K.volDD] = v }
    suspend fun setVolUD(v: Boolean) = edit { it[K.volUD] = v }
    suspend fun setFloat(v: Boolean) = edit { it[K.float] = v }
    suspend fun setConfirm(v: Boolean) = edit { it[K.confirm] = v }
    suspend fun setWakeModel(v: String) = edit { it[K.wakeModel] = v }
        suspend fun setExternal(v: Boolean) = edit { it[K.ext] = v }
    suspend fun saveGeminiKey(k: String) = edit { it[K.gKey] = SecretBox.encrypt(k.trim()) }
    suspend fun savePicoKey(k: String) = edit { it[K.pKey] = SecretBox.encrypt(k.trim()) }
    suspend fun geminiKey(): String? = ctx.store.data.first()[K.gKey]?.let(SecretBox::decrypt)
    suspend fun picoKey(): String? = ctx.store.data.first()[K.pKey]?.let(SecretBox::decrypt)
}
