package app.exmusic.exilonium.ui.components.themed

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection.Companion.Down
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection.Companion.Up
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.exilonium.LocalPlayerAwareWindowInsets
import app.exmusic.exilonium.R
import app.exmusic.exilonium.preferences.UIStatePreferences
import app.exmusic.exilonium.ui.components.screenBackground
import kotlinx.collections.immutable.toImmutableList

@Composable
fun Scaffold(
    key: String,
    topIconButtonId: Int,
    onTopIconButtonClick: () -> Unit,
    tabIndex: Int,
    onTabChange: (Int) -> Unit,
    tabColumnContent: TabsBuilder.() -> Unit,
    modifier: Modifier = Modifier,
    tabsEditingTitle: String = stringResource(R.string.tabs),
    /**
     * Shown below the navigation bar and kept across tab changes, so that whatever it holds does
     * not lose its state - a text field does not lose focus, and the keyboard stays up.
     */
    primaryContent: (@Composable () -> Unit)? = null,
    tabsBelowPrimaryContent: Boolean = false,
    content: @Composable AnimatedVisibilityScope.(Int) -> Unit
) {
    val (colorPalette) = LocalAppearance.current
    var hiddenTabs by UIStatePreferences.mutableTabStateOf(key)
    val windowInsets = LocalPlayerAwareWindowInsets.current
    // The top inset is consumed by the fixed navigation bar. Child screens retain horizontal and
    // bottom insets, but must not add the status-bar inset a second time below the bar.
    val contentInsets = windowInsets.only(
        androidx.compose.foundation.layout.WindowInsetsSides.Horizontal +
            androidx.compose.foundation.layout.WindowInsetsSides.Bottom
    )

    Column(
        modifier = modifier
            .background(colorPalette.screenBackground)
            .fillMaxSize()
    ) {
        if (!tabsBelowPrimaryContent) NavigationRail(
            topIconButtonId = topIconButtonId,
            onTopIconButtonClick = onTopIconButtonClick,
            tabIndex = tabIndex,
            onTabIndexChange = onTabChange,
            hiddenTabs = hiddenTabs,
            setHiddenTabs = { hiddenTabs = it.toImmutableList() },
            tabsEditingTitle = tabsEditingTitle,
            content = tabColumnContent
        )

        CompositionLocalProvider(LocalPlayerAwareWindowInsets provides contentInsets) {
            Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                primaryContent?.invoke()
                if (tabsBelowPrimaryContent) NavigationRail(
                    topIconButtonId = topIconButtonId,
                    onTopIconButtonClick = onTopIconButtonClick,
                    tabIndex = tabIndex,
                    onTabIndexChange = onTabChange,
                    hiddenTabs = hiddenTabs,
                    setHiddenTabs = { hiddenTabs = it.toImmutableList() },
                    tabsEditingTitle = tabsEditingTitle,
                    includeTopInset = false,
                    content = tabColumnContent
                )

                AnimatedContent(
                    targetState = tabIndex,
                    transitionSpec = {
                        val slideDirection = if (targetState > initialState) Up else Down
                        val animationSpec = spring(
                            dampingRatio = 0.9f,
                            stiffness = Spring.StiffnessLow,
                            visibilityThreshold = IntOffset.VisibilityThreshold
                        )

                        ContentTransform(
                            targetContentEnter = slideIntoContainer(slideDirection, animationSpec) +
                                fadeIn(),
                            initialContentExit = slideOutOfContainer(slideDirection, animationSpec) +
                                fadeOut(),
                            sizeTransform = null
                        )
                    },
                    content = { currentTabIndex ->
                        val transitionRunning = transition.isRunning
                        Box(
                            modifier = Modifier.pointerInput(transitionRunning) {
                                if (transitionRunning) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { change ->
                                                change.consume()
                                            }
                                        }
                                    }
                                }
                            }
                        ) {
                            content(currentTabIndex)
                        }
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "scaffold_tab_content"
                )
            }
        }
    }
}
