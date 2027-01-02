package app.exmusic.exilonium.wrapper

import app.exmusic.exilonium.profile.LocalProfile
import java.security.MessageDigest

/** Stable, non-reversible account scope for device-local Wrapper playback history. */
object WrapperProfileKey {
    fun from(profile: LocalProfile): String? {
        val provider = profile.authProvider.trim().lowercase()
        val subject = profile.providerSubject.trim()
        if (provider.isBlank() || subject.isBlank()) return null

        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$provider:$subject".toByteArray(Charsets.UTF_8))
        return digest.joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }
}
