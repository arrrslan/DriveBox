package com.arslan.drivebox.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.arslan.drivebox.BuildConfig
import com.arslan.drivebox.domain.model.PlayerEngineType
import com.arslan.drivebox.domain.model.QualityPreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "drivebox_prefs")

data class UserPreferences(
    val signedInEmail: String? = null,
    val signedInName: String? = null,
    val tmdbKey: String = BuildConfig.TMDB_KEY,
    val defaultPlayerEngine: PlayerEngineType = PlayerEngineType.MEDIA3_FFMPEG,
    val preferredQuality: QualityPreference = QualityPreference.AUTO,
    val cacheSizeMb: Int = 512,
    val transcoderProxyBaseUrl: String = "",
    val driveChangesStartPageToken: String? = null,
    val lastCloudSyncMs: Long = 0L,
    val subtitleFontScale: Float = 1.0f,
    val autoSyncAppData: Boolean = true,
    val preferHardwareDecoding: Boolean = true
)

class PreferencesStore(private val context: Context) {

    private object Keys {
        val SIGNED_IN_EMAIL = stringPreferencesKey("signed_in_email")
        val SIGNED_IN_NAME = stringPreferencesKey("signed_in_name")
        val TMDB_KEY = stringPreferencesKey("tmdb_key")
        val PLAYER_ENGINE = stringPreferencesKey("player_engine")
        val PREFERRED_QUALITY = stringPreferencesKey("preferred_quality")
        val CACHE_SIZE_MB = intPreferencesKey("cache_size_mb")
        val TRANSCODER_PROXY_URL = stringPreferencesKey("transcoder_proxy_url")
        val CHANGES_TOKEN = stringPreferencesKey("changes_page_token")
        val LAST_CLOUD_SYNC_MS = longPreferencesKey("last_cloud_sync_ms")
        val SUBTITLE_FONT_SCALE = floatPreferencesKey("subtitle_font_scale")
        val AUTO_SYNC_APPDATA = booleanPreferencesKey("auto_sync_appdata")
        val PREFER_HARDWARE_DECODING = booleanPreferencesKey("prefer_hardware_decoding")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            signedInEmail = prefs[Keys.SIGNED_IN_EMAIL],
            signedInName = prefs[Keys.SIGNED_IN_NAME],
            tmdbKey = prefs[Keys.TMDB_KEY]?.ifBlank { BuildConfig.TMDB_KEY }
                ?: BuildConfig.TMDB_KEY,
            defaultPlayerEngine = prefs[Keys.PLAYER_ENGINE]
                ?.let { runCatching { PlayerEngineType.valueOf(it) }.getOrNull() }
                ?: PlayerEngineType.MEDIA3_FFMPEG,
            preferredQuality = QualityPreference.fromName(prefs[Keys.PREFERRED_QUALITY]),
            cacheSizeMb = prefs[Keys.CACHE_SIZE_MB] ?: 512,
            transcoderProxyBaseUrl = prefs[Keys.TRANSCODER_PROXY_URL] ?: "",
            driveChangesStartPageToken = prefs[Keys.CHANGES_TOKEN],
            lastCloudSyncMs = prefs[Keys.LAST_CLOUD_SYNC_MS] ?: 0L,
            subtitleFontScale = prefs[Keys.SUBTITLE_FONT_SCALE] ?: 1.0f,
            autoSyncAppData = prefs[Keys.AUTO_SYNC_APPDATA] ?: true,
            preferHardwareDecoding = prefs[Keys.PREFER_HARDWARE_DECODING] ?: true
        )
    }

    suspend fun getSnapshot(): UserPreferences = preferencesFlow.first()

    suspend fun setAccount(email: String?, name: String?) {
        context.dataStore.edit {
            if (email != null) it[Keys.SIGNED_IN_EMAIL] = email else it.remove(Keys.SIGNED_IN_EMAIL)
            if (name != null) it[Keys.SIGNED_IN_NAME] = name else it.remove(Keys.SIGNED_IN_NAME)
        }
    }

    suspend fun setTmdbKey(key: String) {
        context.dataStore.edit { it[Keys.TMDB_KEY] = key.trim() }
    }

    suspend fun setPlayerEngine(engine: PlayerEngineType) {
        context.dataStore.edit { it[Keys.PLAYER_ENGINE] = engine.name }
    }

    suspend fun setPreferredQuality(quality: QualityPreference) {
        context.dataStore.edit { it[Keys.PREFERRED_QUALITY] = quality.name }
    }

    suspend fun setCacheSizeMb(sizeMb: Int) {
        context.dataStore.edit { it[Keys.CACHE_SIZE_MB] = sizeMb.coerceIn(128, 2048) }
    }

    suspend fun setTranscoderProxyUrl(url: String) {
        context.dataStore.edit { it[Keys.TRANSCODER_PROXY_URL] = url.trim().trimEnd('/') }
    }

    suspend fun setChangesStartPageToken(token: String?) {
        context.dataStore.edit {
            if (token != null) it[Keys.CHANGES_TOKEN] = token else it.remove(Keys.CHANGES_TOKEN)
        }
    }

    suspend fun setLastCloudSyncMs(ts: Long) {
        context.dataStore.edit { it[Keys.LAST_CLOUD_SYNC_MS] = ts }
    }

    suspend fun setSubtitleFontScale(scale: Float) {
        context.dataStore.edit { it[Keys.SUBTITLE_FONT_SCALE] = scale.coerceIn(0.6f, 2.0f) }
    }

    suspend fun setAutoSyncAppData(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SYNC_APPDATA] = enabled }
    }

    suspend fun setPreferHardwareDecoding(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PREFER_HARDWARE_DECODING] = enabled }
    }
}
