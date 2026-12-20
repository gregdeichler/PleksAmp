package com.amptv.plex.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

private val Context.ampDataStore by preferencesDataStore(name = "amptv_prefs")
private val Context.ampCursorDataStore by preferencesDataStore(name = "amptv_cursor")

data class PlaybackCursor(
    val queueIndex: Int = 0,
    val positionMs: Long = 0L,
    val djMode: DjMode = DjMode.OFF,
)

enum class VisualizerMode(val label: String) {
    VINYL("Reference Turntable"),
    HALO("Harmonic Halo"),
    VU_METERS("Mastering VU"),
    SPECTRUM("Studio RTA"),
    AURORA("Silk Aurora"),
    WAVEFORM("Stereo Scope"),
    OFF("Gallery");

    val needsFullSpectrum: Boolean
        get() = this == HALO || this == VU_METERS || this == SPECTRUM || this == AURORA || this == WAVEFORM

    fun next(): VisualizerMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromStoredName(raw: String?): VisualizerMode {
            if (raw.isNullOrBlank()) return VINYL
            return entries.firstOrNull { it.name == raw } ?: VINYL
        }
    }
}

enum class VuMeterTheme(val label: String) {
    ALBUM_ADAPTIVE("Album Glass"),
    MCINTOSH_CYAN("McIntosh Blue"),
    NAGRA_TUNGSTEN("Nagra Tungsten");

    fun next(): VuMeterTheme = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromStoredName(raw: String?): VuMeterTheme =
            entries.firstOrNull { it.name == raw } ?: ALBUM_ADAPTIVE
    }
}

enum class CinemaTimeoutOption(val delayMs: Long, val label: String) {
    SEC_30(30_000L, "30s"),
    MIN_1(60_000L, "1m"),
    MIN_2(120_000L, "2m"),
    MIN_5(300_000L, "5m"),
    OFF(0L, "Off");

    fun next(): CinemaTimeoutOption = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromDelayMs(delayMs: Long): CinemaTimeoutOption =
            entries.firstOrNull { it.delayMs == delayMs } ?: MIN_1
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

enum class EqPreset(
    val label: String,
    val bandsDb: List<Float>,
    val lateNightDrc: Boolean = false,
) {
    FLAT("Reference Flat", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
    LATE_NIGHT("Late Night DRC", listOf(-4f, -2f, 0f, 1.5f, 2.5f, 2.5f, 1.5f, 0f, -1f, -2f), lateNightDrc = true),
    WARM_VINYL("Warm Vinyl", listOf(2.5f, 3f, 2f, 0.5f, -0.5f, -0.5f, 0f, -0.5f, -1.5f, -2.5f)),
    ACOUSTIC("Acoustic / Vocal", listOf(-1.5f, -0.5f, 0.5f, 1.5f, 2f, 2.5f, 2f, 1.5f, 1f, 0f)),
    BASS_LIFT("Living Room Bass", listOf(4f, 3.5f, 2f, 0.5f, 0f, 0f, 0.5f, 1f, 1.5f, 1.5f)),
    CUSTOM("Custom 10-Band", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
}

enum class CrossfadeOption(val seconds: Int, val label: String) {
    OFF(0, "Off (Gapless)"),
    AUTO_RAMP(-1, "Auto Ramp"),
    SEC_2(2, "2s"),
    SEC_4(4, "4s"),
    SEC_6(6, "6s"),
    SEC_8(8, "8s"),
    SEC_12(12, "12s");

    fun next(): CrossfadeOption = when (this) {
        OFF -> AUTO_RAMP
        AUTO_RAMP -> SEC_2
        SEC_2 -> SEC_4
        SEC_4 -> SEC_6
        SEC_6 -> SEC_8
        SEC_8 -> SEC_12
        SEC_12 -> OFF
    }

    companion object {
        fun fromSeconds(seconds: Int): CrossfadeOption =
            entries.firstOrNull { it.seconds == seconds } ?: AUTO_RAMP
    }
}

enum class AudioOutputMode(val label: String, val shortLabel: String) {
    PCM_DIRECT("PCM (Direct / DSP)", "PCM"),
    DOLBY_BITSTREAM("Dolby Digital AC-3 (No PCM)", "Dolby (No PCM)"),
    HW_OFFLOAD("Hardware Offload (No Mixer)", "HW Offload");

    fun next(): AudioOutputMode = when (this) {
        PCM_DIRECT -> DOLBY_BITSTREAM
        DOLBY_BITSTREAM -> HW_OFFLOAD
        HW_OFFLOAD -> PCM_DIRECT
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
    val vuMeterTheme: VuMeterTheme = VuMeterTheme.ALBUM_ADAPTIVE,
    val cinemaTimeout: CinemaTimeoutOption = CinemaTimeoutOption.MIN_1,
    val cinemaLyricsEnabled: Boolean = true,
    val pureDirectEnabled: Boolean = true,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val customEqBandsDb: List<Float> = List(10) { 0f },
    val savedQueueIndex: Int = 0,
    val savedQueuePositionMs: Long = 0L,
    val savedDjMode: DjMode = DjMode.OFF,
    // v3.2.0 DSP & Playback
    val replayGainPreampDb: Float = 0f,
    val stereoBalance: Float = 0f,
    val monoDownmixEnabled: Boolean = false,
    val crossfadeOption: CrossfadeOption = CrossfadeOption.OFF,
    val playbackSpeed: Float = 1.0f,
    val audioOutputMode: AudioOutputMode = AudioOutputMode.PCM_DIRECT,
    // v3.2.0 LAN, Companion & Multi-Box Sync (OFF by default)
    val lanServerEnabled: Boolean = false,
    val plexCompanionEnabled: Boolean = false,
    val partyJukeboxEnabled: Boolean = false,
    val partyPin: String = "4821",
    val lanDeviceName: String = "PleksAmp TV",
    val syncAvrOffsetMs: Int = 0,
    // v3.2.0 Scrobbling
    val listenBrainzEnabled: Boolean = false,
    val listenBrainzToken: String = "",
    val listenBrainzUsername: String = "",
    val lastFmEnabled: Boolean = false,
    val lastFmApiKey: String = "",
    val lastFmApiSecret: String = "",
    val lastFmSessionKey: String = "",
    val lastFmUsername: String = "",
    // v3.2.0 GitHub Auto-Updater
    val lastUpdateCheckMs: Long = 0L,
    val dismissedUpdateVersion: String = "",
    val updateCheckOnLaunch: Boolean = true,
) {
    val isConfigured: Boolean
        get() = !serverUrl.isNullOrBlank() && !serverToken.isNullOrBlank() && !musicSectionId.isNullOrBlank()

    val activeEqBandsDb: List<Float>
        get() = if (eqPreset == EqPreset.CUSTOM) customEqBandsDb else eqPreset.bandsDb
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
        val VU_METER_THEME = stringPreferencesKey("vu_meter_theme")
        val CINEMA_TIMEOUT_MS = longPreferencesKey("cinema_timeout_ms")
        val CINEMA_LYRICS_ENABLED = booleanPreferencesKey("cinema_lyrics_enabled")
        val PURE_DIRECT = booleanPreferencesKey("pure_direct")
        val EQ_PRESET = stringPreferencesKey("eq_preset")
        val CUSTOM_EQ_BANDS = stringPreferencesKey("custom_eq_bands")
        val SAVED_QUEUE_INDEX = intPreferencesKey("saved_queue_index")
        val SAVED_QUEUE_POS_MS = longPreferencesKey("saved_queue_pos_ms")
        val SAVED_DJ_MODE = stringPreferencesKey("saved_dj_mode")

        // v3.2.0
        val RG_PREAMP_DB = floatPreferencesKey("rg_preamp_db")
        val STEREO_BALANCE = floatPreferencesKey("stereo_balance")
        val MONO_DOWNMIX = booleanPreferencesKey("mono_downmix")
        val CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val AUDIO_OUTPUT_MODE = stringPreferencesKey("audio_output_mode")
        val LAN_SERVER_ENABLED = booleanPreferencesKey("lan_server_enabled")
        val PLEX_COMPANION_ENABLED = booleanPreferencesKey("plex_companion_enabled")
        val PARTY_JUKEBOX_ENABLED = booleanPreferencesKey("party_jukebox_enabled")
        val PARTY_PIN = stringPreferencesKey("party_pin")
        val LAN_DEVICE_NAME = stringPreferencesKey("lan_device_name")
        val SYNC_AVR_OFFSET_MS = intPreferencesKey("sync_avr_offset_ms")
        val LB_ENABLED = booleanPreferencesKey("listenbrainz_enabled")
        val LB_TOKEN = stringPreferencesKey("listenbrainz_token")
        val LB_USER = stringPreferencesKey("listenbrainz_user")
        val LFM_ENABLED = booleanPreferencesKey("lastfm_enabled")
        val LFM_API_KEY = stringPreferencesKey("lastfm_api_key")
        val LFM_API_SECRET = stringPreferencesKey("lastfm_api_secret")
        val LFM_SESSION_KEY = stringPreferencesKey("lastfm_session_key")
        val LFM_USER = stringPreferencesKey("lastfm_user")
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
        val DISMISSED_UPDATE_VERSION = stringPreferencesKey("dismissed_update_version")
        val UPDATE_CHECK_ON_LAUNCH = booleanPreferencesKey("update_check_on_launch")
    }

    val sessionFlow: Flow<AmpSession> = context.ampDataStore.data.map { prefs ->
        val viz = VisualizerMode.fromStoredName(prefs[Keys.VISUALIZER_MODE])
        val vuTheme = VuMeterTheme.fromStoredName(prefs[Keys.VU_METER_THEME])
        val cinemaTimeout = prefs[Keys.CINEMA_TIMEOUT_MS]?.let { CinemaTimeoutOption.fromDelayMs(it) }
            ?: if (prefs[Keys.AMBIENT_MODE] ?: true) CinemaTimeoutOption.MIN_1 else CinemaTimeoutOption.OFF
        val cinemaLyrics = prefs[Keys.CINEMA_LYRICS_ENABLED] ?: true
        val preset = prefs[Keys.EQ_PRESET]?.let { runCatching { EqPreset.valueOf(it) }.getOrNull() }
            ?: EqPreset.FLAT
        val customBands = prefs[Keys.CUSTOM_EQ_BANDS]
            ?.split(",")
            ?.mapNotNull { it.toFloatOrNull()?.coerceIn(-12f, 12f) }
            ?.takeIf { it.size == 10 }
            ?: List(10) { 0f }
        val legacySweetFades = prefs[Keys.SWEET_FADES] ?: false
        val crossfadeOpt = prefs[Keys.CROSSFADE_SECONDS]?.let { CrossfadeOption.fromSeconds(it) }
            ?: if (legacySweetFades) CrossfadeOption.AUTO_RAMP else CrossfadeOption.OFF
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
            loudnessLevelingEnabled = prefs[Keys.LOUDNESS_LEVELING] ?: false,
            sweetFadesEnabled = crossfadeOpt != CrossfadeOption.OFF,
            ambientModeEnabled = cinemaTimeout != CinemaTimeoutOption.OFF,
            visualizerMode = viz,
            vuMeterTheme = vuTheme,
            cinemaTimeout = cinemaTimeout,
            cinemaLyricsEnabled = cinemaLyrics,
            pureDirectEnabled = prefs[Keys.PURE_DIRECT] ?: true,
            eqPreset = preset,
            customEqBandsDb = customBands,
            // Cursor lives in isolated ampCursorDataStore so periodic saves never trigger sessionFlow storms
            savedQueueIndex = 0,
            savedQueuePositionMs = 0L,
            savedDjMode = DjMode.OFF,
            replayGainPreampDb = (prefs[Keys.RG_PREAMP_DB] ?: 0f).coerceIn(-6f, 6f),
            stereoBalance = (prefs[Keys.STEREO_BALANCE] ?: 0f).coerceIn(-1f, 1f),
            monoDownmixEnabled = prefs[Keys.MONO_DOWNMIX] ?: false,
            crossfadeOption = crossfadeOpt,
            playbackSpeed = (prefs[Keys.PLAYBACK_SPEED] ?: 1.0f).coerceIn(0.5f, 2.0f),
            audioOutputMode = prefs[Keys.AUDIO_OUTPUT_MODE]?.let { runCatching { AudioOutputMode.valueOf(it) }.getOrNull() }
                ?: AudioOutputMode.PCM_DIRECT,
            lanServerEnabled = prefs[Keys.LAN_SERVER_ENABLED] ?: false,
            plexCompanionEnabled = prefs[Keys.PLEX_COMPANION_ENABLED] ?: false,
            partyJukeboxEnabled = prefs[Keys.PARTY_JUKEBOX_ENABLED] ?: false,
            partyPin = prefs[Keys.PARTY_PIN]?.takeIf { it.length == 4 } ?: "4821",
            lanDeviceName = prefs[Keys.LAN_DEVICE_NAME]?.ifBlank { "PleksAmp TV" } ?: "PleksAmp TV",
            syncAvrOffsetMs = (prefs[Keys.SYNC_AVR_OFFSET_MS] ?: 0).coerceIn(-300, 300),
            listenBrainzEnabled = prefs[Keys.LB_ENABLED] ?: false,
            listenBrainzToken = prefs[Keys.LB_TOKEN] ?: "",
            listenBrainzUsername = prefs[Keys.LB_USER] ?: "",
            lastFmEnabled = prefs[Keys.LFM_ENABLED] ?: false,
            lastFmApiKey = prefs[Keys.LFM_API_KEY] ?: "",
            lastFmApiSecret = prefs[Keys.LFM_API_SECRET] ?: "",
            lastFmSessionKey = prefs[Keys.LFM_SESSION_KEY] ?: "",
            lastFmUsername = prefs[Keys.LFM_USER] ?: "",
            lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK_MS] ?: 0L,
            dismissedUpdateVersion = prefs[Keys.DISMISSED_UPDATE_VERSION] ?: "",
            updateCheckOnLaunch = prefs[Keys.UPDATE_CHECK_ON_LAUNCH] ?: true,
        )
    }.distinctUntilChanged()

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
        val opt = if (enabled) CrossfadeOption.AUTO_RAMP else CrossfadeOption.OFF
        setCrossfadeOption(opt)
    }

    suspend fun setCrossfadeOption(option: CrossfadeOption) {
        context.ampDataStore.edit {
            it[Keys.CROSSFADE_SECONDS] = option.seconds
            it[Keys.SWEET_FADES] = option != CrossfadeOption.OFF
        }
    }

    suspend fun setReplayGainPreampDb(db: Float) {
        context.ampDataStore.edit { it[Keys.RG_PREAMP_DB] = db.coerceIn(-6f, 6f) }
    }

    suspend fun setStereoBalance(balance: Float) {
        context.ampDataStore.edit { it[Keys.STEREO_BALANCE] = balance.coerceIn(-1f, 1f) }
    }

    suspend fun setMonoDownmix(enabled: Boolean) {
        context.ampDataStore.edit { it[Keys.MONO_DOWNMIX] = enabled }
    }

    suspend fun setPlaybackSpeed(speed: Float) {
        context.ampDataStore.edit { it[Keys.PLAYBACK_SPEED] = speed.coerceIn(0.5f, 2.0f) }
    }

    suspend fun setAudioOutputMode(mode: AudioOutputMode) {
        context.ampDataStore.edit { it[Keys.AUDIO_OUTPUT_MODE] = mode.name }
    }

    suspend fun setAmbientMode(enabled: Boolean) {
        val next = if (enabled) CinemaTimeoutOption.MIN_1 else CinemaTimeoutOption.OFF
        context.ampDataStore.edit {
            it[Keys.AMBIENT_MODE] = enabled
            it[Keys.CINEMA_TIMEOUT_MS] = next.delayMs
        }
    }

    suspend fun setCinemaTimeout(option: CinemaTimeoutOption) {
        context.ampDataStore.edit {
            it[Keys.CINEMA_TIMEOUT_MS] = option.delayMs
            it[Keys.AMBIENT_MODE] = option != CinemaTimeoutOption.OFF
        }
    }

    suspend fun setCinemaLyricsEnabled(enabled: Boolean) {
        context.ampDataStore.edit { it[Keys.CINEMA_LYRICS_ENABLED] = enabled }
    }

    suspend fun setVisualizerMode(mode: VisualizerMode) {
        context.ampDataStore.edit { it[Keys.VISUALIZER_MODE] = mode.name }
    }

    suspend fun setVuMeterTheme(theme: VuMeterTheme) {
        context.ampDataStore.edit { it[Keys.VU_METER_THEME] = theme.name }
    }

    suspend fun setPureDirect(enabled: Boolean) {
        context.ampDataStore.edit { it[Keys.PURE_DIRECT] = enabled }
    }

    suspend fun setEqPreset(preset: EqPreset) {
        context.ampDataStore.edit { it[Keys.EQ_PRESET] = preset.name }
    }

    suspend fun setCustomEqBands(bandsDb: List<Float>) {
        if (bandsDb.size != 10) return
        val serialized = bandsDb.joinToString(",") { String.format(Locale.US, "%.1f", it.coerceIn(-12f, 12f)) }
        context.ampDataStore.edit {
            it[Keys.CUSTOM_EQ_BANDS] = serialized
            it[Keys.EQ_PRESET] = EqPreset.CUSTOM.name
        }
    }

    suspend fun setLanServerEnabled(enabled: Boolean) {
        context.ampDataStore.edit {
            it[Keys.LAN_SERVER_ENABLED] = enabled
            if (it[Keys.PARTY_PIN].isNullOrBlank()) {
                it[Keys.PARTY_PIN] = "%04d".format(Random.nextInt(1000, 10000))
            }
        }
    }

    suspend fun setPlexCompanionEnabled(enabled: Boolean) {
        context.ampDataStore.edit { it[Keys.PLEX_COMPANION_ENABLED] = enabled }
    }

    suspend fun setPartyJukeboxEnabled(enabled: Boolean) {
        context.ampDataStore.edit { it[Keys.PARTY_JUKEBOX_ENABLED] = enabled }
    }

    suspend fun rotatePartyPin(): String {
        val nextPin = "%04d".format(Random.nextInt(1000, 10000))
        context.ampDataStore.edit { it[Keys.PARTY_PIN] = nextPin }
        return nextPin
    }

    suspend fun setLanDeviceName(name: String) {
        val cleaned = name.trim().ifBlank { "PleksAmp TV" }
        context.ampDataStore.edit { it[Keys.LAN_DEVICE_NAME] = cleaned }
    }

    suspend fun setSyncAvrOffsetMs(offsetMs: Int) {
        context.ampDataStore.edit { it[Keys.SYNC_AVR_OFFSET_MS] = offsetMs.coerceIn(-300, 300) }
    }

    suspend fun saveListenBrainzConfig(enabled: Boolean, token: String, username: String = "") {
        context.ampDataStore.edit {
            it[Keys.LB_ENABLED] = enabled
            it[Keys.LB_TOKEN] = token.trim()
            if (username.isNotBlank()) it[Keys.LB_USER] = username.trim()
        }
    }

    suspend fun saveLastFmConfig(
        enabled: Boolean,
        apiKey: String = "",
        apiSecret: String = "",
        sessionKey: String = "",
        username: String = "",
    ) {
        context.ampDataStore.edit {
            it[Keys.LFM_ENABLED] = enabled
            if (apiKey.isNotBlank()) it[Keys.LFM_API_KEY] = apiKey.trim()
            if (apiSecret.isNotBlank()) it[Keys.LFM_API_SECRET] = apiSecret.trim()
            if (sessionKey.isNotBlank()) it[Keys.LFM_SESSION_KEY] = sessionKey.trim()
            if (username.isNotBlank()) it[Keys.LFM_USER] = username.trim()
        }
    }

    suspend fun clearLastFmSession() {
        context.ampDataStore.edit {
            it[Keys.LFM_ENABLED] = false
            it.remove(Keys.LFM_SESSION_KEY)
            it.remove(Keys.LFM_USER)
        }
    }

    suspend fun clearListenBrainzSession() {
        context.ampDataStore.edit {
            it[Keys.LB_ENABLED] = false
            it.remove(Keys.LB_TOKEN)
            it.remove(Keys.LB_USER)
        }
    }

    suspend fun setLastUpdateCheckMs(ms: Long) {
        context.ampDataStore.edit { it[Keys.LAST_UPDATE_CHECK_MS] = ms }
    }

    suspend fun setDismissedUpdateVersion(version: String) {
        context.ampDataStore.edit { it[Keys.DISMISSED_UPDATE_VERSION] = version }
    }

    suspend fun setUpdateCheckOnLaunch(enabled: Boolean) {
        context.ampDataStore.edit { it[Keys.UPDATE_CHECK_ON_LAUNCH] = enabled }
    }

    suspend fun savePlaybackCursor(index: Int, positionMs: Long, djMode: DjMode) {
        context.ampCursorDataStore.edit {
            it[Keys.SAVED_QUEUE_INDEX] = index.coerceAtLeast(0)
            it[Keys.SAVED_QUEUE_POS_MS] = positionMs.coerceAtLeast(0L)
            it[Keys.SAVED_DJ_MODE] = djMode.name
        }
    }

    suspend fun readPlaybackCursor(): PlaybackCursor {
        val cursorPrefs = context.ampCursorDataStore.data.first()
        if (cursorPrefs.contains(Keys.SAVED_QUEUE_INDEX) || cursorPrefs.contains(Keys.SAVED_QUEUE_POS_MS)) {
            return PlaybackCursor(
                queueIndex = cursorPrefs[Keys.SAVED_QUEUE_INDEX] ?: 0,
                positionMs = cursorPrefs[Keys.SAVED_QUEUE_POS_MS] ?: 0L,
                djMode = cursorPrefs[Keys.SAVED_DJ_MODE]?.let { runCatching { DjMode.valueOf(it) }.getOrNull() } ?: DjMode.OFF,
            )
        }
        // Seamless fallback to legacy prefs stored inside amptv_prefs
        val legacyPrefs = context.ampDataStore.data.first()
        return PlaybackCursor(
            queueIndex = legacyPrefs[Keys.SAVED_QUEUE_INDEX] ?: 0,
            positionMs = legacyPrefs[Keys.SAVED_QUEUE_POS_MS] ?: 0L,
            djMode = legacyPrefs[Keys.SAVED_DJ_MODE]?.let { runCatching { DjMode.valueOf(it) }.getOrNull() } ?: DjMode.OFF,
        )
    }

    suspend fun clearPlaybackCursor() {
        context.ampCursorDataStore.edit {
            it.remove(Keys.SAVED_QUEUE_INDEX)
            it.remove(Keys.SAVED_QUEUE_POS_MS)
            it.remove(Keys.SAVED_DJ_MODE)
        }
        context.ampDataStore.edit {
            it.remove(Keys.SAVED_QUEUE_INDEX)
            it.remove(Keys.SAVED_QUEUE_POS_MS)
            it.remove(Keys.SAVED_DJ_MODE)
        }
    }

    suspend fun signOut() {
        context.ampDataStore.edit {
            // Preserve local audio DSP, LAN, Scrobbling, and Updater settings across Plex sign-out
            it.remove(Keys.AUTH_TOKEN)
            it.remove(Keys.USER_NAME)
            it.remove(Keys.USER_THUMB)
            it.remove(Keys.SERVER_URL)
            it.remove(Keys.SERVER_TOKEN)
            it.remove(Keys.SERVER_NAME)
            it.remove(Keys.MACHINE_ID)
            it.remove(Keys.MUSIC_SECTION_ID)
            it.remove(Keys.MUSIC_SECTION_TITLE)
            it.remove(Keys.IS_LOCAL)
            it.remove(Keys.SAVED_QUEUE_INDEX)
            it.remove(Keys.SAVED_QUEUE_POS_MS)
            it.remove(Keys.SAVED_DJ_MODE)
        }
    }
}
