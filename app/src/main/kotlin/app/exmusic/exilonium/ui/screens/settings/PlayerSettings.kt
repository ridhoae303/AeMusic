package app.exmusic.exilonium.ui.screens.settings

import android.media.audiofx.AudioEffect
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.core.ui.utils.isAtLeastAndroid6
import app.exmusic.exilonium.LocalPlayerServiceBinder
import app.exmusic.exilonium.R
import app.exmusic.exilonium.preferences.PlayerPreferences
import app.exmusic.exilonium.service.PlayerService
import app.exmusic.exilonium.ui.components.themed.SecondaryTextButton
import app.exmusic.exilonium.ui.components.themed.Slider
import app.exmusic.exilonium.ui.screens.Route
import app.exmusic.exilonium.ui.screens.equalizerRoute
import app.exmusic.exilonium.utils.rememberEqualizerLauncher
import kotlinx.collections.immutable.toImmutableList
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
@Route
@Composable
fun PlayerSettings(highlightItem: String? = null) = with(PlayerPreferences) {
    val (colorPalette) = LocalAppearance.current
    val binder = LocalPlayerServiceBinder.current
    val audioEffectDescriptors = remember {
        runCatching { AudioEffect.queryEffects()?.toList().orEmpty() }.getOrDefault(emptyList())
    }
    val supportsEqualizer = audioEffectDescriptors.any { it.type == AudioEffect.EFFECT_TYPE_EQUALIZER }
    val supportsVirtualizer = audioEffectDescriptors.any { it.type == AudioEffect.EFFECT_TYPE_VIRTUALIZER }
    val supportsDolbyAtmos = audioEffectDescriptors.any { descriptor ->
        "${descriptor.name} ${descriptor.implementor}".contains("atmos", ignoreCase = true)
    }
    LaunchedEffect(supportsDolbyAtmos) {
        if (!supportsDolbyAtmos) doubleAtmosEnabled = false
    }
    val launchEqualizer by rememberEqualizerLauncher(audioSessionId = { binder?.player?.audioSessionId })
    var changed by rememberSaveable { mutableStateOf(false) }
    var showMaxQualityWarning by rememberSaveable { mutableStateOf(false) }
    var dontShowAgainChecked by rememberSaveable { mutableStateOf(false) }
    var pendingQuality by remember { mutableStateOf<PlayerPreferences.StreamQuality?>(null) }

    fun applyStreamQuality(value: PlayerPreferences.StreamQuality) {
        if (binder == null) streamQuality = value else binder.setStreamQuality(value)
    }

    fun dismissMaxQualityWarning() {
        showMaxQualityWarning = false
        pendingQuality = null
        dontShowAgainChecked = false
    }

    if (showMaxQualityWarning) AlertDialog(
        onDismissRequest = ::dismissMaxQualityWarning,
        icon = { Icon(painterResource(R.drawable.warning_outline), contentDescription = null) },
        title = { Text(stringResource(R.string.stream_quality_max_warning_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.stream_quality_max_warning_message))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = dontShowAgainChecked,
                            role = Role.Checkbox,
                            onValueChange = { dontShowAgainChecked = it }
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = dontShowAgainChecked,
                        onCheckedChange = null
                    )
                    Text(stringResource(R.string.dont_show_again))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    dontShowMaxAudioQualityWarning = dontShowAgainChecked
                    pendingQuality?.let(::applyStreamQuality)
                    dismissMaxQualityWarning()
                }
            ) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = {
            TextButton(onClick = ::dismissMaxQualityWarning) {
                Text(stringResource(R.string.cancel))
            }
        }
    )

    SettingsCategoryScreen(title = stringResource(R.string.player)) {
        SettingsGroup(title = stringResource(R.string.player)) {
            SwitchSettingsEntry(
                title = stringResource(R.string.persistent_queue),
                text = stringResource(R.string.persistent_queue_description),
                isChecked = persistentQueue,
                onCheckedChange = { persistentQueue = it }
            )

            if (isAtLeastAndroid6) SwitchSettingsEntry(
                title = stringResource(R.string.resume_playback),
                text = stringResource(R.string.resume_playback_description),
                isChecked = resumePlaybackWhenDeviceConnected,
                onCheckedChange = {
                    resumePlaybackWhenDeviceConnected = it
                }
            )

            SwitchSettingsEntry(
                title = stringResource(R.string.stop_when_closed),
                text = stringResource(R.string.stop_when_closed_description),
                isChecked = stopWhenClosed,
                onCheckedChange = { stopWhenClosed = it }
            )

            SwitchSettingsEntry(
                title = stringResource(R.string.pause_minimum_volume),
                text = stringResource(R.string.pause_minimum_volume_description),
                isChecked = stopOnMinimumVolume,
                onCheckedChange = { stopOnMinimumVolume = it }
            )

            SwitchSettingsEntry(
                title = stringResource(R.string.skip_on_error),
                text = stringResource(R.string.skip_on_error_description),
                isChecked = skipOnError,
                onCheckedChange = { skipOnError = it }
            )
        }
        SettingsGroup(title = stringResource(R.string.streaming)) {
            ValueSelectorSettingsEntry(
                title = stringResource(R.string.stream_source),
                text = streamSource.description(),
                selectedValue = streamSource,
                values = PlayerPreferences.StreamSource.entries.toImmutableList(),
                onValueSelect = { streamSource = it },
                valueText = { it.displayName() }
            )

            SettingsDescription(text = stringResource(R.string.stream_source_description))

            ValueSelectorSettingsEntry(
                title = stringResource(R.string.stream_quality),
                selectedValue = streamQuality,
                values = listOf(
                    PlayerPreferences.StreamQuality.DataSaver,
                    PlayerPreferences.StreamQuality.Standard,
                    PlayerPreferences.StreamQuality.Auto,
                    PlayerPreferences.StreamQuality.High
                ).toImmutableList(),
                onValueSelect = { selected ->
                    if (selected == PlayerPreferences.StreamQuality.High && !dontShowMaxAudioQualityWarning) {
                        pendingQuality = selected
                        dontShowAgainChecked = false
                        showMaxQualityWarning = true
                    } else {
                        applyStreamQuality(selected)
                    }
                },
                valueText = { it.displayName() },
                highlighted = highlightItem == "audio_quality"
            )
            SettingsDescription(text = stringResource(R.string.stream_quality_note))
        }
        SettingsGroup(title = stringResource(R.string.audio)) {
            AnimatedVisibility(visible = changed) {
                RestartPlayerSettingsEntry(
                    onRestart = { changed = false }
                )
            }

            run {
                var newValue by remember(crossfadeDuration) {
                    mutableFloatStateOf(crossfadeDuration.toFloat())
                }

                SliderSettingsEntry(
                    title = stringResource(R.string.crossfade),
                    text = stringResource(R.string.crossfade_description),
                    state = newValue,
                    onSlide = { newValue = it },
                    onSlideComplete = { crossfadeDuration = newValue.roundToInt() },
                    toDisplay = {
                        val seconds = it.roundToInt()
                        if (seconds == 0) stringResource(R.string.crossfade_off)
                        else stringResource(R.string.format_seconds, seconds)
                    },
                    range = 0f..12f,
                    steps = 11
                )
            }

            SwitchSettingsEntry(
                title = stringResource(R.string.skip_silence),
                text = stringResource(R.string.skip_silence_description),
                isChecked = skipSilence,
                onCheckedChange = {
                    skipSilence = it
                }
            )

            AnimatedVisibility(visible = skipSilence) {
                val initialValue by remember { derivedStateOf { minimumSilence.toFloat() / 1000L } }
                var newValue by remember(initialValue) { mutableFloatStateOf(initialValue) }

                Column {
                    SliderSettingsEntry(
                        title = stringResource(R.string.minimum_silence_length),
                        text = stringResource(R.string.minimum_silence_length_description),
                        state = newValue,
                        onSlide = { newValue = it },
                        onSlideComplete = {
                            minimumSilence = newValue.toLong() * 1000L
                            changed = true
                        },
                        toDisplay = { stringResource(R.string.format_ms, it.toLong()) },
                        range = 1f..2000f
                    )
                }
            }

            SwitchSettingsEntry(
                title = stringResource(R.string.loudness_normalization),
                text = stringResource(R.string.loudness_normalization_description),
                isChecked = volumeNormalization,
                onCheckedChange = { volumeNormalization = it }
            )

            AnimatedVisibility(visible = volumeNormalization) {
                var newValue by remember(volumeNormalizationBaseGain) {
                    mutableFloatStateOf(volumeNormalizationBaseGain)
                }

                SliderSettingsEntry(
                    title = stringResource(R.string.loudness_base_gain),
                    text = stringResource(R.string.loudness_base_gain_description),
                    state = newValue,
                    onSlide = { newValue = it },
                    onSlideComplete = { volumeNormalizationBaseGain = newValue },
                    toDisplay = { stringResource(R.string.format_db, "%.1f".format(it)) },
                    range = -20f..20f,
                    steps = 79,
                    showTicks = false
                )
            }

            SwitchSettingsEntry(
                title = stringResource(R.string.bass_boost),
                text = stringResource(R.string.bass_boost_description),
                isChecked = bassBoost,
                onCheckedChange = { bassBoost = it }
            )

            AnimatedVisibility(visible = bassBoost) {
                var newValue by remember(bassBoostLevel) {
                    mutableFloatStateOf(bassBoostLevel.toFloat().coerceIn(0f, 1000f))
                }

                SliderSettingsEntry(
                    title = stringResource(R.string.bass_boost_level),
                    text = stringResource(R.string.bass_boost_level_description),
                    state = newValue,
                    onSlide = { newValue = it },
                    onSlideComplete = { bassBoostLevel = newValue.roundToInt() },
                    toDisplay = { it.roundToInt().toString() },
                    range = 0f..1000f,
                    steps = 19
                )
            }

            SwitchSettingsEntry(
                    title = stringResource(R.string.equalizer),
                    text = stringResource(R.string.in_app_equalizer_description),
                    isChecked = inAppEqualizerEnabled,
                    isEnabled = supportsEqualizer,
                    onCheckedChange = { inAppEqualizerEnabled = it }
                )
                AnimatedVisibility(visible = inAppEqualizerEnabled && supportsEqualizer) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        ValueSelectorSettingsEntry(
                            title = stringResource(R.string.equalizer_preset),
                            selectedValue = equalizerPreset,
                            values = listOf(
                                "Flat", "Pop", "Rock", "Jazz", "Classical", "Hip-hop",
                                "R&B", "Acoustic", "Electronic"
                            ).toImmutableList(),
                            valueText = { preset ->
                                stringResource(
                                    when (preset) {
                                        "Flat" -> R.string.equalizer_preset_flat
                                        "Pop" -> R.string.equalizer_preset_pop
                                        "Rock" -> R.string.equalizer_preset_rock
                                        "Jazz" -> R.string.equalizer_preset_jazz
                                        "Classical" -> R.string.equalizer_preset_classical
                                        "Hip-hop" -> R.string.equalizer_preset_hip_hop
                                        "R&B" -> R.string.equalizer_preset_r_and_b
                                        "Acoustic" -> R.string.equalizer_preset_acoustic
                                        else -> R.string.equalizer_preset_electronic
                                    }
                                )
                            },
                            onValueSelect = { preset ->
                                equalizerPreset = preset
                                val gains = when (preset) {
                                    "Pop" -> listOf(-1f, 2f, 4f, 2f, -1f)
                                    "Rock" -> listOf(4f, 2f, -1f, 2f, 4f)
                                    "Jazz" -> listOf(3f, 2f, 0f, 2f, 3f)
                                    "Classical" -> listOf(4f, 2f, -1f, 2f, 3f)
                                    "Hip-hop" -> listOf(4f, 3f, 0f, 3f, 4f)
                                    "R&B" -> listOf(3f, 2f, 0f, 3f, 2f)
                                    "Acoustic" -> listOf(2f, 1f, 0f, 2f, 3f)
                                    "Electronic" -> listOf(3f, 1f, 0f, 2f, 4f)
                                    else -> listOf(0f, 0f, 0f, 0f, 0f)
                                }
                                equalizerBand60 = gains[0]
                                equalizerBand230 = gains[1]
                                equalizerBand910 = gains[2]
                                equalizerBand3600 = gains[3]
                                equalizerBand14000 = gains[4]
                            }
                        )
                        listOf(
                            Triple("60 Hz", equalizerBand60, { value: Float -> equalizerBand60 = value }),
                            Triple("230 Hz", equalizerBand230, { value: Float -> equalizerBand230 = value }),
                            Triple("910 Hz", equalizerBand910, { value: Float -> equalizerBand910 = value }),
                            Triple("3.6 kHz", equalizerBand3600, { value: Float -> equalizerBand3600 = value }),
                            Triple("14 kHz", equalizerBand14000, { value: Float -> equalizerBand14000 = value })
                        ).forEach { (band, value, update) ->
                            var sliderValue by remember(band, value) { mutableFloatStateOf(value) }
                            SliderSettingsEntry(
                                title = band,
                                text = "dB",
                                state = sliderValue,
                                onSlide = { sliderValue = it },
                                onSlideComplete = {
                                    update(sliderValue)
                                    equalizerPreset = "Custom"
                                },
                                toDisplay = { "%.1f dB".format(it) },
                                range = -12f..12f,
                                steps = 23,
                                showTicks = false
                            )
                        }
                    }
                }
                if (supportsVirtualizer) SwitchSettingsEntry(
                    title = stringResource(R.string.spatial_audio_3d),
                    text = null,
                    isChecked = virtualizerEnabled,
                    onCheckedChange = { virtualizerEnabled = it }
                )
                SwitchSettingsEntry(
                    title = stringResource(R.string.double_atmos),
                    text = null,
                    isChecked = doubleAtmosEnabled && supportsDolbyAtmos,
                    onCheckedChange = { enabled ->
                        if (supportsDolbyAtmos) doubleAtmosEnabled = enabled
                    },
                    isEnabled = supportsDolbyAtmos
                )
                if (!supportsDolbyAtmos) SettingsDescription(
                    text = stringResource(R.string.spatial_audio_not_supported),
                    important = true
                )
                SwitchSettingsEntry(
                    title = stringResource(R.string.mono_audio),
                    text = null,
                    isChecked = monoAudio,
                    onCheckedChange = { monoAudio = it }
                )
                var balanceValue by remember(stereoBalance) { mutableFloatStateOf(stereoBalance) }
                SettingsEntry(
                    title = stringResource(R.string.stereo_balance),
                    text = stringResource(R.string.stereo_balance_description),
                    onClick = {}
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("L", style = MaterialTheme.typography.labelMedium, color = colorPalette.text)
                    Slider(
                        state = balanceValue,
                        setState = {
                            balanceValue = it
                            stereoBalance = it
                        },
                        onSlideComplete = { stereoBalance = balanceValue },
                        range = -1f..1f,
                        modifier = Modifier.weight(1f),
                        showTicks = false
                    )
                    Text("R", style = MaterialTheme.typography.labelMedium, color = colorPalette.text)
                }
                Text(
                    text = "${(balanceValue * 100).roundToInt()}%",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = colorPalette.textSecondary
                )
                if (!supportsEqualizer) SettingsDescription(
                    text = stringResource(R.string.equalizer_not_supported),
                    important = true
                )
            SettingsEntry(
                title = stringResource(R.string.equalizer),
                text = stringResource(R.string.in_app_equalizer_description),
                onClick = { equalizerRoute.global() }
            )

            SettingsEntry(
                title = stringResource(R.string.system_equalizer),
                text = stringResource(R.string.equalizer_description),
                onClick = launchEqualizer,
                highlighted = highlightItem == "audio_quality"
            )

            SwitchSettingsEntry(
                title = stringResource(R.string.sponsor_block),
                text = stringResource(R.string.sponsor_block_description),
                isChecked = sponsorBlockEnabled,
                onCheckedChange = {
                    sponsorBlockEnabled = it
                }
            )

            EnumValueSelectorSettingsEntry(
                title = stringResource(R.string.reverb),
                selectedValue = reverb,
                onValueSelect = { reverb = it },
                valueText = { it.displayName() }
            )

            SwitchSettingsEntry(
                title = stringResource(R.string.audio_focus),
                text = stringResource(R.string.audio_focus_description),
                isChecked = handleAudioFocus,
                onCheckedChange = {
                    handleAudioFocus = it
                    changed = true
                }
            )

        }
    }
}

@Composable
fun RestartPlayerSettingsEntry(
    onRestart: () -> Unit,
    modifier: Modifier = Modifier,
    binder: PlayerService.Binder? = LocalPlayerServiceBinder.current
) = Row(
    horizontalArrangement = Arrangement.spacedBy(4.dp),
    modifier = modifier
) {
    SettingsDescription(
        text = stringResource(R.string.minimum_silence_length_warning),
        important = true,
        modifier = Modifier.weight(2f)
    )
    SecondaryTextButton(
        text = stringResource(R.string.restart_service),
        onClick = {
            binder?.restartForegroundOrStop()?.let { onRestart() }
        },
        modifier = Modifier
            .weight(1f)
            .padding(end = 24.dp)
    )
}
