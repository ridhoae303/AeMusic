package app.exmusic.exilonium.ui.components.themed

import android.os.Parcelable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.remember
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.exilonium.LocalPlayerAwareWindowInsets
import app.exmusic.exilonium.R
import app.exmusic.exilonium.ui.screens.settings.SwitchSettingsEntry
import app.exmusic.exilonium.utils.color
import app.exmusic.exilonium.utils.center
import app.exmusic.exilonium.utils.performDragStartHaptic
import app.exmusic.exilonium.utils.performTickHaptic
import app.exmusic.exilonium.utils.rememberHapticFeedback
import app.exmusic.exilonium.utils.semiBold
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.parcelize.IgnoredOnParcel
import kotlinx.parcelize.Parcelize
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

class TabsBuilder @PublishedApi internal constructor() {
    companion object {
        @Composable
        inline fun rememberTabs(crossinline content: TabsBuilder.() -> Unit) = remember {
            TabsBuilder().apply(content).tabs.values.toImmutableList()
        }
    }

    @PublishedApi
    internal val tabs = mutableMapOf<String, Tab>()

    fun tab(
        key: Int,
        @StringRes title: Int,
        @DrawableRes icon: Int,
        canHide: Boolean = true
    ): Tab = tab(key.toString(), title, icon, canHide)

    fun tab(
        key: String,
        @StringRes title: Int,
        @DrawableRes icon: Int,
        canHide: Boolean = true
    ): Tab {
        require(key.isNotBlank()) { "key cannot be blank" }
        require(!tabs.containsKey(key)) { "key already exists" }
        require(icon != 0) { "icon is 0" }
        val ret = Tab.ResourcesTab(key, title, icon, canHide)
        tabs += key to ret
        return ret
    }

    fun tab(
        key: Int,
        title: String,
        @DrawableRes icon: Int,
        canHide: Boolean = true
    ): Tab = tab(key.toString(), title, icon, canHide)

    fun tab(
        key: String,
        title: String,
        @DrawableRes icon: Int,
        canHide: Boolean = true
    ): Tab {
        require(key.isNotBlank()) { "key cannot be blank" }
        require(title.isNotBlank()) { "title cannot be blank" }
        require(!tabs.containsKey(key)) { "key already exists" }
        require(icon != 0) { "icon is 0" }
        val ret = Tab.StaticTab(key, title, icon, canHide)
        tabs += key to ret
        return ret
    }
}

@Parcelize
sealed class Tab : Parcelable {
    abstract val key: String

    @IgnoredOnParcel
    abstract val title: @Composable () -> String

    @get:DrawableRes
    abstract val icon: Int
    abstract val canHide: Boolean

    data class ResourcesTab(
        override val key: String,
        @param:StringRes private val titleRes: Int,
        @param:DrawableRes override val icon: Int,
        override val canHide: Boolean
    ) : Tab() {
        @IgnoredOnParcel
        override val title: @Composable () -> String = { stringResource(titleRes) }
    }

    data class StaticTab(
        override val key: String,
        private val titleText: String,
        @param:DrawableRes override val icon: Int,
        override val canHide: Boolean
    ) : Tab() {
        @IgnoredOnParcel
        override val title: @Composable () -> String = { titleText }
    }
}

/** A compact, horizontally scrolling tab bar shared by the app's main screens. */
@Composable
inline fun NavigationRail(
    topIconButtonId: Int,
    noinline onTopIconButtonClick: () -> Unit,
    tabIndex: Int,
    crossinline onTabIndexChange: (Int) -> Unit,
    hiddenTabs: ImmutableList<String>,
    crossinline setHiddenTabs: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    tabsEditingTitle: String = stringResource(R.string.tabs),
    includeTopInset: Boolean = true,
    crossinline content: TabsBuilder.() -> Unit
) {
    val (colorPalette, typography) = LocalAppearance.current
    val tabs = TabsBuilder.rememberTabs(content)
    val haptic = rememberHapticFeedback()
    val context = LocalContext.current
    val tabScrollState = rememberScrollState()
    val selectedTabBringIntoView = remember { BringIntoViewRequester() }
    var showSwipeHint by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        snapshotFlow { tabScrollState.maxValue > 0 }.first { it }
        val hintPreferences = context.getSharedPreferences("navigation_hints", android.content.Context.MODE_PRIVATE)
        if (!hintPreferences.getBoolean("swipe_hint_shown", false)) {
            hintPreferences.edit().putBoolean("swipe_hint_shown", true).apply()
            delay(420)
            showSwipeHint = true
            delay(1_850)
            showSwipeHint = false
        }
    }
    LaunchedEffect(tabIndex, tabScrollState.maxValue) {
        androidx.compose.runtime.withFrameNanos { }
        selectedTabBringIntoView.bringIntoView()
    }
    val barSides = if (includeTopInset) WindowInsetsSides.Top + WindowInsetsSides.Horizontal
        else WindowInsetsSides.Horizontal
    val barInsets = LocalPlayerAwareWindowInsets.current.only(barSides).asPaddingValues()

    if (editing) DefaultDialog(
        onDismiss = { editing = false },
        horizontalPadding = 0.dp
    ) {
        BasicText(
            text = tabsEditingTitle,
            style = typography.s.center.semiBold,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
        Spacer(Modifier.height(12.dp))
        LazyColumn {
            items(items = tabs, key = { it.key }) { tab ->
                SwitchSettingsEntry(
                    title = tab.title(),
                    text = null,
                    isChecked = tab.key !in hiddenTabs,
                    onCheckedChange = {
                        if (!it && hiddenTabs.size == tabs.size - 1) return@SwitchSettingsEntry
                        setHiddenTabs(if (it) hiddenTabs - tab.key else hiddenTabs + tab.key)
                    },
                    isEnabled = tab.canHide &&
                        (tab.key in hiddenTabs || hiddenTabs.size < tabs.size - 1)
                )
            }
        }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .background(colorPalette.background1)
                .padding(barInsets)
                .height(64.dp)
                .padding(horizontal = 12.dp)
        ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(colorPalette.background2)
                .clickable {
                    haptic.performTickHaptic()
                    onTopIconButtonClick()
                }
        ) {
            Image(
                painter = painterResource(topIconButtonId),
                contentDescription = null,
                colorFilter = ColorFilter.tint(colorPalette.text),
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(
            modifier = Modifier
                .width(1.dp)
                .height(26.dp)
                .background(colorPalette.background2)
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(tabScrollState)
        ) {
            for (index in tabs.indices) {
                val tab = tabs[index]
                if (index == tabIndex || tab.key !in hiddenTabs) {
                    val selected = index == tabIndex
                    val tint = if (selected) colorPalette.accent else when (index % 3) {
                        0 -> colorPalette.blue
                        1 -> colorPalette.red
                        else -> colorPalette.textSecondary
                    }
                    val container = if (selected) {
                        colorPalette.accent.copy(alpha = if (colorPalette.isDark) 0.22f else 0.12f)
                    } else {
                        androidx.compose.ui.graphics.Color.Transparent
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .then(
                                if (selected) Modifier.bringIntoViewRequester(selectedTabBringIntoView)
                                else Modifier
                            )
                            .height(44.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(container)
                            .combinedClickable(
                                onClick = {
                                    if (!selected) haptic.performTickHaptic()
                                    onTabIndexChange(index)
                                },
                                onLongClick = {
                                    haptic.performDragStartHaptic()
                                    editing = true
                                }
                            )
                            .padding(horizontal = 13.dp, vertical = 10.dp)
                    ) {
                        Image(
                            painter = painterResource(tab.icon),
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(tint),
                            modifier = Modifier.size(18.dp)
                        )
                        BasicText(
                            text = tab.title(),
                            style = typography.xs.semiBold.color(tint),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        }
        AnimatedVisibility(
            visible = showSwipeHint,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-34).dp)
                .zIndex(1f),
            enter = slideInVertically(
                initialOffsetY = { -it },
                animationSpec = tween(260)
            ) + fadeIn(tween(220)),
            exit = slideOutVertically(
                targetOffsetY = { -it },
                animationSpec = tween(240)
            ) + fadeOut(tween(180))
        ) {
            Box(
                modifier = Modifier
                    .background(colorPalette.background1, RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 5.dp)
            ) {
                BasicText(
                    text = stringResource(R.string.top_navigation_swipe_hint),
                    style = typography.xs.color(colorPalette.textSecondary),
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
    }
}
