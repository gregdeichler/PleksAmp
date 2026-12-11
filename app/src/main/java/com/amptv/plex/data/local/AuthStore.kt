package com.amptv.plex.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.ampDataStore by preferencesDataStore(name = "amptv_prefs")

enum class VisualizerMode(val label: String) {
    VINYL("Vinyl Stage"),
    VU_METERS("VU Meters"),
    SPECTRUM("Spectrum"),
    WAVEFORM("Soundwave"),
    OFF("Gallery");

    fun next(): VisualizerMode = when (this) {
        VINYL -> VU_METERS
        VU_METERS -> SPECTRUM
        SPECTRUM -> WAVEFORM
        WAVEFORM -> OFF
        OFF -> VINYL
    }
}

enum class DjMode(val label: String, val subtitle: String) {
    OFF("DJ Off", "Play queue as ordered"),
    STRETCH("DJ Stretch", "Weaves sonic bridges between tracks"),
    FREEZE("DJ Freeze", "Endlessly extends this track's sonic vibe"),
    TWOFER("DJ Twofer", "Plays a second gem by each artist");

    fun next(): DjMode = when (this) {
        OFF -> STRETCH
        STRETCH -> FREEZE
        FREEZE -> TWOFER
        TWOFER -> OFF
    }
}

data class AmpSession(
    val clientId: String,
    val authToken: String?,
    val activeUserName: String?,
    val activeUserThumb: String?,
    val serverUrl: String?,
    val serverToken: String?,
    val serverName: String?,
    val machineIdentifier: String?,
    val musicSectionId: String?,
    val musicSectionTitle: String?,
    val isLocalConnection: Boolean,
    val loudnessLevelingEnabled: Boolean,
    val sweetFadesEnabled: Boolean,
    val ambientModeEnabled: Boolean,
    val visualizerMode: VisualizerMode,
) {
    val isConfigured: Boolean
        get() = !serverUrl.isNullOrBlank() && !serverToken.isNullOrBlank() && !musicSectionId.isNullOrBlank()
}

class AuthStore(private val context: Context) {
    private object Keys {
        val CLIENT_ID = stringPreferencesKey("client_id")
        val AUTH_TOKEN = stringPreferencesKey("auth_token")
        val USER_NAME = stringPreferencesKey("user_name")
        val USER_THUMB = stringPreferencesKey("user_thumb")
        val SERVER_URL = stringPreferencesKey("server_url")
        val SERVER_TOKEN = stringPreferencesKey("server_token")
        val SERVER_NAME = stringPreferencesKey("server_name")
        val MACHINE_ID = stringPreferencesKey("machine_id")
        val MUSIC_SECTION_ID = stringPreferencesKey("music_section_id")
        val MUSIC_SECTION_TITLE = stringPreferencesKey("music_section_title")
        val IS_LOCAL = booleanPreferencesKey("is_local_connection")
        val LOUDNESS_LEVELING = booleanPreferencesKey("loudness_leveling")
        val SWEET_FADES = booleanPreferencesKey("sweet_fades")
        val AMBIENT_MODE = booleanPreferencesKey("ambient_mode")
        val VISUALIZER_MODE = stringPreferencesKey("visualizer_mode")
    }

    val sessionFlow: Flow<AmpSession> = context.ampDataStore.data.map { prefs ->
        val viz = prefs[Keys.VISUALIZER_MODE]?.let { runCatching { VisualizerMode.valueOf(it) }.getOrNull() }
            ?: VisualizerMode.VINYL
        AmpSession(
            clientId = prefs[Keys.CLIENT_ID] ?: "",
            authToken = prefs[Keys.AUTH_TOKEN],
            activeUserName = prefs[Keys.USER_NAME],
            activeUserThumb = prefs[Keys.USER_THUMB],
            serverUrl = prefs[Keys.SERVER_URL],
            serverToken = prefs[Keys.SERVER_TOKEN],
            serverName = prefs[Keys.SERVER_NAME],
            machineIdentifier = prefs[Keys.MACHINE_ID],
            musicSectionId = prefs[Keys.MUSIC_SECTION_ID],
            musicSectionTitle = prefs[Keys.MUSIC_SECTION_TITLE],
            isLocalConnection = prefs[Keys.IS_LOCAL] ?: false,
            loudnessLevelingEnabled = prefs[Keys.LOUDNESS_LEVELING] ?: true,
            sweetFadesEnabled = prefs[Keys.SWEET_FADES] ?: true,
            ambientModeEnabled = prefs[Keys.AMBIENT_MODE] ?: true,
            visualizerMode = viz,
        )
    }

    suspend fun ensureClientId(): String {
        val current = context.ampDataStore.data.first()[Keys.CLIENT_ID]
        if (!current.isNullOrBlank()) return current
        val generated = "amptv-${UUID.randomUUID()}"
        context.ampDataStore.edit { it[Keys.CLIENT_ID] = generated }
        return generated
    }

    suspend fun saveAuthToken(token: String, userName: String? = null, userThumb: String? = null) {
        context.ampDataStore.edit {
            it[Keys.AUTH_TOKEN] = token
            if (userName != null) it[Keys.USER_NAME] = userName
            if (userThumb != null) it[Keys.USER_THUMB] = userThumb
        }
    }

    suspend fun saveServerConnection(
        serverUrl: String,
        serverToken: String,
        serverName: String,
        machineIdentifier: String,
        isLocal: Boolean,
    ) {
        context.ampDataStore.edit {
            it[Keys.SERVER_URL] = serverUrl.trimEnd('/')
            it[Keys.SERVER_TOKEN] = serverToken
            it[Keys.SERVER_NAME] = serverName
            it[Keys.MACHINE_ID] = machineIdentifier
            it[Keys.IS_LOCAL] = isLocal
        }
    }

    suspend fun saveMusicSection(sectionId: String, sectionTitle: String) {
        context.ampDataStore.edit {
            it[Keys.MUSIC_SECTION_ID] = sectionId
            it[Keys.MUSIC_SECTION_TITLE] = sectionTitle
        }
    }

    suspend fun setLoudnessLeveling(enabled: Boolean) {
        context.ampDataStore.edit { it[Keys.LOUDNESS_LEVELING] = enabled }
    }

    suspend fun setSweetFades(enabled: Boolean) {
        context.ampDataStore.edit { it[Keys.SWEET_FADES] = enabled }
    }

    suspend fun setAmbientMode(enabled: Boolean) {
        context.ampDataStore.edit { it[Keys.AMBIENT_MODE] = enabled }
    }

    suspend fun setVisualizerMode(mode: VisualizerMode) {
        context.ampDataStore.edit { it[Keys.VISUALIZER_MODE] = mode.name }
    }

    suspend fun signOut() {
        context.ampDataStore.edit {
            val clientId = it[Keys.CLIENT_ID]
            it.clear()
            if (clientId != null) it[Keys.CLIENT_ID] = clientId
        }
    }
}
