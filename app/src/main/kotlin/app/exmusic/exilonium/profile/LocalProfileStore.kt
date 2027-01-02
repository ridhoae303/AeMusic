package app.exmusic.exilonium.profile

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Device-local profile metadata encrypted with an AES-GCM key held by Android Keystore. */
data class LocalProfile(
    val displayName: String = "",
    val username: String = "",
    val avatarPath: String = "",
    val avatarSourcePath: String = "",
    val highDefinitionAvatar: Boolean = true,
    val authProvider: String = "",
    val providerSubject: String = ""
)

object LocalProfileStore {
    private var profileState by mutableStateOf(LocalProfile())
    val currentProfile: LocalProfile get() = profileState
    private const val PREFS = "local_profile_v1"
    private const val PAYLOAD = "encrypted_payload"
    private const val KEY_ALIAS = "aemusic_local_profile_aes_gcm"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    @Synchronized
    fun load(context: Context): LocalProfile {
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(PAYLOAD, null) ?: return profileState.also { profileState = it }
        val loaded = runCatching {
            val blob = Base64.decode(encoded, Base64.NO_WRAP)
            require(blob.size > 12)
            val iv = blob.copyOfRange(0, 12)
            val ciphertext = blob.copyOfRange(12, blob.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            val json = JSONObject(String(cipher.doFinal(ciphertext), Charsets.UTF_8))
            LocalProfile(
                displayName = json.optString("displayName"),
                username = json.optString("username"),
                avatarPath = json.optString("avatarPath"),
                avatarSourcePath = json.optString("avatarSourcePath"),
                highDefinitionAvatar = json.optBoolean("highDefinitionAvatar", true),
                authProvider = json.optString("authProvider"),
                providerSubject = json.optString("providerSubject")
            )
        }.getOrDefault(LocalProfile())
        profileState = loaded
        return loaded
    }

    @Synchronized
    fun save(context: Context, profile: LocalProfile): Boolean = runCatching {
        val json = JSONObject().apply {
            put("displayName", profile.displayName)
            put("username", profile.username)
            put("avatarPath", profile.avatarPath)
            put("avatarSourcePath", profile.avatarSourcePath)
            put("highDefinitionAvatar", profile.highDefinitionAvatar)
            put("authProvider", profile.authProvider)
            put("providerSubject", profile.providerSubject)
        }.toString().toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(json)
        val blob = cipher.iv + encrypted
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(PAYLOAD, Base64.encodeToString(blob, Base64.NO_WRAP))
            .commit()
            .also { if (it) profileState = profile }
    }.getOrDefault(false)

    @Synchronized
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        profileState = LocalProfile()
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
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
