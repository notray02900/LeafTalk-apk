package com.leaftalk.app.core.network

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.leaftalk.app.BuildConfig
import com.leaftalk.app.data.models.AppThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.PeerConnection
import java.util.concurrent.TimeUnit

private val Context.leafTalkDataStore by preferencesDataStore(name = "leaftalk_prefs")

data class TurnSettings(
    val turnUrlsCsv: String = "",
    val turnUsername: String = "",
    val turnCredential: String = "",
    val turnEndpointUrl: String = BuildConfig.TURN_CREDENTIALS_ENDPOINT,
    val preferTlsRelay: Boolean = true
) {
    val hasConfiguredTurn: Boolean
        get() = turnUrlsCsv.isNotBlank() && turnUsername.isNotBlank() && turnCredential.isNotBlank() ||
            turnEndpointUrl.isNotBlank()
}

data class LocalAppPreferences(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val hasSeenOnboarding: Boolean = false,
    val turnSettings: TurnSettings = TurnSettings()
)

class TurnConfigStore(private val context: Context) {
    private val appContext = context.applicationContext

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val HAS_SEEN_ONBOARDING = booleanPreferencesKey("has_seen_onboarding")
        val TURN_URLS = stringPreferencesKey("turn_urls_csv")
        val TURN_USERNAME = stringPreferencesKey("turn_username")
        val TURN_CREDENTIAL = stringPreferencesKey("turn_credential")
        val TURN_ENDPOINT = stringPreferencesKey("turn_endpoint_url")
        val PREFER_TLS = booleanPreferencesKey("prefer_tls_relay")
    }

    val preferencesFlow: Flow<LocalAppPreferences> = appContext.leafTalkDataStore.data.map { prefs ->
        LocalAppPreferences(
            themeMode = AppThemeMode.fromRaw(prefs[Keys.THEME_MODE]),
            hasSeenOnboarding = prefs[Keys.HAS_SEEN_ONBOARDING] ?: false,
            turnSettings = TurnSettings(
                turnUrlsCsv = prefs[Keys.TURN_URLS].orEmpty(),
                turnUsername = prefs[Keys.TURN_USERNAME].orEmpty(),
                turnCredential = prefs[Keys.TURN_CREDENTIAL].orEmpty(),
                turnEndpointUrl = prefs[Keys.TURN_ENDPOINT].takeUnless { it.isNullOrBlank() }
                    ?: BuildConfig.TURN_CREDENTIALS_ENDPOINT,
                preferTlsRelay = prefs[Keys.PREFER_TLS] ?: true
            )
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        appContext.leafTalkDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun setOnboardingSeen(seen: Boolean) {
        appContext.leafTalkDataStore.edit { prefs ->
            prefs[Keys.HAS_SEEN_ONBOARDING] = seen
        }
    }

    suspend fun updateTurnSettings(settings: TurnSettings) {
        appContext.leafTalkDataStore.edit { prefs ->
            prefs[Keys.TURN_URLS] = settings.turnUrlsCsv.trim()
            prefs[Keys.TURN_USERNAME] = settings.turnUsername.trim()
            prefs[Keys.TURN_CREDENTIAL] = settings.turnCredential.trim()
            prefs[Keys.TURN_ENDPOINT] = settings.turnEndpointUrl.trim()
            prefs[Keys.PREFER_TLS] = settings.preferTlsRelay
        }
    }

    suspend fun currentTurnSettings(): TurnSettings = preferencesFlow.first().turnSettings
}

class IceServerProvider(
    private val turnConfigStore: TurnConfigStore
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    suspend fun buildIceServers(): IceConfigurationResult = withContext(Dispatchers.IO) {
        val servers = mutableListOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
        )
        val settings = turnConfigStore.currentTurnSettings()
        var turnActive = false
        var endpointNote = ""

        if (settings.turnEndpointUrl.isNotBlank()) {
            try {
                val request = Request.Builder().url(settings.turnEndpointUrl).get().build()
                httpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string().orEmpty()
                        val parsed = parseTurnEndpointResponse(body)
                        if (parsed.isNotEmpty()) {
                            servers.addAll(parsed)
                            turnActive = true
                            endpointNote = "Temporary TURN credentials fetched from endpoint"
                        }
                    } else {
                        endpointNote = "TURN endpoint returned HTTP ${response.code}; using STUN fallback"
                    }
                }
            } catch (e: Exception) {
                endpointNote = "TURN endpoint unreachable (${e.localizedMessage ?: "error"}); using STUN fallback"
            }
        }

        if (!turnActive && settings.turnUrlsCsv.isNotBlank() && settings.turnUsername.isNotBlank() && settings.turnCredential.isNotBlank()) {
            val urls = settings.turnUrlsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val ordered = if (settings.preferTlsRelay) {
                urls.sortedByDescending { it.startsWith("turns:", ignoreCase = true) }
            } else {
                urls
            }
            ordered.forEach { url ->
                servers.add(
                    PeerConnection.IceServer.builder(url)
                        .setUsername(settings.turnUsername)
                        .setPassword(settings.turnCredential)
                        .createIceServer()
                )
                turnActive = true
            }
            if (turnActive) {
                endpointNote = "Configured TURN relay (${ordered.size} URI${if (ordered.size == 1) "" else "s"}) active"
            }
        }

        if (!turnActive && endpointNote.isBlank()) {
            endpointNote = "STUN only — configure TURN UDP/TCP/TLS in Settings for symmetric NAT or restrictive firewalls"
        }

        IceConfigurationResult(
            iceServers = servers,
            hasTurnRelay = turnActive,
            summary = endpointNote
        )
    }

    private fun parseTurnEndpointResponse(jsonBody: String): List<PeerConnection.IceServer> {
        val trimmed = jsonBody.trim()
        if (trimmed.isEmpty()) return emptyList()
        val result = mutableListOf<PeerConnection.IceServer>()

        val array: JSONArray = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> {
                val root = JSONObject(trimmed)
                when {
                    root.has("iceServers") -> root.getJSONArray("iceServers")
                    root.has("urls") -> JSONArray().put(root)
                    else -> JSONArray()
                }
            }
            else -> JSONArray()
        }

        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val username = item.optString("username", "")
            val credential = item.optString("credential", "")
            val urlsList = mutableListOf<String>()
            val urlsObj = item.opt("urls")
            when (urlsObj) {
                is String -> if (urlsObj.isNotBlank()) urlsList.add(urlsObj)
                is JSONArray -> {
                    for (j in 0 until urlsObj.length()) {
                        val u = urlsObj.optString(j)
                        if (u.isNotBlank()) urlsList.add(u)
                    }
                }
            }
            urlsList.forEach { url ->
                val builder = PeerConnection.IceServer.builder(url)
                if (username.isNotBlank()) builder.setUsername(username)
                if (credential.isNotBlank()) builder.setPassword(credential)
                result.add(builder.createIceServer())
            }
        }
        return result
    }
}

data class IceConfigurationResult(
    val iceServers: List<PeerConnection.IceServer>,
    val hasTurnRelay: Boolean,
    val summary: String
)
