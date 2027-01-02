package app.exmusic.exilonium.ui.screens.search

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import app.exmusic.exilonium.ui.components.themed.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import app.exmusic.compose.persist.PersistMapCleanup
import app.exmusic.compose.routing.RouteHandler
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.exilonium.LocalPlayerAwareWindowInsets
import app.exmusic.exilonium.R
import app.exmusic.exilonium.ui.components.themed.Header
import app.exmusic.exilonium.ui.components.themed.Scaffold
import app.exmusic.exilonium.ui.components.themed.SecondaryTextButton
import app.exmusic.exilonium.ui.screens.GlobalRoutes
import app.exmusic.exilonium.ui.screens.Route
import app.exmusic.exilonium.ui.screens.albumRoute
import app.exmusic.exilonium.ui.screens.artistRoute
import app.exmusic.exilonium.ui.screens.playlistRoute
import app.exmusic.exilonium.utils.align
import app.exmusic.exilonium.utils.medium
import app.exmusic.exilonium.utils.secondary
import io.ktor.http.Url
import kotlinx.coroutines.delay

private const val ONLINE_TAB = 0

@Route
@Composable
fun SearchScreen(
    initialTextInput: String,
    onSearch: (String) -> Unit,
    onViewPlaylist: (String) -> Unit
) {
    val saveableStateHolder = rememberSaveableStateHolder()

    val (tabIndex, onTabChanged) = rememberSaveable { mutableIntStateOf(ONLINE_TAB) }

    val (textFieldValue, onTextFieldValueChanged) = rememberSaveable(
        initialTextInput,
        stateSaver = TextFieldValue.Saver
    ) {
        mutableStateOf(
            TextFieldValue(
                text = initialTextInput,
                selection = TextRange(initialTextInput.length)
            )
        )
    }

    PersistMapCleanup(prefix = "search/")

    RouteHandler {
        GlobalRoutes()

        Content {
            val (colorPalette, typography) = LocalAppearance.current
            val keyboardController = LocalSoftwareKeyboardController.current
            val windowInsets = LocalPlayerAwareWindowInsets.current

            val focusRequester = remember { FocusRequester() }

            LaunchedEffect(Unit) {
                delay(300)
                focusRequester.requestFocus()
            }

            val playlistId = remember(textFieldValue.text) {
                runCatching {
                    Url(textFieldValue.text).takeIf {
                        it.host.endsWith("youtube.com", ignoreCase = true) &&
                            it.segments.lastOrNull()?.equals("playlist", ignoreCase = true) == true
                    }?.parameters?.get("list")
                }.getOrNull()
            }

            Scaffold(
                key = "search",
                topIconButtonId = R.drawable.chevron_back,
                onTopIconButtonClick = pop,
                tabIndex = tabIndex,
                onTabChange = onTabChanged,
                tabColumnContent = {
                    tab(0, R.string.online, R.drawable.globe, canHide = false)
                    tab(1, R.string.library, R.drawable.library)
                },
                // one search bar for every tab, so that switching tabs neither hands the keyboard
                // over to a second text field nor closes it
                primaryContent = {
                    Header(
                        titleContent = {
                            Surface(
                                color = colorPalette.background1,
                                shape = RoundedCornerShape(22.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 16.dp)
                                ) {
                                    Image(
                                        painter = painterResource(R.drawable.search),
                                        contentDescription = null,
                                        colorFilter = ColorFilter.tint(colorPalette.textSecondary),
                                        modifier = Modifier.size(21.dp)
                                    )

                                    @Suppress("DEPRECATION")
                                    BasicTextField(
                                        value = textFieldValue,
                                        onValueChange = onTextFieldValueChanged,
                                        textStyle = typography.xxl.medium.align(TextAlign.Start),
                                        singleLine = true,
                                        maxLines = 1,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(
                                            onSearch = {
                                                if (tabIndex == ONLINE_TAB &&
                                                    textFieldValue.text.isNotEmpty()
                                                ) onSearch(textFieldValue.text)
                                                else keyboardController?.hide()
                                            }
                                        ),
                                        cursorBrush = SolidColor(colorPalette.text),
                                        decorationBox = { innerTextField ->
                                            Box(contentAlignment = Alignment.CenterStart) {
                                                val placeholderAlpha = animateFloatAsState(
                                                    targetValue = if (textFieldValue.text.isEmpty()) 1f else 0f,
                                                    animationSpec = tween(durationMillis = 300),
                                                    label = "search_placeholder_alpha"
                                                ).value
                                                if (placeholderAlpha > 0f) {
                                                    BasicText(
                                                        text = stringResource(R.string.search_placeholder),
                                                        maxLines = 1,
                                                        style = typography.xxl.secondary,
                                                        modifier = Modifier.graphicsLayer {
                                                            alpha = placeholderAlpha
                                                        }
                                                    )
                                                }

                                                innerTextField()
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .focusRequester(focusRequester)
                                    )

                                    if (playlistId != null) {
                                        val isAlbum = playlistId.startsWith("OLAK5uy_")
                                        SecondaryTextButton(
                                            text = if (isAlbum) stringResource(R.string.view_album)
                                            else stringResource(R.string.view_playlist),
                                            onClick = { onViewPlaylist(textFieldValue.text) }
                                        )
                                    }

                                    if (textFieldValue.text.isNotEmpty()) SecondaryTextButton(
                                        text = stringResource(R.string.clear),
                                        onClick = { onTextFieldValueChanged(TextFieldValue()) }
                                    )
                                }
                            }
                        },
                        actionsContent = {},
                        modifier = Modifier.padding(
                            windowInsets
                                .only(WindowInsetsSides.Horizontal)
                                .asPaddingValues()
                        )
                    )
                },
                tabsBelowPrimaryContent = true,
                // the keyboard shortens the screen instead of covering the end of it, so that the
                // results stop where it starts rather than being laid out underneath it
                modifier = Modifier.imePadding()
            ) { currentTabIndex ->
                // The scaffold navigation bar consumes the top inset; the search content keeps
                // only its horizontal and bottom insets. The keyboard is handled by imePadding.
                CompositionLocalProvider(
                    LocalPlayerAwareWindowInsets provides windowInsets
                        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                        .exclude(WindowInsets.ime)
                ) {
                    saveableStateHolder.SaveableStateProvider(currentTabIndex) {
                        when (currentTabIndex) {
                            ONLINE_TAB -> OnlineSearch(
                                textFieldValue = textFieldValue,
                                onTextFieldValueChange = onTextFieldValueChanged,
                                onSearch = onSearch,
                                onAlbumClick = { albumRoute(it) },
                                onArtistClick = { artistRoute(it) },
                                onPlaylistClick = { playlistRoute(it, null, null, false) }
                            )

                            1 -> LocalSongSearch(textFieldValue = textFieldValue)
                        }
                    }
                }
            }
        }
    }
}
