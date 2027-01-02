package app.exmusic.exilonium.preferences

import android.media.audiofx.PresetReverb
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.exmusic.exilonium.GlobalPreferencesHolder
import app.exmusic.exilonium.R
import app.exmusic.exilonium.utils.LyricsSource

object PlayerPreferences : GlobalPreferencesHolder() {
    val isInvincibilityEnabledProperty = boolean(true)
    var isInvincibilityEnabled by isInvincibilityEnabledProperty
    val trackLoopEnabledProperty = boolean(false)
    var trackLoopEnabled by trackLoopEnabledProperty
    val queueLoopEnabledProperty = boolean(true)
    var queueLoopEnabled by queueLoopEnabledProperty
    val skipSilenceProperty = boolean(false)
    var skipSilence by skipSilenceProperty
    val volumeNormalizationProperty = boolean(false)
    var volumeNormalization by volumeNormalizationProperty
    val volumeNormalizationBaseGainProperty = float(5.00f)
    var volumeNormalizationBaseGain by volumeNormalizationBaseGainProperty
    val bassBoostProperty = boolean(false)
    var bassBoost by bassBoostProperty
    val bassBoostLevelProperty = int(300)
    var bassBoostLevel by bassBoostLevelProperty
    val bassReducerProperty = boolean(false)
    var bassReducer by bassReducerProperty
    val bassReducerLevelProperty = int(300)
    var bassReducerLevel by bassReducerLevelProperty
    val trebleBoostProperty = boolean(false)
    var trebleBoost by trebleBoostProperty
    val trebleBoostLevelProperty = int(300)
    var trebleBoostLevel by trebleBoostLevelProperty
    val preampGainProperty = float(0f)
    var preampGain by preampGainProperty
    val reverbProperty = enum(Reverb.None)
    var reverb by reverbProperty
    val inAppEqualizerEnabledProperty = boolean(false)
    var inAppEqualizerEnabled by inAppEqualizerEnabledProperty
    val equalizerBand60Property = float(0f)
    var equalizerBand60 by equalizerBand60Property
    val equalizerBand230Property = float(0f)
    var equalizerBand230 by equalizerBand230Property
    val equalizerBand910Property = float(0f)
    var equalizerBand910 by equalizerBand910Property
    val equalizerBand3600Property = float(0f)
    var equalizerBand3600 by equalizerBand3600Property
    val equalizerBand14000Property = float(0f)
    var equalizerBand14000 by equalizerBand14000Property
    val equalizerBand31Property = float(0f)
    var equalizerBand31 by equalizerBand31Property
    val equalizerBand62Property = float(0f)
    var equalizerBand62 by equalizerBand62Property
    val equalizerBand125Property = float(0f)
    var equalizerBand125 by equalizerBand125Property
    val equalizerBand250Property = float(0f)
    var equalizerBand250 by equalizerBand250Property
    val equalizerBand500Property = float(0f)
    var equalizerBand500 by equalizerBand500Property
    val equalizerBand1000Property = float(0f)
    var equalizerBand1000 by equalizerBand1000Property
    val equalizerBand2000Property = float(0f)
    var equalizerBand2000 by equalizerBand2000Property
    val equalizerBand4000Property = float(0f)
    var equalizerBand4000 by equalizerBand4000Property
    val equalizerBand8000Property = float(0f)
    var equalizerBand8000 by equalizerBand8000Property
    val equalizerBand16000Property = float(0f)
    var equalizerBand16000 by equalizerBand16000Property
    var equalizerPreset by string("Flat")
    val virtualizerEnabledProperty = boolean(false)
    var virtualizerEnabled by virtualizerEnabledProperty
    val doubleAtmosEnabledProperty = boolean(false)
    var doubleAtmosEnabled by doubleAtmosEnabledProperty
    val monoAudioProperty = boolean(false)
    var monoAudio by monoAudioProperty
    val stereoBalanceProperty = float(0f)
    var stereoBalance by stereoBalanceProperty
    val resumePlaybackWhenDeviceConnectedProperty = boolean(false)
    var resumePlaybackWhenDeviceConnected by resumePlaybackWhenDeviceConnectedProperty
    val speedProperty = float(1f)
    var speed by speedProperty
    val pitchProperty = float(1f)
    var pitch by pitchProperty
    val lockDurationEnabledProperty = boolean(false)
    var lockDurationEnabled by lockDurationEnabledProperty
    val lockDurationStartMsProperty = long(0L)
    var lockDurationStartMs by lockDurationStartMsProperty
    val lockDurationEndMsProperty = long(0L)
    var lockDurationEndMs by lockDurationEndMsProperty
    val lockDurationMediaIdProperty = string("")
    var lockDurationMediaId by lockDurationMediaIdProperty
    var minimumSilence by long(2_000_000L)
    var persistentQueue by boolean(true)
    var resumePlaybackAfterServiceRestart by boolean(false)
    var stopWhenClosed by boolean(false)
    var stopOnMinimumVolume by boolean(true)

    var isShowingLyrics by boolean(false)
    var isShowingSynchronizedLyrics by boolean(true)
    var wordSyncedLyrics by boolean(true)

    var isShowingPrevButtonCollapsed by boolean(true)
    var horizontalSwipeToClose by boolean(false)
    var horizontalSwipeToRemoveItem by boolean(true)

    var playerLayout by enum(PlayerLayout.Classic)
    var seekBarStyle by enum(SeekBarStyle.Wavy)
    var showLike by boolean(false)
    var showRemaining by boolean(false)
    var lyricsKeepScreenAwake by boolean(false)
    var lyricsTranslationEnabled by boolean(false)
    var lyricsShowSystemBars by boolean(true)
    var lyricsBlur by boolean(true)
    var lyricsSourceOrder by string(LyricsSource.defaultOrderString)
    var disabledLyricsSources by string("")
    var prioritizeWordSyncedLyrics by boolean(true)

    var skipOnError by boolean(false)
    var skipOnErrorDefaultMigrationDone by boolean(false)
    var handleAudioFocus by boolean(true)

    var pauseCache by boolean(false)

    var streamSource by enum(StreamSource.YouTubeMusicWithFallback)
    var streamQuality by enum(StreamQuality.Auto)
    var dontShowMaxAudioQualityWarning by boolean(false)

    val sponsorBlockEnabledProperty = boolean(false)
    var sponsorBlockEnabled by sponsorBlockEnabledProperty

    // Seconds; 0 turns the fade off
    val crossfadeDurationProperty = int(0)
    var crossfadeDuration by crossfadeDurationProperty

    /**
     * Where a playable stream URL comes from.
     */
    enum class StreamSource(
        val useYouTubeMusic: Boolean,
        val useYouTubeDl: Boolean,
        val displayName: @Composable () -> String,
        val description: @Composable () -> String
    ) {
        YouTubeMusicWithFallback(
            useYouTubeMusic = true,
            useYouTubeDl = true,
            displayName = { stringResource(R.string.stream_source_youtube_music_with_fallback) },
            description = {
                stringResource(R.string.stream_source_youtube_music_with_fallback_description)
            }
        ),
        YouTubeMusic(
            useYouTubeMusic = true,
            useYouTubeDl = false,
            displayName = { stringResource(R.string.stream_source_youtube_music) },
            description = { stringResource(R.string.stream_source_youtube_music_description) }
        ),
        YouTubeDl(
            useYouTubeMusic = false,
            useYouTubeDl = true,
            displayName = { stringResource(R.string.stream_source_yt_dlp) },
            description = { stringResource(R.string.stream_source_yt_dlp_description) }
        )
    }


    /** Preferred audio bitrate when the source exposes more than one playable format. */
    enum class StreamQuality(
        val key: String,
        val displayName: @Composable () -> String,
        val description: @Composable () -> String
    ) {
        Auto(
            key = "auto",
            displayName = { stringResource(R.string.stream_quality_auto) },
            description = { stringResource(R.string.stream_quality_auto_description) }
        ),
        High(
            key = "high",
            displayName = { stringResource(R.string.stream_quality_high) },
            description = { stringResource(R.string.stream_quality_high_description) }
        ),
        Standard(
            key = "standard",
            displayName = { stringResource(R.string.stream_quality_standard) },
            description = { stringResource(R.string.stream_quality_standard_description) }
        ),
        DataSaver(
            key = "data_saver",
            displayName = { stringResource(R.string.stream_quality_data_saver) },
            description = { stringResource(R.string.stream_quality_data_saver_description) }
        )
    }

    enum class PlayerLayout(val displayName: @Composable () -> String) {
        Classic(displayName = { stringResource(R.string.classic_player_layout_name) }),
        New(displayName = { stringResource(R.string.new_player_layout_name) })
    }

    enum class SeekBarStyle(val displayName: @Composable () -> String) {
        Static(displayName = { stringResource(R.string.static_seek_bar_name) }),
        Wavy(displayName = { stringResource(R.string.wavy_seek_bar_name) })
    }

    @Suppress("unused")
    enum class Reverb(val preset: Short, val displayName: @Composable () -> String) {
        None(
            preset = PresetReverb.PRESET_NONE,
            displayName = { stringResource(R.string.none) }
        ),
        SmallRoom(
            preset = PresetReverb.PRESET_SMALLROOM,
            displayName = { stringResource(R.string.reverb_small_room) }
        ),
        MediumRoom(
            preset = PresetReverb.PRESET_MEDIUMROOM,
            displayName = { stringResource(R.string.reverb_medium_room) }
        ),
        LargeRoom(
            preset = PresetReverb.PRESET_LARGEROOM,
            displayName = { stringResource(R.string.reverb_large_room) }
        ),
        MediumHall(
            preset = PresetReverb.PRESET_MEDIUMHALL,
            displayName = { stringResource(R.string.reverb_medium_hall) }
        ),
        LargeHall(
            preset = PresetReverb.PRESET_LARGEHALL,
            displayName = { stringResource(R.string.reverb_large_hall) }
        ),
        Plate(
            preset = PresetReverb.PRESET_PLATE,
            displayName = { stringResource(R.string.reverb_plate) }
        )
    }
}
