package app.exmusic.exilonium

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.provider.MediaStore
import android.util.Log
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.exmusic.compose.persist.LocalPersistMap
import app.exmusic.core.ui.Darkness
import app.exmusic.core.ui.Dimensions
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.core.ui.SystemBarAppearance
import app.exmusic.core.ui.amoled
import app.exmusic.core.ui.asMaterialTypography
import app.exmusic.core.ui.appearance
import app.exmusic.core.ui.rippleConfiguration
import app.exmusic.core.ui.shimmerTheme
import app.exmusic.core.ui.utils.activityIntentBundle
import app.exmusic.core.ui.utils.songBundle
import app.exmusic.exilonium.auth.SpotifyPlaylistAccess
import app.exmusic.exilonium.preferences.AppearancePreferences
import app.exmusic.exilonium.preferences.DataPreferences
import app.exmusic.exilonium.service.PlayerService
import app.exmusic.exilonium.service.downloadState
import app.exmusic.exilonium.service.downloadProgress
import app.exmusic.exilonium.ui.components.BottomSheetMenu
import app.exmusic.exilonium.ui.components.UpdateDialog
import app.exmusic.exilonium.ui.components.rememberBottomSheetState
import app.exmusic.exilonium.ui.components.themed.LinearProgressIndicator
import app.exmusic.exilonium.ui.modifiers.auroraGlow
import app.exmusic.exilonium.ui.screens.albumRoute
import app.exmusic.exilonium.ui.screens.artistRoute
import app.exmusic.exilonium.ui.screens.home.HomeScreen
import app.exmusic.exilonium.ui.screens.player.Player
import app.exmusic.exilonium.ui.screens.player.Thumbnail
import app.exmusic.exilonium.ui.screens.playlistRoute
import app.exmusic.exilonium.ui.screens.searchResultRoute
import app.exmusic.exilonium.ui.screens.settings.VersionCheckWorker
import app.exmusic.exilonium.ui.screens.settingsRoute
import app.exmusic.exilonium.utils.DisposableListener
import app.exmusic.exilonium.utils.KeyedContent
import app.exmusic.exilonium.utils.LocalMonetCompat
import app.exmusic.exilonium.utils.asMediaItem
import app.exmusic.exilonium.utils.collectProvidedBitmapAsState
import app.exmusic.exilonium.utils.forcePlay
import app.exmusic.exilonium.utils.intent
import app.exmusic.exilonium.utils.isInPip
import app.exmusic.exilonium.utils.maybeEnterPip
import app.exmusic.exilonium.utils.maybeExitPip
import app.exmusic.exilonium.utils.setDefaultPalette
import app.exmusic.exilonium.utils.shouldBePlaying
import app.exmusic.exilonium.utils.toast
import app.exmusic.exilonium.utils.withStoredAppLocale
import app.exmusic.providers.innertube.Innertube
import app.exmusic.providers.innertube.models.NavigationEndpoint
import app.exmusic.providers.innertube.models.bodies.BrowseBody
import app.exmusic.providers.innertube.requests.playlistPage
import app.exmusic.providers.innertube.requests.song
import com.kieronquinn.monetcompat.core.MonetActivityAccessException
import com.kieronquinn.monetcompat.core.MonetCompat
import com.kieronquinn.monetcompat.interfaces.MonetColorsChangedListener
import com.ridhoae303.touchfx.TouchEvent
import com.valentinilk.shimmer.LocalShimmerTheme
import dev.kdrag0n.monet.theme.ColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "MainActivity"
const val EXTRA_OPEN_PLAYER = "app.exmusic.exilonium.extra.OPEN_PLAYER"
private val FIRST_URL_REGEX by lazy { Regex("""https?://\S+""") }

// Viewmodel in order to avoid recreating the entire Player state (WORKAROUND)
class MainViewModel : ViewModel() {
    var binder: PlayerService.Binder? by mutableStateOf(null)

    suspend fun awaitBinder(): PlayerService.Binder =
        binder ?: snapshotFlow { binder }.filterNotNull().first()
}

@Suppress("TooManyFunctions")
class MainActivity : ComponentActivity(), MonetColorsChangedListener {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withStoredAppLocale())
    }

    private val vm: MainViewModel by viewModels()
    private var openPlayerRequested by mutableStateOf(false)

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (service is PlayerService.Binder) vm.binder = service
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            vm.binder = null
            // Try to rebind, otherwise fail
            unbindService(this)
            bindService(intent<PlayerService>(), this, BIND_AUTO_CREATE)
        }
    }

    private var _monet: MonetCompat? by mutableStateOf(null)
    val monet get() = _monet ?: throw MonetActivityAccessException()

    override fun onStart() {
        super.onStart()
        bindService(intent<PlayerService>(), serviceConnection, BIND_AUTO_CREATE)
        if (DataPreferences.versionCheckPeriod.period != null) {
            VersionCheckWorker.checkNow(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)

        MonetCompat.setup(this)
        _monet = MonetCompat.getInstance()
        monet.setDefaultPalette()
        monet.addMonetColorsChangedListener(
            listener = this,
            notifySelf = false
        )
        monet.updateMonetColors()
        setContent()
        TouchEvent.setTouchEffectsEnabled(AppearancePreferences.touchEffectsEnabled)
        TouchEvent.installTouchEffectsAfterSetContentView(this)

        intent?.let { handleIntent(it) }
        addOnNewIntentListener(::handleIntent)
    }

    @Composable
    fun AppWrapper(
        modifier: Modifier = Modifier,
        content: @Composable BoxWithConstraintsScope.() -> Unit
    ) = with(AppearancePreferences) {
        val sampleBitmap = vm.binder.collectProvidedBitmapAsState()
        val appearance = appearance(
            source = colorSource,
            mode = colorMode,
            darkness = darkness,
            fontFamily = fontFamily,
            materialAccentColor = Color(monet.getAccentColor(this@MainActivity)),
            sampleBitmap = sampleBitmap,
            applyFontPadding = applyFontPadding,
            thumbnailRoundness = thumbnailRoundness.dp
        )

        SystemBarAppearance(palette = appearance.colorPalette)

        BoxWithConstraints(
            modifier = Modifier
                // Paint behind display cutouts as well, so rounded-corner screenshot gaps do not show black.
                .background(appearance.colorPalette.background0)
                .auroraGlow(appearance.colorPalette)
                .then(modifier)
                .fillMaxSize()
        ) {
            CompositionLocalProvider(
                LocalAppearance provides appearance,
                LocalPlayerServiceBinder provides vm.binder,
                LocalCredentialManager provides Dependencies.credentialManager,
                LocalIndication provides rippleConfiguration(appearance = appearance),
                LocalShimmerTheme provides shimmerTheme(),
                LocalLayoutDirection provides if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                    LayoutDirection.Rtl
                } else {
                    LayoutDirection.Ltr
                },
                LocalPersistMap provides Dependencies.application.persistMap,
                LocalMonetCompat provides monet
            ) {
                val palette = appearance.colorPalette
                val materialColorScheme = if (palette.isDark) {
                    darkColorScheme(
                        primary = palette.accent,
                        onPrimary = palette.onAccent,
                        primaryContainer = palette.background2,
                        onPrimaryContainer = palette.text,
                        secondary = palette.blue,
                        onSecondary = Color.White,
                        secondaryContainer = palette.background2,
                        onSecondaryContainer = palette.text,
                        tertiary = palette.yellow,
                        onTertiary = Color.Black,
                        tertiaryContainer = palette.background2,
                        onTertiaryContainer = palette.text,
                        background = palette.background0,
                        onBackground = palette.text,
                        surface = palette.background1,
                        onSurface = palette.text,
                        surfaceVariant = palette.background2,
                        onSurfaceVariant = palette.textSecondary,
                        outline = palette.textDisabled,
                        outlineVariant = palette.textDisabled.copy(alpha = 0.55f),
                        error = palette.red,
                        onError = Color.White,
                        errorContainer = palette.red.copy(alpha = 0.18f),
                        onErrorContainer = palette.text,
                        inversePrimary = palette.accent,
                        inverseSurface = palette.text,
                        inverseOnSurface = palette.background0,
                        scrim = Color.Black.copy(alpha = 0.48f),
                        surfaceTint = palette.accent,
                        surfaceDim = palette.background0,
                        surfaceBright = palette.background2,
                        surfaceContainerLowest = palette.background0,
                        surfaceContainerLow = palette.background1,
                        surfaceContainer = palette.background1,
                        surfaceContainerHigh = palette.background2,
                        surfaceContainerHighest = palette.background2
                    )
                } else {
                    lightColorScheme(
                        primary = palette.accent,
                        onPrimary = palette.onAccent,
                        primaryContainer = palette.background2,
                        onPrimaryContainer = palette.text,
                        secondary = palette.blue,
                        onSecondary = Color.White,
                        secondaryContainer = palette.background2,
                        onSecondaryContainer = palette.text,
                        tertiary = palette.yellow,
                        onTertiary = Color.Black,
                        tertiaryContainer = palette.background2,
                        onTertiaryContainer = palette.text,
                        background = palette.background0,
                        onBackground = palette.text,
                        surface = palette.background1,
                        onSurface = palette.text,
                        surfaceVariant = palette.background2,
                        onSurfaceVariant = palette.textSecondary,
                        outline = palette.textDisabled,
                        outlineVariant = palette.textDisabled.copy(alpha = 0.55f),
                        error = palette.red,
                        onError = Color.White,
                        errorContainer = palette.red.copy(alpha = 0.18f),
                        onErrorContainer = palette.text,
                        inversePrimary = palette.accent,
                        inverseSurface = palette.text,
                        inverseOnSurface = palette.background0,
                        scrim = Color.Black.copy(alpha = 0.48f),
                        surfaceTint = palette.accent,
                        surfaceDim = palette.background0,
                        surfaceBright = palette.background2,
                        surfaceContainerLowest = palette.background0,
                        surfaceContainerLow = palette.background1,
                        surfaceContainer = palette.background1,
                        surfaceContainerHigh = palette.background2,
                        surfaceContainerHighest = palette.background2
                    )
                }

                @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                MaterialTheme(
                    colorScheme = materialColorScheme,
                    typography = appearance.typography.asMaterialTypography(),
                    motionScheme = MotionScheme.expressive()
                ) {
                    content()
                }
            }
        }
    }

    @Suppress("CyclomaticComplexMethod")
    @OptIn(ExperimentalLayoutApi::class)
    fun setContent() = setContent {
        val windowInsets = WindowInsets.systemBars

        AppWrapper(
            modifier = Modifier.padding(
                WindowInsets
                    .displayCutout
                    .only(WindowInsetsSides.Horizontal)
                    .asPaddingValues()
            )
        ) {
            val density = LocalDensity.current
            val bottomDp = with(density) { windowInsets.getBottom(density).toDp() }

            val imeVisible = WindowInsets.isImeVisible
            val imeBottomDp = with(density) { WindowInsets.ime.getBottom(density).toDp() }
            val animatedBottomDp by animateDpAsState(
                targetValue = if (imeVisible) 0.dp else bottomDp,
                label = ""
            )

            val playerBottomSheetState = rememberBottomSheetState(
                key = vm.binder,
                dismissedBound = 0.dp,
                collapsedBound = Dimensions.items.collapsedPlayerHeight + bottomDp,
                expandedBound = maxHeight
            )

            LaunchedEffect(openPlayerRequested, vm.binder) {
                if (openPlayerRequested && vm.binder != null) {
                    playerBottomSheetState.expandSoft()
                    openPlayerRequested = false
                }
            }

            LaunchedEffect(Dependencies.initialQueueItem) {
                if (Dependencies.initialQueueItem != null && playerBottomSheetState.dismissed) {
                    playerBottomSheetState.collapseInstant()
                }
            }

            val playerAwareWindowInsets = remember(
                bottomDp,
                animatedBottomDp,
                playerBottomSheetState.value,
                imeVisible,
                imeBottomDp
            ) {
                val bottom =
                    if (imeVisible) imeBottomDp.coerceAtLeast(playerBottomSheetState.value)
                    else playerBottomSheetState.value.coerceIn(
                        animatedBottomDp..playerBottomSheetState.collapsedBound
                    )

                windowInsets
                    .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
                    .add(WindowInsets(bottom = bottom))
            }

            val pip = isInPip(
                onChange = {
                    if (!it || vm.binder?.player?.shouldBePlaying != true) return@isInPip
                    playerBottomSheetState.expandSoft()
                }
            )

            KeyedContent(state = pip) { currentPip ->
                if (currentPip) Thumbnail(
                    isShowingLyrics = true,
                    onShowLyrics = { },
                    onOpenDialog = { },
                    likedAt = null,
                    setLikedAt = { },
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds,
                    shouldShowSynchronizedLyrics = true,
                    setShouldShowSynchronizedLyrics = { },
                    showLyricsControls = false
                ) else CompositionLocalProvider(
                    LocalPlayerAwareWindowInsets provides playerAwareWindowInsets
                ) {
                    val isDownloading by downloadState.collectAsState()
                    val precacheProgress by downloadProgress.collectAsState()

                    Box {
                        HomeScreen()
                    }

                    AnimatedVisibility(
                        visible = isDownloading,
                        modifier = Modifier.padding(playerAwareWindowInsets.asPaddingValues())
                    ) {
                        LinearProgressIndicator(
                            progress = precacheProgress,
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                        )
                    }

                    CompositionLocalProvider(
                        LocalAppearance provides LocalAppearance.current.let {
                            if (it.colorPalette.isDark && AppearancePreferences.darkness == Darkness.AMOLED) {
                                it.copy(colorPalette = it.colorPalette.amoled())
                            } else it
                        }
                    ) {
                        Player(
                            layoutState = playerBottomSheetState,
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }

                    BottomSheetMenu(
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )

                    UpdateDialog()
                }
            }

            vm.binder?.player.DisposableListener {
                object : Player.Listener {
                    override fun onMediaItemTransition(
                        mediaItem: MediaItem?,
                        reason: Int
                    ) = when {
                        mediaItem == null -> {
                            maybeExitPip()
                            playerBottomSheetState.dismissSoft()
                        }

                        reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                            mediaItem.mediaMetadata.extras?.songBundle?.isFromPersistentQueue != true -> {
                            if (AppearancePreferences.openPlayer) playerBottomSheetState.expandSoft()
                            else Unit
                        }

                        playerBottomSheetState.dismissed -> playerBottomSheetState.collapseSoft()

                        else -> Unit
                    }
                }
            }
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun handleIntent(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)) {
            intent.removeExtra(EXTRA_OPEN_PLAYER)
            openPlayerRequested = true
        }
        val action = intent.action ?: return
        val extras = intent.extras?.activityIntentBundle
        val data = intent.data
        val text = extras?.text

        if (action == Intent.ACTION_VIEW && data?.let {
                it.scheme == "exmusic" && it.host == "spotify-callback"
            } == true) {
            intent.data = null
            lifecycleScope.launch {
                runCatching { SpotifyPlaylistAccess.finishAuthorization(this@MainActivity, data) }
                    .onSuccess { toast(getString(R.string.spotify_connected)) }
                    .onFailure { toast(it.message ?: getString(R.string.spotify_sign_in_failed)) }
            }
            return
        }

        if (action == Intent.ACTION_VIEW || action == Intent.ACTION_SEND) {
            intent.data = null
            extras?.text = null
        }

        lifecycleScope.launch(Dispatchers.IO) {
            when (action) {
                Intent.ACTION_SEARCH -> {
                    val query = extras?.query ?: return@launch
                    extras.query = null

                    searchResultRoute.ensureGlobal(query)
                }

                Intent.ACTION_APPLICATION_PREFERENCES -> settingsRoute.ensureGlobal()

                Intent.ACTION_VIEW, Intent.ACTION_SEND -> {
                    val uri = data
                        ?: text?.let {
                            FIRST_URL_REGEX.find(it)?.value?.trimEnd('.', ',', ')', ']', '>', ';', '!', '?')?.toUri()
                        }
                        ?: return@launch

                    handleUrl(uri, vm.awaitBinder())
                }

                MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH -> {
                    val query = when (extras?.mediaFocus) {
                        null, "vnd.android.cursor.item/*" -> extras?.query ?: text

                        MediaStore.Audio.Genres.ENTRY_CONTENT_TYPE -> extras.genre

                        MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE -> extras.artist

                        MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE -> extras.album

                        "vnd.android.cursor.item/audio" -> listOfNotNull(
                            extras.album,
                            extras.artist,
                            extras.genre,
                            extras.title
                        ).joinToString(separator = " ")

                        @Suppress("deprecation")
                        MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE -> extras.playlist

                        else -> null
                    }

                    if (!query.isNullOrBlank()) vm.awaitBinder().playFromSearch(query)
                }
            }
        }
    }

    override fun onPause() {
        TouchEvent.pauseTouchEffectsInOnPause(this)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        TouchEvent.resumeTouchEffectsInOnResume(this)
    }

    override fun onDestroy() {
        TouchEvent.removeTouchEffectsInOnDestroy(this)
        monet.removeMonetColorsChangedListener(this)
        _monet = null

        removeOnNewIntentListener(::handleIntent)
        super.onDestroy()
    }

    override fun onStop() {
        unbindService(serviceConnection)
        super.onStop()
    }

    override fun onMonetColorsChanged(
        monet: MonetCompat,
        monetColors: ColorScheme,
        isInitialChange: Boolean
    ) {
        if (!isInitialChange) recreate()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()

        if (AppearancePreferences.autoPip && vm.binder?.player?.shouldBePlaying == true) maybeEnterPip()
    }
}

@Suppress("CyclomaticComplexMethod")
context(context: Context)
fun handleUrl(
    uri: Uri,
    binder: PlayerService.Binder?
) {
    val path = uri.pathSegments.firstOrNull()
    Log.d(TAG, "Opening url: $uri ($path)")

    coroutineScope.launch {
        when (path) {
            "search" -> uri.getQueryParameter("q")?.let { query ->
                searchResultRoute.ensureGlobal(query)
            }

            "playlist" -> uri.getQueryParameter("list")?.let { playlistId ->
                val browseId = "VL$playlistId"

                if (playlistId.startsWith("OLAK5uy_")) Innertube.playlistPage(
                    body = BrowseBody(browseId = browseId)
                )
                    ?.getOrNull()
                    ?.let { page ->
                        page.songsPage?.items?.firstOrNull()?.album?.endpoint?.browseId
                            ?.let { albumRoute.ensureGlobal(it) }
                    } ?: withContext(Dispatchers.Main) {
                    context.toast(context.getString(R.string.error_url, uri))
                }
                else playlistRoute.ensureGlobal(
                    p0 = browseId,
                    p1 = uri.getQueryParameter("params"),
                    p2 = null,
                    p3 = playlistId.startsWith("RDCLAK5uy_")
                )
            }

            "channel", "c" -> uri.lastPathSegment?.let { channelId ->
                artistRoute.ensureGlobal(channelId)
            }

            else -> when {
                path == "watch" -> uri.getQueryParameter("v")

                uri.host == "youtu.be" -> path

                else -> {
                    withContext(Dispatchers.Main) {
                        context.toast(context.getString(R.string.error_url, uri))
                    }
                    null
                }
            }?.let { videoId ->
                val song = Innertube.song(videoId)?.getOrNull()
                withContext(Dispatchers.Main) {
                    if (song == null) {
                        context.toast(context.getString(R.string.error_url, uri))
                    } else {
                        binder?.stopRadio()
                        binder?.player?.forcePlay(song.asMediaItem)
                        binder?.setupRadio(
                            NavigationEndpoint.Endpoint.Watch(
                                videoId = song.key,
                                playlistId = uri.getQueryParameter("list")?.takeIf { it.isNotBlank() }
                            )
                        )
                    }
                }
            }
        }
    }
}

val LocalPlayerServiceBinder = staticCompositionLocalOf<PlayerService.Binder?> { null }
val LocalPlayerAwareWindowInsets =
    compositionLocalOf<WindowInsets> { error("No player insets provided") }
val LocalCredentialManager = staticCompositionLocalOf { Dependencies.credentialManager }
