package app.exmusic.providers.innertube.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
data class PlayerResponse(
    val playabilityStatus: PlayabilityStatus?,
    val playerConfig: PlayerConfig?,
    val streamingData: StreamingData?,
    val videoDetails: VideoDetails?,
    @Transient
    val context: Context? = null,
    @Transient
    val cpn: String? = null
) {
    @Serializable
    data class PlayabilityStatus(
        val status: String? = null,
        val reason: String? = null,
        val errorScreen: ErrorScreen? = null
    )

    @Serializable
    data class PlayerConfig(
        val audioConfig: AudioConfig?
    ) {
        @Serializable
        data class AudioConfig(
            internal val loudnessDb: Double?,
            internal val perceptualLoudnessDb: Double?
        ) {
            // For music clients only
            val normalizedLoudnessDb: Float?
                get() = (loudnessDb ?: perceptualLoudnessDb?.plus(7))?.plus(7)?.toFloat()
        }
    }

    @Serializable
    data class StreamingData(
        val adaptiveFormats: List<AdaptiveFormat>?,
        val expiresInSeconds: Long?
    ) {
        val highestQualityFormat: AdaptiveFormat?
            get() = selectAudioFormat("auto")

        /** Returns the requested playable audio-only format. */
        fun selectAudioFormat(preference: String, requireDirectUrl: Boolean = false): AdaptiveFormat? {
            val formats = adaptiveFormats
                ?.filter { it.isAudio && (it.url != null || it.signatureCipher != null) }
                ?.filter { !requireDirectUrl || it.url != null }
                .orEmpty()
            if (formats.isEmpty()) return null

            val byBitrate = formats.sortedBy { it.averageBitrate ?: it.bitrate ?: 0L }
            return when (preference) {
                "high" -> byBitrate.last()
                "standard" -> selectStandardAudioFormat(formats, byBitrate)
                "data_saver" -> byBitrate.first()
                else -> selectAutomaticAudioFormat(formats, byBitrate)
            }
        }

        private fun selectStandardAudioFormat(
            formats: List<AdaptiveFormat>,
            byBitrate: List<AdaptiveFormat>
        ): AdaptiveFormat = formats.firstOrNull { it.itag == AAC_ITAG }
            ?: formats.minByOrNull {
                kotlin.math.abs((it.averageBitrate ?: it.bitrate ?: 0L) - 128_000L)
            }
            ?: byBitrate[byBitrate.size / 2]

        private fun selectAutomaticAudioFormat(
            formats: List<AdaptiveFormat>,
            byBitrate: List<AdaptiveFormat>
        ): AdaptiveFormat = formats.firstOrNull { it.itag == OPUS_ITAG }
            ?: formats.firstOrNull { it.itag == AAC_ITAG }
            ?: byBitrate.last()

        /**
         * Only formats carrying a plain URL, i.e. those playable without solving the JavaScript
         * signature challenge.
         */
        val highestQualityPlayableFormat: AdaptiveFormat?
            get() = selectAudioFormat("auto", requireDirectUrl = true)

        @Serializable
        data class AdaptiveFormat(
            val itag: Int,
            val mimeType: String,
            val bitrate: Long?,
            val averageBitrate: Long?,
            val contentLength: Long?,
            val audioQuality: String?,
            val approxDurationMs: Long?,
            val lastModified: Long?,
            val loudnessDb: Double?,
            val audioSampleRate: Int?,
            val url: String?,
            val signatureCipher: String?
        ) {
            val isAudio get() = mimeType.startsWith("audio/")
        }

        internal companion object {
            const val OPUS_ITAG = 251
            const val AAC_ITAG = 140
        }
    }

    @Serializable
    data class VideoDetails(
        val videoId: String?,
        val musicVideoType: String? = null
    )
}

@Serializable
data class ErrorScreen(
    val playerErrorMessageRenderer: PlayerErrorMessageRenderer? = null
) {
    @Serializable
    data class PlayerErrorMessageRenderer(
        val subreason: Runs? = null
    )
}
