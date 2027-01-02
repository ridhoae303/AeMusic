@file:Suppress("TooManyFunctions")

package app.exmusic.exilonium.ui.screens.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import app.exmusic.exilonium.ui.components.themed.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.exmusic.compose.persist.PersistMapCleanup
import app.exmusic.compose.routing.RouteHandler
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.exilonium.LocalPlayerAwareWindowInsets
import app.exmusic.exilonium.R
import app.exmusic.exilonium.ui.components.screenBackground
import app.exmusic.exilonium.ui.components.themed.Header
import app.exmusic.exilonium.ui.components.themed.NumberFieldDialog
import app.exmusic.exilonium.ui.components.themed.Scaffold
import app.exmusic.exilonium.ui.components.themed.Slider
import app.exmusic.exilonium.ui.components.themed.Switch
import app.exmusic.exilonium.ui.components.themed.ValueSelectorDialog
import app.exmusic.exilonium.ui.screens.Route
import app.exmusic.exilonium.utils.color
import app.exmusic.exilonium.utils.performTickHaptic
import app.exmusic.exilonium.utils.performToggleHaptic
import kotlinx.coroutines.delay
import app.exmusic.exilonium.utils.rememberHapticFeedback
import app.exmusic.exilonium.utils.secondary
import app.exmusic.exilonium.utils.semiBold
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

object SettingsShortcutState {
    var isOpen by mutableStateOf(false)
    var pendingTab by mutableIntStateOf(-1)
    var pendingFocusItem by mutableStateOf<String?>(null)
    var requestNonce by mutableIntStateOf(0)

    fun request(tab: Int, focusItem: String) {
        pendingTab = tab.coerceIn(0, 7)
        pendingFocusItem = focusItem
        requestNonce++
    }
}

@Route
@Composable
fun SettingsScreen(initialTab: Int = 0, initialFocusItem: String? = null) {
    DisposableEffect(Unit) {
        SettingsShortcutState.isOpen = true
        onDispose { SettingsShortcutState.isOpen = false }
    }
    val saveableStateHolder = rememberSaveableStateHolder()
    val (tabIndex, onTabChanged) = rememberSaveable {
        mutableIntStateOf(initialTab.coerceIn(0, 7))
    }
    var focusedItem by rememberSaveable {
        mutableStateOf(initialFocusItem)
    }
    val shortcutNonce = SettingsShortcutState.requestNonce
    LaunchedEffect(shortcutNonce) {
        val targetTab = SettingsShortcutState.pendingTab
        val targetItem = SettingsShortcutState.pendingFocusItem
        if (targetTab in 0..7 && targetItem != null) {
            onTabChanged(targetTab)
            focusedItem = targetItem
            SettingsShortcutState.pendingTab = -1
            SettingsShortcutState.pendingFocusItem = null
            delay(2_600)
            if (focusedItem == targetItem) focusedItem = null
        }
    }
    LaunchedEffect(initialTab, initialFocusItem) {
        if (initialFocusItem != null) {
            onTabChanged(initialTab.coerceIn(0, 7))
            focusedItem = initialFocusItem
            delay(2_600)
            if (focusedItem == initialFocusItem) focusedItem = null
        }
    }

    PersistMapCleanup("settings/")

    RouteHandler(updateRootRouter = false) {
        Content {
            Scaffold(
                key = "settings",
                topIconButtonId = R.drawable.chevron_back,
                onTopIconButtonClick = pop,
                tabIndex = tabIndex,
                onTabChange = onTabChanged,
                tabColumnContent = {
                    tab(0, R.string.general, R.drawable.shapes, canHide = false)
                    tab(1, R.string.appearance, R.drawable.color_palette, canHide = false)
                    tab(2, R.string.player, R.drawable.play, canHide = false)
                    tab(3, R.string.lyrics, R.drawable.musical_notes, canHide = false)
                    tab(4, R.string.cache, R.drawable.server, canHide = false)
                    tab(5, R.string.database, R.drawable.server, canHide = false)
                    tab(6, R.string.sync, R.drawable.sync, canHide = false)
                    tab(7, R.string.about, R.drawable.information, canHide = false)
                }
            ) { currentTabIndex ->
                saveableStateHolder.SaveableStateProvider(currentTabIndex) {
                    when (currentTabIndex) {
                        0 -> OtherSettings(highlightItem = focusedItem)
                        1 -> AppearanceSettings()
                        2 -> PlayerSettings(highlightItem = focusedItem)
                        3 -> LyricsSettings()
                        4 -> CacheSettings()
                        5 -> DatabaseSettings()
                        6 -> SyncSettings()
                        7 -> About()
                    }
                }
            }
        }
    }
}

@Composable
inline fun <reified T : Enum<T>> EnumValueSelectorSettingsEntry(
    title: String,
    selectedValue: T,
    noinline onValueSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true,
    highlighted: Boolean = false,
    noinline valueText: @Composable (T) -> String = { it.name },
    noinline trailingContent: (@Composable () -> Unit)? = null
) = ValueSelectorSettingsEntry(
    title = title,
    selectedValue = selectedValue,
    values = enumValues<T>().toList().toImmutableList(),
    onValueSelect = onValueSelect,
    modifier = modifier,
    isEnabled = isEnabled,
    highlighted = highlighted,
    valueText = valueText,
    trailingContent = trailingContent
)

@Composable
fun <T> ValueSelectorSettingsEntry(
    title: String,
    selectedValue: T,
    values: ImmutableList<T>,
    onValueSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
    isEnabled: Boolean = true,
    usePadding: Boolean = true,
    highlighted: Boolean = false,
    valueText: @Composable (T) -> String = { it.toString() },
    trailingContent: (@Composable () -> Unit)? = null
) {
    var isShowingDialog by remember { mutableStateOf(false) }

    if (isShowingDialog) ValueSelectorDialog(
        onDismiss = { isShowingDialog = false },
        title = title,
        selectedValue = selectedValue,
        values = values,
        onValueSelect = onValueSelect,
        valueText = valueText
    )

    SettingsEntry(
        modifier = modifier,
        title = title,
        text = text ?: valueText(selectedValue),
        onClick = { isShowingDialog = true },
        isEnabled = isEnabled,
        trailingContent = trailingContent,
        usePadding = usePadding,
        highlighted = highlighted
    )
}

@Composable
fun SwitchSettingsEntry(
    title: String,
    text: String?,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true,
    usePadding: Boolean = true,
    highlighted: Boolean = false
) {
    val haptic = rememberHapticFeedback()
    SettingsEntry(
        modifier = modifier,
        title = title,
        text = text,
        onClick = {
            val next = !isChecked
            haptic.performToggleHaptic(next)
            onCheckedChange(next)
        },
        isEnabled = isEnabled,
        usePadding = usePadding,
        hapticOnClick = false,
        highlighted = highlighted
    ) {
        Switch(isChecked = isChecked)
    }
}

@Composable
fun SliderSettingsEntry(
    title: String,
    text: String,
    state: Float,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onSlide: (Float) -> Unit = { },
    onSlideComplete: () -> Unit = { },
    toDisplay: @Composable (Float) -> String = { it.toString() },
    steps: Int = 0,
    isEnabled: Boolean = true,
    usePadding: Boolean = true,
    showTicks: Boolean = steps != 0
) = Column(modifier = modifier) {
    SettingsEntry(
        title = title,
        text = "$text (${toDisplay(state)})",
        onClick = {},
        isEnabled = isEnabled,
        usePadding = usePadding,
        hapticOnClick = false
    )

    Slider(
        state = state,
        setState = onSlide,
        onSlideComplete = onSlideComplete,
        range = range,
        steps = steps,
        showTicks = showTicks,
        modifier = Modifier
            .height(36.dp)
            .alpha(if (isEnabled) 1f else 0.5f)
            .let { if (usePadding) it.padding(start = 32.dp, end = 16.dp) else it }
            .padding(vertical = 16.dp)
            .fillMaxWidth()
    )
}

@Composable
inline fun IntSettingsEntry(
    title: String,
    text: String,
    currentValue: Int,
    crossinline setValue: (Int) -> Unit,
    range: IntRange,
    modifier: Modifier = Modifier,
    defaultValue: Int = 0,
    isEnabled: Boolean = true,
    usePadding: Boolean = true
) {
    var isShowingDialog by remember { mutableStateOf(false) }

    if (isShowingDialog) NumberFieldDialog(
        onDismiss = { isShowingDialog = false },
        onAccept = {
            setValue(it)
            isShowingDialog = false
        },
        initialValue = currentValue,
        defaultValue = defaultValue,
        convert = { it.toIntOrNull() },
        range = range
    )

    SettingsEntry(
        modifier = modifier,
        title = title,
        text = text,
        onClick = { isShowingDialog = true },
        isEnabled = isEnabled,
        usePadding = usePadding
    )
}

@Composable
fun SettingsEntry(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
    isEnabled: Boolean = true,
    usePadding: Boolean = true,
    hapticOnClick: Boolean = true,
    highlighted: Boolean = false,
    trailingContent: @Composable (() -> Unit)? = null
) {
    val haptic = rememberHapticFeedback()
    val (colorPalette, typography) = LocalAppearance.current
    val glowStrength by animateFloatAsState(
        targetValue = if (highlighted) 1f else 0f,
        animationSpec = if (highlighted) {
            keyframes {
                durationMillis = 2_400
                0f at 0
                1f at 300
                0.35f at 750
                1f at 1_200
                0.35f at 1_650
                0.85f at 2_050
                0f at 2_400
            }
        } else {
            tween(durationMillis = 320)
        },
        label = "settings-shortcut-glow"
    )
    val entryBackground by animateColorAsState(
        targetValue = if (glowStrength > 0f) {
            colorPalette.accent.copy(alpha = 0.14f + 0.24f * glowStrength)
        } else {
            colorPalette.background1
        },
        animationSpec = tween(durationMillis = 180),
        label = "settings-shortcut-highlight"
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(entryBackground)
            .border(
                width = if (glowStrength > 0.02f) 2.dp else 0.dp,
                color = colorPalette.accent.copy(alpha = 0.9f * glowStrength),
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(enabled = isEnabled) {
                if (hapticOnClick) haptic.performTickHaptic()
                onClick()
            }
            .alpha(if (isEnabled) 1f else 0.5f)
            .padding(horizontal = if (usePadding) 16.dp else 12.dp, vertical = 13.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            BasicText(
                text = title,
                style = typography.xs.semiBold.copy(color = colorPalette.text),
                maxLines = 2
            )

            if (text != null) BasicText(
                text = text,
                style = typography.xs.secondary,
                maxLines = 2
            )
        }

        trailingContent?.invoke()
    }
}

@Composable
fun SettingsDescription(
    text: String,
    modifier: Modifier = Modifier,
    important: Boolean = false
) {
    val (colorPalette, typography) = LocalAppearance.current

    BasicText(
        text = text,
        style = if (important) typography.xxs.semiBold.color(colorPalette.red)
        else typography.xxs.secondary,
        modifier = modifier
            .padding(start = 16.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
fun SettingsEntryGroupText(
    title: String,
    modifier: Modifier = Modifier
) {
    val (colorPalette, typography) = LocalAppearance.current

    BasicText(
        text = title,
        style = typography.xs.semiBold.copy(colorPalette.accent),
        modifier = modifier
            .padding(start = 16.dp)
            .padding(horizontal = 16.dp)
            .semantics { text = AnnotatedString(text = title) }
    )
}

@Composable
fun SettingsGroupSpacer(modifier: Modifier = Modifier) = Spacer(modifier = modifier.height(16.dp))

@Composable
fun SettingsCategoryScreen(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    scrollState: ScrollState? = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit
) {
    val (colorPalette, typography) = LocalAppearance.current

    Column(
        modifier = modifier
            .background(colorPalette.screenBackground)
            .fillMaxSize()
            .let { if (scrollState != null) it.verticalScroll(state = scrollState) else it }
            .padding(
                LocalPlayerAwareWindowInsets.current
                    .only(WindowInsetsSides.Vertical + WindowInsetsSides.Horizontal)
                    .asPaddingValues()
            )
    ) {
        Header(title = title) {
            description?.let { description ->
                BasicText(
                    text = description,
                    style = typography.s.secondary
                )
                SettingsGroupSpacer()
            }
        }

        content()
    }
}

@Composable
fun SettingsGroup(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    important: Boolean = false,
    trailingContent: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) = Column(modifier = modifier.fillMaxWidth()) {
    Row {
        Column {
            SettingsEntryGroupText(title = title)

            description?.let { description ->
                SettingsDescription(
                    text = description,
                    important = important
                )
            }
        }

        trailingContent?.let {
            Spacer(Modifier.weight(1f))
            it()
        }
    }

    content()

    SettingsGroupSpacer()
}
