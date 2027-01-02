package app.exmusic.exilonium.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.exmusic.exilonium.BuildConfig
import app.exmusic.exilonium.importer.ImportedSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val spotifyRandom = SecureRandom()

private fun randomSpotifyToken(bytes: Int): String = Base64.encodeToString(
    ByteArray(bytes).also(spotifyRandom::nextBytes),
    Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
)

private fun encodeSpotifyFormValue(value: String): String =
    URLEncoder.encode(value, Charsets.UTF_8.name())

private object SpotifySessionStorage {
    private const val PREFS = "spotify_access_v1"
    private const val BLOB = "encrypted_state"
    private const val KEY_ALIAS = "exmusic_spotify_aes_gcm"
    private const val CIPHER = "AES/GCM/NoPadding"

    fun clear(context: Context) {
        check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()) {
            "Could not disconnect the Spotify account on this device."
        }
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(KEY_ALIAS)
        }
    }

    fun read(context: Context): JSONObject = runCatching {
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(BLOB, null)
            ?: return@runCatching JSONObject()
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        require(bytes.size > 12)
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
    }.getOrDefault(JSONObject())

    fun write(context: Context, state: JSONObject) {
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.iv + cipher.doFinal(state.toString().toByteArray(Charsets.UTF_8))
        check(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(BLOB, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .commit()
        ) { "Could not save the Spotify session on this device." }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
            generateKey()
        }
    }
}

private object SpotifyHttp {
    fun get(address: String, token: String): String {
        require(address.startsWith("https://api.spotify.com/v1/")) { "Unexpected Spotify API address." }
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Accept", "application/json")
        return readResponse(connection)
    }

    fun postForm(address: String, values: Map<String, String>): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        val body = values.entries.joinToString("&") { (key, value) ->
            "${encodeSpotifyFormValue(key)}=${encodeSpotifyFormValue(value)}"
        }
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        return readResponse(connection)
    }

    private fun readResponse(connection: HttpURLConnection): String = try {
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        require(code in 200..299) {
            val message = runCatching { JSONObject(body).optString("error_description") }
                .getOrDefault("")
            "Spotify returned HTTP $code${message.takeIf(String::isNotBlank)?.let { ": $it" }.orEmpty()}"
        }
        body
    } finally {
        connection.disconnect()
    }
}

/** Spotify playlist metadata access using the native-app Authorization Code + PKCE flow. */
object SpotifyPlaylistAccess {
    private const val REDIRECT_URI = "exmusic://spotify-callback"
    private const val AUTH_URL = "https://accounts.spotify.com/authorize"
    private const val TOKEN_URL = "https://accounts.spotify.com/api/token"
    private const val API_URL = "https://api.spotify.com/v1"
    private const val MAX_TRACKS = 5_000
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected

    data class Playlist(val name: String, val songs: List<ImportedSong>)

    val isConfigured: Boolean
        get() = BuildConfig.SPOTIFY_CLIENT_ID.isNotBlank()

    fun refresh(context: Context) {
        _connected.value = SpotifySessionStorage.read(context).optString("refreshToken").isNotBlank()
    }

    fun beginAuthorization(context: Context) {
        check(isConfigured) { "Spotify Client ID has not been configured for this app." }
        val verifier = randomSpotifyToken(64)
        val state = randomSpotifyToken(32)
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val saved = SpotifySessionStorage.read(context).apply {
            put("pendingVerifier", verifier)
            put("pendingState", state)
            put("pendingAt", System.currentTimeMillis())
        }
        SpotifySessionStorage.write(context, saved)

        val uri = Uri.parse(AUTH_URL).buildUpon()
            .appendQueryParameter("client_id", BuildConfig.SPOTIFY_CLIENT_ID)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("state", state)
            .appendQueryParameter("scope", "playlist-read-private playlist-read-collaborative")
            .build()
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    suspend fun finishAuthorization(context: Context, callback: Uri): String = withContext(Dispatchers.IO) {
        require(callback.scheme == "exmusic" && callback.host == "spotify-callback") {
            "This Spotify sign-in callback does not belong to eXMusic."
        }
        callback.getQueryParameter("error")?.let { error("Spotify sign-in was not completed: $it") }
        val code = callback.getQueryParameter("code")?.takeIf(String::isNotBlank)
            ?: error("Spotify did not return an authorization code.")
        val returnedState = callback.getQueryParameter("state")
            ?: error("Spotify did not return an authorization state.")
        val saved = SpotifySessionStorage.read(context)
        val expectedState = saved.optString("pendingState")
        val verifier = saved.optString("pendingVerifier")
        val startedAt = saved.optLong("pendingAt", 0L)
        require(expectedState.isNotBlank() && returnedState == expectedState) {
            "The Spotify sign-in state did not match. Please try again."
        }
        require(verifier.isNotBlank() && System.currentTimeMillis() - startedAt < 10 * 60_000L) {
            "The Spotify sign-in request expired. Please try again."
        }

        val response = SpotifyHttp.postForm(
            TOKEN_URL,
            mapOf(
                "client_id" to BuildConfig.SPOTIFY_CLIENT_ID,
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to REDIRECT_URI,
                "code_verifier" to verifier
            )
        )
        saved.remove("pendingState")
        saved.remove("pendingVerifier")
        saved.remove("pendingAt")
        val token = JSONObject(response)
        saved.put("accessToken", token.getString("access_token"))
        token.optString("refresh_token").takeIf(String::isNotBlank)?.let { saved.put("refreshToken", it) }
        saved.put("expiresAt", System.currentTimeMillis() + token.optLong("expires_in", 3600L) * 1000L)
        SpotifySessionStorage.write(context, saved)
        _connected.value = true
        "Spotify account connected."
    }

    fun disconnect(context: Context) {
        SpotifySessionStorage.clear(context)
        _connected.value = false
    }

    suspend fun fetchPlaylist(context: Context, sharedUrl: String): Playlist = withContext(Dispatchers.IO) {
        val playlistId = Regex("(?:open\\.spotify\\.com/playlist/|spotify:playlist:)([A-Za-z0-9]{22})")
            .find(sharedUrl.trim())?.groupValues?.get(1)
            ?: error("Paste a Spotify playlist link, not a track or album link.")
        val token = validAccessToken(context)
        val details = JSONObject(SpotifyHttp.get("$API_URL/playlists/$playlistId?fields=name", token))
        val name = details.optString("name").ifBlank { "Spotify playlist" }
        val songs = fetchPlaylistTracks(playlistId, token)
        require(songs.isNotEmpty()) { "No playable track metadata was found in that Spotify playlist." }
        Playlist(name, songs)
    }

    private fun fetchPlaylistTracks(playlistId: String, token: String): List<ImportedSong> {
        val songs = ArrayList<ImportedSong>()
        var offset = 0
        var hasMore = true
        while (songs.size < MAX_TRACKS && hasMore) {
            val page = JSONObject(
                SpotifyHttp.get("$API_URL/playlists/$playlistId/items?limit=100&offset=$offset", token)
            )
            val items = page.optJSONArray("items")
            if (items == null || items.length() == 0) {
                hasMore = false
            } else {
                appendPlaylistItems(items, songs)
                offset += items.length()
                hasMore = offset < page.optInt("total", offset)
            }
        }
        return songs
    }

    private fun appendPlaylistItems(items: org.json.JSONArray, songs: MutableList<ImportedSong>) {
        for (index in 0 until items.length()) {
            if (songs.size < MAX_TRACKS) {
                val wrapper = items.optJSONObject(index)
                val track = wrapper?.optJSONObject("item") ?: wrapper?.optJSONObject("track")
                val song = track?.let(::parsePlaylistTrack)
                if (song != null) songs += song
            }
        }
    }

    private fun parsePlaylistTrack(track: JSONObject): ImportedSong? {
        if (track.optString("type") != "track" && track.optString("name").isBlank()) return null
        val title = track.optString("name").trim()
        val artists = track.optJSONArray("artists") ?: return null
        val artistNames = (0 until artists.length()).mapNotNull { index ->
            artists.optJSONObject(index)?.optString("name")?.takeIf(String::isNotBlank)
        }
        if (title.isBlank() || artistNames.isEmpty()) return null
        val album = track.optJSONObject("album")?.optString("name")?.takeIf(String::isNotBlank)
        val duration = track.optLong("duration_ms", 0L).takeIf { it > 0L }?.let { it.milliseconds }
        return ImportedSong(title, artistNames.joinToString(", "), album, duration)
    }

    private suspend fun validAccessToken(context: Context): String {
        val saved = SpotifySessionStorage.read(context)
        val access = saved.optString("accessToken")
        if (access.isNotBlank() && saved.optLong("expiresAt", 0L) > System.currentTimeMillis() + 60_000L) {
            return access
        }
        val refresh = saved.optString("refreshToken")
        require(refresh.isNotBlank()) { "Connect your Spotify account first." }
        val response = JSONObject(
            SpotifyHttp.postForm(
                TOKEN_URL,
                mapOf(
                    "client_id" to BuildConfig.SPOTIFY_CLIENT_ID,
                    "grant_type" to "refresh_token",
                    "refresh_token" to refresh
                )
            )
        )
        saved.put("accessToken", response.getString("access_token"))
        response.optString("refresh_token").takeIf(String::isNotBlank)?.let { saved.put("refreshToken", it) }
        saved.put("expiresAt", System.currentTimeMillis() + response.optLong("expires_in", 3600L) * 1000L)
        SpotifySessionStorage.write(context, saved)
        _connected.value = true
        return saved.getString("accessToken")
    }
}
