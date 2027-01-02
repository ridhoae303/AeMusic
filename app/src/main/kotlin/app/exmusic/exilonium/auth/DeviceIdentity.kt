package app.exmusic.exilonium.auth

/** Identity details returned by a device account provider. */
data class DeviceIdentity(
    val provider: String,
    val subject: String,
    val displayName: String,
    val email: String
)
