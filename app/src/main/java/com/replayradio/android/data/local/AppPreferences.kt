package com.replayradio.android.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.replayradio.android.data.model.AppSettings
import com.replayradio.android.data.model.BiliCredentials
import com.replayradio.android.data.model.Playlist
import com.replayradio.android.data.model.ReplayProgram
import com.replayradio.android.data.model.Station
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "replay_radio_prefs")

class AppPreferences(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private object Keys {
        val STATIONS = stringPreferencesKey("stations_json")
        val ACTIVE_STATION_ID = stringPreferencesKey("active_station_id")
        val PLAYLISTS = stringPreferencesKey("playlists_json")
        val SESSDATA = stringPreferencesKey("bili_sessdata")
        val BILI_JCT = stringPreferencesKey("bili_jct")
        val BUVID3 = stringPreferencesKey("bili_buvid3")
        val LOGGED_UID = longPreferencesKey("bili_uid")
        val LOGGED_UNAME = stringPreferencesKey("bili_uname")
        val LOGGED_FACE = stringPreferencesKey("bili_face")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val DEFAULT_MUTED = booleanPreferencesKey("default_muted")
        val PREFERRED_QN = intPreferencesKey("preferred_qn")
    }

    val stationsFlow: Flow<List<Station>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.STATIONS]
        if (raw.isNullOrBlank()) emptyList()
        else runCatching { json.decodeFromString<List<Station>>(raw) }.getOrDefault(emptyList())
    }

    val activeStationIdFlow: Flow<String?> = context.dataStore.data.map { it[Keys.ACTIVE_STATION_ID] }

    val playlistsFlow: Flow<List<Playlist>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.PLAYLISTS]
        if (raw.isNullOrBlank()) emptyList()
        else runCatching { json.decodeFromString<List<Playlist>>(raw) }.getOrDefault(emptyList())
    }

    val credentialsFlow: Flow<BiliCredentials> = context.dataStore.data.map { prefs ->
        BiliCredentials(
            sessdata = prefs[Keys.SESSDATA].orEmpty(),
            biliJct = prefs[Keys.BILI_JCT].orEmpty(),
            buvid3 = prefs[Keys.BUVID3].orEmpty(),
            uid = prefs[Keys.LOGGED_UID] ?: 0L,
            uname = prefs[Keys.LOGGED_UNAME].orEmpty(),
            face = prefs[Keys.LOGGED_FACE].orEmpty()
        )
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            defaultMuted = prefs[Keys.DEFAULT_MUTED] ?: false,
            preferredQn = prefs[Keys.PREFERRED_QN] ?: 80
        )
    }

    suspend fun getCredentials(): BiliCredentials = credentialsFlow.first()

    suspend fun ensureBuvid3(): String {
        val cur = getCredentials().buvid3
        if (cur.isNotBlank()) return cur
        val generated = "${UUID.randomUUID().toString().uppercase()}infoc"
        context.dataStore.edit { it[Keys.BUVID3] = generated }
        return generated
    }

    suspend fun saveCredentials(
        sessdata: String,
        biliJct: String,
        uid: Long = 0L,
        uname: String = "",
        face: String = ""
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SESSDATA] = sessdata
            prefs[Keys.BILI_JCT] = biliJct
            if (uid > 0L) prefs[Keys.LOGGED_UID] = uid
            if (uname.isNotBlank()) prefs[Keys.LOGGED_UNAME] = uname
            if (face.isNotBlank()) prefs[Keys.LOGGED_FACE] = face
        }
    }

    suspend fun clearCredentials() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.SESSDATA)
            prefs.remove(Keys.BILI_JCT)
            prefs.remove(Keys.LOGGED_UID)
            prefs.remove(Keys.LOGGED_UNAME)
            prefs.remove(Keys.LOGGED_FACE)
        }
    }

    suspend fun saveStations(stations: List<Station>) {
        context.dataStore.edit { prefs ->
            prefs[Keys.STATIONS] = json.encodeToString(stations)
        }
    }

    suspend fun setActiveStationId(id: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACTIVE_STATION_ID] = id
        }
    }

    suspend fun savePlaylists(playlists: List<Playlist>) {
        context.dataStore.edit { prefs ->
            prefs[Keys.PLAYLISTS] = json.encodeToString(playlists)
        }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val current = AppSettings(
                darkTheme = prefs[Keys.DARK_THEME] ?: true,
                defaultMuted = prefs[Keys.DEFAULT_MUTED] ?: false,
                preferredQn = prefs[Keys.PREFERRED_QN] ?: 80
            )
            val updated = transform(current)
            prefs[Keys.DARK_THEME] = updated.darkTheme
            prefs[Keys.DEFAULT_MUTED] = updated.defaultMuted
            prefs[Keys.PREFERRED_QN] = updated.preferredQn
        }
    }

    suspend fun saveCachedPrograms(stationId: String, programs: List<ReplayProgram>) {
        val key = stringPreferencesKey("programs_cache_$stationId")
        context.dataStore.edit { prefs ->
            prefs[key] = json.encodeToString(programs)
        }
    }

    suspend fun getCachedPrograms(stationId: String): List<ReplayProgram> {
        val key = stringPreferencesKey("programs_cache_$stationId")
        val raw = context.dataStore.data.first()[key]
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<ReplayProgram>>(raw) }.getOrDefault(emptyList())
    }
}
