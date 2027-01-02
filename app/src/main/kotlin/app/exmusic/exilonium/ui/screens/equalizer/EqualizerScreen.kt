package app.exmusic.exilonium.ui.screens.equalizer

import android.media.audiofx.AudioEffect
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.exilonium.LocalPlayerAwareWindowInsets
import app.exmusic.exilonium.LocalPlayerServiceBinder
import app.exmusic.exilonium.R
import app.exmusic.exilonium.preferences.PlayerPreferences
import app.exmusic.exilonium.ui.components.screenBackground
import app.exmusic.exilonium.ui.components.themed.BasicText
import app.exmusic.exilonium.ui.components.themed.Header
import app.exmusic.exilonium.ui.components.themed.HeaderIconButton
import app.exmusic.exilonium.ui.components.themed.Slider
import app.exmusic.exilonium.ui.screens.Route
import app.exmusic.exilonium.ui.screens.settings.EnumValueSelectorSettingsEntry
import app.exmusic.exilonium.ui.screens.settings.SettingsDescription
import app.exmusic.exilonium.ui.screens.settings.SettingsEntry
import app.exmusic.exilonium.ui.screens.settings.SettingsGroup
import app.exmusic.exilonium.ui.screens.settings.SliderSettingsEntry
import app.exmusic.exilonium.ui.screens.settings.SwitchSettingsEntry
import app.exmusic.exilonium.utils.rememberEqualizerLauncher
import app.exmusic.exilonium.utils.semiBold
import kotlin.math.abs
import kotlin.math.roundToInt

private data class EqBandUi(
    val label: String,
    val getter: () -> Float,
    val setter: (Float) -> Unit
)

private data class EqPresetDef(
    val key: String,
    val labelRes: Int,
    val bands: FloatArray
)

private val EqPresets = listOf(
    EqPresetDef("Flat", R.string.equalizer_preset_flat, floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
    EqPresetDef("Pop", R.string.equalizer_preset_pop, floatArrayOf(-1f, 0f, 2f, 3f, 4f, 3f, 1f, 2f, 3f, 2f)),
    EqPresetDef("Rock", R.string.equalizer_preset_rock, floatArrayOf(4f, 3f, 2f, 0f, -1f, -1f, 1f, 3f, 4f, 4f)),
    EqPresetDef("Metal", R.string.equalizer_preset_metal, floatArrayOf(5f, 4f, 2f, -2f, -3f, -1f, 2f, 4f, 5f, 5f)),
    EqPresetDef("Hip-hop", R.string.equalizer_preset_hip_hop, floatArrayOf(6f, 5f, 3f, 1f, -1f, -1f, 0f, 1f, 3f, 4f)),
    EqPresetDef("Jazz", R.string.equalizer_preset_jazz, floatArrayOf(3f, 2f, 1f, 2f, -1f, -1f, 0f, 2f, 3f, 3f)),
    EqPresetDef("Classical", R.string.equalizer_preset_classical, floatArrayOf(3f, 2f, 1f, 0f, -1f, -1f, 0f, 2f, 3f, 4f)),
    EqPresetDef("R&B", R.string.equalizer_preset_r_and_b, floatArrayOf(4f, 5f, 3f, 0f, -2f, -1f, 1f, 2f, 3f, 3f)),
    EqPresetDef("Acoustic", R.string.equalizer_preset_acoustic, floatArrayOf(3f, 2f, 1f, 1f, 2f, 1f, 2f, 3f, 3f, 2f)),
    EqPresetDef("Electronic", R.string.equalizer_preset_electronic, floatArrayOf(5f, 4f, 2f, 0f, -2f, 0f, 2f, 4f, 5f, 4f)),
    EqPresetDef("Vocal", R.string.equalizer_preset_vocal, floatArrayOf(-2f, -2f, -1f, 1f, 4f, 5f, 4f, 2f, 0f, -1f)),
    EqPresetDef("Bass Boost", R.string.equalizer_preset_bass_boost, floatArrayOf(7f, 6f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f))
)

private val TenBandControls = listOf(
    EqBandUi("31 Hz", { PlayerPreferences.equalizerBand31 }, { PlayerPreferences.equalizerBand31 = it }),
    EqBandUi("62 Hz", { PlayerPreferences.equalizerBand62 }, { PlayerPreferences.equalizerBand62 = it }),
    EqBandUi("125 Hz", { PlayerPreferences.equalizerBand125 }, { PlayerPreferences.equalizerBand125 = it }),
    EqBandUi("250 Hz", { PlayerPreferences.equalizerBand250 }, { PlayerPreferences.equalizerBand250 = it }),
    EqBandUi("500 Hz", { PlayerPreferences.equalizerBand500 }, { PlayerPreferences.equalizerBand500 = it }),
    EqBandUi("1 kHz", { PlayerPreferences.equalizerBand1000 }, { PlayerPreferences.equalizerBand1000 = it }),
    EqBandUi("2 kHz", { PlayerPreferences.equalizerBand2000 }, { PlayerPreferences.equalizerBand2000 = it }),
    EqBandUi("4 kHz", { PlayerPreferences.equalizerBand4000 }, { PlayerPreferences.equalizerBand4000 = it }),
    EqBandUi("8 kHz", { PlayerPreferences.equalizerBand8000 }, { PlayerPreferences.equalizerBand8000 = it }),
    EqBandUi("16 kHz", { PlayerPreferences.equalizerBand16000 }, { PlayerPreferences.equalizerBand16000 = it })
)

private fun applyPreset(preset: EqPresetDef) {
    TenBandControls.forEachIndexed { index, band ->
        band.setter(preset.bands[index])
    }
    PlayerPreferences.equalizerPreset = preset.key
    PlayerPreferences.inAppEqualizerEnabled = true
}

private fun resetEqualizerBands() {
    TenBandControls.forEach { it.setter(0f) }
    PlayerPreferences.equalizerPreset = "Flat"
    PlayerPreferences.preampGain = 0f
}

private fun resetAllAudioEffects() {
    resetEqualizerBands()
    PlayerPreferences.inAppEqualizerEnabled = false
    PlayerPreferences.bassBoost = false
    PlayerPreferences.bassBoostLevel = 300
    PlayerPreferences.bassReducer = false
    PlayerPreferences.bassReducerLevel = 300
    PlayerPreferences.trebleBoost = false
    PlayerPreferences.trebleBoostLevel = 300
    PlayerPreferences.reverb = PlayerPreferences.Reverb.None
    PlayerPreferences.virtualizerEnabled = false
    PlayerPreferences.doubleAtmosEnabled = false
    PlayerPreferences.monoAudio = false
    PlayerPreferences.stereoBalance = 0f
    PlayerPreferences.volumeNormalization = false
    PlayerPreferences.skipSilence = false
    PlayerPreferences.crossfadeDuration = 0
    PlayerPreferences.speed = 1f
    PlayerPreferences.pitch = 1f
}

@OptIn(UnstableApi::class)
@Route
@Composable
fun EqualizerScreen(onBack: () -> Unit) {
    val (colorPalette, typography) = LocalAppearance.current
    val binder = LocalPlayerServiceBinder.current
    val launchSystemEqualizer by rememberEqualizerLauncher(
        audioSessionId = { binder?.player?.audioSessionId ?: AudioEffect.ERROR_BAD_VALUE }
    )
    var refreshTick by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .background(colorPalette.screenBackground)
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                LocalPlayerAwareWindowInsets.current
                    .only(WindowInsetsSides.Vertical + WindowInsetsSides.Horizontal)
                    .asPaddingValues()
            )
            .padding(bottom = 24.dp)
    ) {
        Header(title = stringResource(R.string.equalizer)) {
            HeaderIconButton(
                onClick = onBack,
                icon = R.drawable.chevron_back,
                color = colorPalette.text
            )
            Spacer(modifier = Modifier.weight(1f))
            OutlinedButton(
                onClick = {
                    resetAllAudioEffects()
                    refreshTick++
                }
            ) {
                Text(
                    text = stringResource(R.string.equalizer_reset_all),
                    color = colorPalette.accent
                )
            }
        }

        val eqEnabled = PlayerPreferences.inAppEqualizerEnabled
        SettingsGroup(title = stringResource(R.string.equalizer)) {
            SwitchSettingsEntry(
                title = stringResource(R.string.equalizer),
                text = stringResource(R.string.in_app_equalizer_description),
                isChecked = eqEnabled,
                onCheckedChange = {
                    PlayerPreferences.inAppEqualizerEnabled = it
                    refreshTick++
                }
            )

            AnimatedVisibility(visible = eqEnabled) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsDescription(text = stringResource(R.string.equalizer_preset))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        EqPresets.forEach { preset ->
                            val selected = PlayerPreferences.equalizerPreset == preset.key
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    applyPreset(preset)
                                    refreshTick++
                                },
                                label = {
                                    Text(
                                        text = stringResource(preset.labelRes),
                                        color = if (selected) colorPalette.onAccent else colorPalette.text
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colorPalette.accent,
                                    containerColor = colorPalette.background2
                                )
                            )
                        }
                    }
                    TenBandControls.forEach { band ->
                        val currentDb = band.getter()
                        var sliderDb by remember(refreshTick, currentDb) { mutableFloatStateOf(currentDb) }
                        SliderSettingsEntry(
                            title = band.label,
                            text = "${if (sliderDb >= 0f) "+" else ""}${sliderDb.roundToInt()} dB",
                            state = sliderDb,
                            onSlide = { sliderDb = it },
                            onSlideComplete = {
                                band.setter(sliderDb)
                                PlayerPreferences.equalizerPreset = "Custom"
                                refreshTick++
                            },
                            toDisplay = { "${if (it >= 0f) "+" else ""}${it.roundToInt()} dB" },
                            range = -10f..10f,
                            steps = 19
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        OutlinedButton(
                            onClick = {
                                resetEqualizerBands()
                                refreshTick++
                            }
                        ) {
                            Text(
                                text = stringResource(R.string.equalizer_reset_eq),
                                color = colorPalette.accent
                            )
                        }
                    }
                }
            }
        }

        SettingsGroup(title = stringResource(R.string.audio_studio_mastering)) {
            var preamp by remember(refreshTick, PlayerPreferences.preampGain) {
                mutableFloatStateOf(PlayerPreferences.preampGain)
            }
            SliderSettingsEntry(
                title = stringResource(R.string.equalizer_preamp_gain),
                text = "${if (preamp >= 0f) "+" else ""}${preamp.roundToInt()} dB",
                state = preamp,
                onSlide = { preamp = it },
                onSlideComplete = {
                    PlayerPreferences.preampGain = preamp
                    refreshTick++
                },
                toDisplay = { "${if (it >= 0f) "+" else ""}${it.roundToInt()} dB" },
                range = -12f..12f,
                steps = 23
            )

            SwitchSettingsEntry(
                title = stringResource(R.string.bass_boost),
                text = stringResource(R.string.bass_boost_description),
                isChecked = PlayerPreferences.bassBoost,
                onCheckedChange = { enabled ->
                    PlayerPreferences.bassBoost = enabled
                    if (enabled) PlayerPreferences.bassReducer = false
                    refreshTick++
                }
            )
            AnimatedVisibility(visible = PlayerPreferences.bassBoost) {
                var bassLevel by remember(refreshTick, PlayerPreferences.bassBoostLevel) {
                    mutableFloatStateOf(PlayerPreferences.bassBoostLevel.toFloat())
                }
                SliderSettingsEntry(
                    title = stringResource(R.string.bass_boost_level),
                    text = "${(bassLevel / 10f).roundToInt()}%",
                    state = bassLevel,
                    onSlide = { bassLevel = it },
                    onSlideComplete = {
                        PlayerPreferences.bassBoostLevel = bassLevel.roundToInt()
                        refreshTick++
                    },
                    toDisplay = { "${(it / 10f).roundToInt()}%" },
                    range = 0f..1000f
                )
            }

            SwitchSettingsEntry(
                title = stringResource(R.string.bass_reducer),
                text = stringResource(R.string.bass_reducer_description),
                isChecked = PlayerPreferences.bassReducer,
                onCheckedChange = { enabled ->
                    PlayerPreferences.bassReducer = enabled
                    if (enabled) PlayerPreferences.bassBoost = false
                    refreshTick++
                }
            )
            AnimatedVisibility(visible = PlayerPreferences.bassReducer) {
                var reducerLevel by remember(refreshTick, PlayerPreferences.bassReducerLevel) {
                    mutableFloatStateOf(PlayerPreferences.bassReducerLevel.toFloat())
                }
                SliderSettingsEntry(
                    title = stringResource(R.string.bass_reducer_level),
                    text = "-${(reducerLevel / 100f).roundToInt()} dB",
                    state = reducerLevel,
                    onSlide = { reducerLevel = it },
                    onSlideComplete = {
                        PlayerPreferences.bassReducerLevel = reducerLevel.roundToInt()
                        refreshTick++
                    },
                    toDisplay = { "-${(it / 100f).roundToInt()} dB" },
                    range = 0f..1000f
                )
            }

            SwitchSettingsEntry(
                title = stringResource(R.string.treble_boost),
                text = stringResource(R.string.treble_boost_description),
                isChecked = PlayerPreferences.trebleBoost,
                onCheckedChange = { enabled ->
                    PlayerPreferences.trebleBoost = enabled
                    refreshTick++
                }
            )
            AnimatedVisibility(visible = PlayerPreferences.trebleBoost) {
                var trebleLevel by remember(refreshTick, PlayerPreferences.trebleBoostLevel) {
                    mutableFloatStateOf(PlayerPreferences.trebleBoostLevel.toFloat())
                }
                SliderSettingsEntry(
                    title = stringResource(R.string.treble_boost_level),
                    text = "+${(trebleLevel / 100f).roundToInt()} dB",
                    state = trebleLevel,
                    onSlide = { trebleLevel = it },
                    onSlideComplete = {
                        PlayerPreferences.trebleBoostLevel = trebleLevel.roundToInt()
                        refreshTick++
                    },
                    toDisplay = { "+${(it / 100f).roundToInt()} dB" },
                    range = 0f..1000f
                )
            }
        }

        SettingsGroup(title = stringResource(R.string.spatial_and_stereo)) {
            SwitchSettingsEntry(
                title = stringResource(R.string.spatial_audio_3d),
                text = stringResource(R.string.spatial_audio_not_supported),
                isChecked = PlayerPreferences.virtualizerEnabled,
                onCheckedChange = { enabled ->
                    PlayerPreferences.virtualizerEnabled = enabled
                    if (enabled) PlayerPreferences.monoAudio = false
                    refreshTick++
                }
            )
            SwitchSettingsEntry(
                title = stringResource(R.string.double_atmos),
                text = stringResource(R.string.spatial_audio_not_supported),
                isChecked = PlayerPreferences.doubleAtmosEnabled,
                onCheckedChange = { enabled ->
                    PlayerPreferences.doubleAtmosEnabled = enabled
                    refreshTick++
                }
            )
            SwitchSettingsEntry(
                title = stringResource(R.string.mono_audio),
                text = stringResource(R.string.mono_audio_description),
                isChecked = PlayerPreferences.monoAudio,
                onCheckedChange = { enabled ->
                    PlayerPreferences.monoAudio = enabled
                    if (enabled) PlayerPreferences.virtualizerEnabled = false
                    refreshTick++
                }
            )

            var balance by remember(refreshTick, PlayerPreferences.stereoBalance) {
                mutableFloatStateOf(PlayerPreferences.stereoBalance)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicText(
                        text = stringResource(R.string.stereo_balance),
                        style = typography.xs.semiBold.copy(color = colorPalette.text)
                    )
                    Button(
                        onClick = {
                            balance = 0f
                            PlayerPreferences.stereoBalance = 0f
                            refreshTick++
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colorPalette.background2,
                            contentColor = colorPalette.text
                        )
                    ) {
                        Text(text = stringResource(R.string.equalizer_center))
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Slider(
                    state = balance,
                    setState = { balance = it },
                    onSlideComplete = {
                        PlayerPreferences.stereoBalance = if (abs(balance) < 0.05f) 0f else balance
                        balance = PlayerPreferences.stereoBalance
                        refreshTick++
                    },
                    range = -1f..1f
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    BasicText(
                        text = "L",
                        style = typography.xxs.copy(color = colorPalette.text, textAlign = TextAlign.Start)
                    )
                    BasicText(
                        text = "${(balance * 100).roundToInt()}%",
                        style = typography.xxs.copy(color = colorPalette.textSecondary, textAlign = TextAlign.Center)
                    )
                    BasicText(
                        text = "R",
                        style = typography.xxs.copy(color = colorPalette.text, textAlign = TextAlign.End)
                    )
                }
            }

            EnumValueSelectorSettingsEntry(
                title = stringResource(R.string.reverb),
                selectedValue = PlayerPreferences.reverb,
                onValueSelect = {
                    PlayerPreferences.reverb = it
                    refreshTick++
                },
                valueText = { it.displayName() }
            )
        }

        SettingsGroup(title = stringResource(R.string.playback_and_dynamics)) {
            var speed by remember(refreshTick, PlayerPreferences.speed) {
                mutableFloatStateOf(PlayerPreferences.speed)
            }
            SliderSettingsEntry(
                title = stringResource(R.string.playback_speed),
                text = "%.2fx".format(speed),
                state = speed,
                onSlide = { speed = it },
                onSlideComplete = {
                    PlayerPreferences.speed = speed
                    refreshTick++
                },
                toDisplay = { "%.2fx".format(it) },
                range = 0.5f..2.0f,
                steps = 29
            )

            var pitch by remember(refreshTick, PlayerPreferences.pitch) {
                mutableFloatStateOf(PlayerPreferences.pitch)
            }
            SliderSettingsEntry(
                title = stringResource(R.string.playback_pitch),
                text = "%.2fx".format(pitch),
                state = pitch,
                onSlide = { pitch = it },
                onSlideComplete = {
                    PlayerPreferences.pitch = pitch
                    refreshTick++
                },
                toDisplay = { "%.2fx".format(it) },
                range = 0.5f..2.0f,
                steps = 29
            )

            SwitchSettingsEntry(
                title = stringResource(R.string.loudness_normalization),
                text = stringResource(R.string.loudness_normalization_description),
                isChecked = PlayerPreferences.volumeNormalization,
                onCheckedChange = {
                    PlayerPreferences.volumeNormalization = it
                    refreshTick++
                }
            )
            SwitchSettingsEntry(
                title = stringResource(R.string.skip_silence),
                text = stringResource(R.string.skip_silence_description),
                isChecked = PlayerPreferences.skipSilence,
                onCheckedChange = {
                    PlayerPreferences.skipSilence = it
                    refreshTick++
                }
            )
            var crossfade by remember(refreshTick, PlayerPreferences.crossfadeDuration) {
                mutableFloatStateOf(PlayerPreferences.crossfadeDuration.toFloat())
            }
            SliderSettingsEntry(
                title = stringResource(R.string.crossfade),
                text = "${crossfade.roundToInt()} s",
                state = crossfade,
                onSlide = { crossfade = it },
                onSlideComplete = {
                    PlayerPreferences.crossfadeDuration = crossfade.roundToInt()
                    refreshTick++
                },
                toDisplay = { "${it.roundToInt()} s" },
                range = 0f..12f,
                steps = 11
            )
            SettingsEntry(
                title = stringResource(R.string.system_equalizer),
                text = stringResource(R.string.equalizer_description),
                onClick = launchSystemEqualizer
            )
        }
    }
}
