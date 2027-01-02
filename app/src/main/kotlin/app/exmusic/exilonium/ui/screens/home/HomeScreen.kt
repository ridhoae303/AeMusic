package app.exmusic.exilonium.ui.screens.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection.Companion.Down
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection.Companion.Up
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.IntOffset
import app.exmusic.compose.persist.PersistMapCleanup
import app.exmusic.compose.routing.RouteHandler
import app.exmusic.exilonium.R
import app.exmusic.exilonium.models.toUiMood
import app.exmusic.exilonium.ui.components.themed.HomeNavigationScaffold
import app.exmusic.exilonium.ui.screens.GlobalRoutes
import app.exmusic.exilonium.ui.screens.Route
import app.exmusic.exilonium.ui.screens.albumRoute
import app.exmusic.exilonium.ui.screens.artistRoute
import app.exmusic.exilonium.ui.screens.builtInPlaylistRoute
import app.exmusic.exilonium.ui.screens.builtinplaylist.BuiltInPlaylistScreen
import app.exmusic.exilonium.ui.screens.localPlaylistRoute
import app.exmusic.exilonium.ui.screens.localplaylist.LocalPlaylistScreen
import app.exmusic.exilonium.ui.screens.mood.MoodScreen
import app.exmusic.exilonium.ui.screens.mood.MoreAlbumsScreen
import app.exmusic.exilonium.ui.screens.mood.MoreMoodsScreen
import app.exmusic.exilonium.ui.screens.moodRoute
import app.exmusic.exilonium.ui.screens.pipedPlaylistRoute
import app.exmusic.exilonium.ui.screens.playlistRoute
import app.exmusic.exilonium.ui.screens.profileRoute
import app.exmusic.exilonium.ui.screens.wrapper.WrapperScreen
import app.exmusic.exilonium.ui.screens.searchRoute
import app.exmusic.exilonium.ui.screens.settingsRoute

private val moreMoodsRoute = app.exmusic.compose.routing.Route0("moreMoodsRoute")
private val moreAlbumsRoute = app.exmusic.compose.routing.Route0("moreAlbumsRoute")

@Route
@Composable
fun HomeScreen() {
    val saveableStateHolder = rememberSaveableStateHolder()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }

    var openSettings by remember { mutableStateOf<() -> Unit>({}) }
    var openProfile by remember { mutableStateOf<() -> Unit>({}) }
    var returnToHomeTabs by remember { mutableStateOf<() -> Unit>({}) }

    PersistMapCleanup("home/")

    HomeNavigationScaffold(
        tabIndex = selectedTabIndex.coerceIn(0, 6),
        onTabChange = {
            returnToHomeTabs()
            focusManager.clearFocus()
            keyboardController?.hide()
            selectedTabIndex = it
        },
        onSettingsClick = { openSettings() },
        onProfileClick = { openProfile() },
        tabColumnContent = {
            tab(0, R.string.home, R.drawable.home, canHide = false)
            tab(1, R.string.songs, R.drawable.musical_notes)
            tab(2, R.string.playlists, R.drawable.playlist)
            tab(3, R.string.artists, R.drawable.person)
            tab(4, R.string.albums, R.drawable.disc)
            tab(5, R.string.wrapper, R.drawable.sparkles)
            tab(6, R.string.local, R.drawable.download)
        }
    ) {
        RouteHandler {
            val settingsAction = remember { { settingsRoute() } }
            val profileAction = remember { { profileRoute() } }
            val homeTabsAction = remember { { replace(null) } }
            SideEffect {
                openSettings = settingsAction
                openProfile = profileAction
                returnToHomeTabs = homeTabsAction
            }

            GlobalRoutes()

            localPlaylistRoute { playlistId ->
                LocalPlaylistScreen(playlistId = playlistId)
            }

            builtInPlaylistRoute { builtInPlaylist ->
                BuiltInPlaylistScreen(builtInPlaylist = builtInPlaylist)
            }

            moodRoute { mood ->
                MoodScreen(mood = mood)
            }

            moreMoodsRoute {
                MoreMoodsScreen()
            }

            moreAlbumsRoute {
                MoreAlbumsScreen()
            }

            Content {
                AnimatedContent(
                    targetState = selectedTabIndex.coerceIn(0, 6),
                    transitionSpec = {
                        val direction = if (targetState > initialState) Up else Down
                        val animation = spring(
                            dampingRatio = 0.92f,
                            stiffness = Spring.StiffnessMediumLow,
                            visibilityThreshold = IntOffset.VisibilityThreshold
                        )
                        ContentTransform(
                            targetContentEnter = slideIntoContainer(direction, animation) + fadeIn(),
                            initialContentExit = slideOutOfContainer(direction, animation) + fadeOut(),
                            sizeTransform = null
                        )
                    },
                    label = "home_tab_content",
                    modifier = Modifier.fillMaxSize()
                ) { currentTabIndex ->
                    val transitionRunning = transition.isRunning
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(transitionRunning) {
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
                        saveableStateHolder.SaveableStateProvider(key = currentTabIndex) {
                            val onSearchClick = { searchRoute("") }
                            when (currentTabIndex) {
                                0 -> QuickPicks(
                                    onAlbumClick = { albumRoute(it.key) },
                                    onArtistClick = { artistRoute(it.key) },
                                    onPlaylistClick = {
                                        playlistRoute(
                                            p0 = it.key,
                                            p1 = null,
                                            p2 = null,
                                            p3 = it.channel?.name == "YouTube Music"
                                        )
                                    },
                                    onMoodClick = { mood -> moodRoute(mood.toUiMood()) },
                                    onNewReleaseAlbumClick = { albumRoute(it) },
                                    onMoreMoodsClick = { moreMoodsRoute() },
                                    onMoreAlbumsClick = { moreAlbumsRoute() },
                                    onBrowsePlaylistClick = { playlistRoute(it, null, null, true) },
                                    onSearchClick = onSearchClick
                                )

                                1 -> HomeSongs(
                                    onSearchClick = onSearchClick
                                )

                                2 -> HomePlaylists(
                                    onBuiltInPlaylist = { builtInPlaylistRoute(it) },
                                    onPlaylistClick = { localPlaylistRoute(it.id) },
                                    onPipedPlaylistClick = { session, playlist ->
                                        pipedPlaylistRoute(
                                            p0 = session.apiBaseUrl.toString(),
                                            p1 = session.token,
                                            p2 = playlist.id.toString()
                                        )
                                    },
                                    onSearchClick = onSearchClick
                                )

                                3 -> HomeArtistList(
                                    onArtistClick = { artistRoute(it.id) },
                                    onSearchClick = onSearchClick
                                )

                                4 -> HomeAlbums(
                                    onAlbumClick = { albumRoute(it.id) },
                                    onSearchClick = onSearchClick
                                )

                                5 -> WrapperScreen(onOpenProfile = profileAction)

                                6 -> HomeLocalSongs(
                                    onSearchClick = onSearchClick
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
