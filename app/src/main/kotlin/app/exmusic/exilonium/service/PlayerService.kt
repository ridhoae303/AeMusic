@file:OptIn(ExperimentalTime::class)

package app.exmusic.exilonium.service

import android.app.ActivityManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.support.v4.media.session.MediaSessionCompat
import android.text.format.DateUtils
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.ContextCompat.startForegroundService
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.PlaybackStats
import androidx.media3.exoplayer.analytics.PlaybackStatsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioOffloadSupportProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink.DefaultAudioProcessorChain
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import app.exmusic.compose.preferences.SharedPreferencesProperty
import app.exmusic.core.data.enums.ExoPlayerDiskCacheSize
import app.exmusic.core.data.utils.UriCache
import app.exmusic.core.ui.utils.EqualizerIntentBundleAccessor
import app.exmusic.core.ui.utils.isAtLeastAndroid10
import app.exmusic.core.ui.utils.isAtLeastAndroid12
import app.exmusic.core.ui.utils.isAtLeastAndroid13
import app.exmusic.core.ui.utils.isAtLeastAndroid6
import app.exmusic.core.ui.utils.isAtLeastAndroid8
import app.exmusic.core.ui.utils.isAtLeastAndroid9
import app.exmusic.core.ui.utils.songBundle
import app.exmusic.core.ui.utils.streamVolumeFlow
import app.exmusic.exilonium.BuildConfig
import app.exmusic.exilonium.Database
import app.exmusic.exilonium.EXTRA_OPEN_PLAYER
import app.exmusic.exilonium.Dependencies
import app.exmusic.exilonium.MainActivity
import app.exmusic.exilonium.R
import app.exmusic.exilonium.models.Event
import app.exmusic.exilonium.models.EventMediaType
import app.exmusic.exilonium.profile.LocalProfileStore
import app.exmusic.exilonium.wrapper.WrapperProfileKey
import app.exmusic.exilonium.models.Format
import app.exmusic.exilonium.models.QueuedMediaItem
import app.exmusic.exilonium.models.Song
import app.exmusic.exilonium.models.SongWithContentLength
import app.exmusic.exilonium.preferences.AppearancePreferences
import app.exmusic.exilonium.preferences.DataPreferences
import app.exmusic.exilonium.preferences.PlayerPreferences
import app.exmusic.exilonium.query
import app.exmusic.exilonium.transaction
import app.exmusic.exilonium.utils.ActionReceiver
import app.exmusic.exilonium.utils.ChunkedDataSourceFactory
import app.exmusic.exilonium.utils.ConditionalCacheDataSourceFactory
import app.exmusic.exilonium.utils.TimerJob
import app.exmusic.exilonium.utils.YouTubeDLResponse
import app.exmusic.exilonium.utils.YouTubeRadio
import app.exmusic.exilonium.utils.activityPendingIntent
import app.exmusic.exilonium.utils.broadcastPendingIntent
import app.exmusic.exilonium.utils.defaultDataSource
import app.exmusic.exilonium.utils.findCause
import app.exmusic.exilonium.utils.findNextMediaItemById
import app.exmusic.exilonium.utils.forcePlayFromBeginning
import app.exmusic.exilonium.utils.forceSeekToNext
import app.exmusic.exilonium.utils.forceSeekToPrevious
import app.exmusic.exilonium.utils.get
import app.exmusic.exilonium.utils.handleRangeErrors
import app.exmusic.exilonium.utils.handleUnknownErrors
import app.exmusic.exilonium.utils.intent
import app.exmusic.exilonium.utils.mediaItems
import app.exmusic.exilonium.utils.withRestoredPlaybackUri
import app.exmusic.exilonium.utils.retryIf
import app.exmusic.exilonium.utils.setPlaybackPitch
import app.exmusic.exilonium.utils.shouldBePlaying
import app.exmusic.exilonium.utils.storeRelatedPage
import app.exmusic.exilonium.utils.thumbnail
import app.exmusic.exilonium.utils.timer
import app.exmusic.exilonium.utils.toast
import app.exmusic.providers.innertube.Innertube
import app.exmusic.providers.innertube.InvalidHttpCodeException
import app.exmusic.providers.innertube.VisitorData
import app.exmusic.providers.innertube.models.NavigationEndpoint
import app.exmusic.providers.innertube.models.bodies.PlayerBody
import app.exmusic.providers.innertube.models.bodies.SearchBody
import app.exmusic.providers.innertube.requests.BotGate
import app.exmusic.providers.innertube.requests.LoginRequiredPlaybackException
import app.exmusic.providers.innertube.requests.NoPlayableFormatException
import app.exmusic.providers.innertube.requests.PlaybackMediaType
import app.exmusic.providers.innertube.requests.PlaybackMediaTypeMismatchException
import app.exmusic.providers.innertube.requests.PlaybackStatusException
import app.exmusic.providers.innertube.requests.UnplayablePlaybackException
import app.exmusic.providers.innertube.requests.isBotCheck
import app.exmusic.providers.innertube.requests.matchesMediaType
import app.exmusic.providers.innertube.requests.markPlaybackFailure
import app.exmusic.providers.innertube.requests.playback
import app.exmusic.providers.innertube.requests.player
import app.exmusic.providers.innertube.requests.searchPage
import app.exmusic.providers.innertube.requests.servesBytes
import app.exmusic.providers.innertube.utils.from
import app.exmusic.providers.sponsorblock.SponsorBlock
import app.exmusic.providers.sponsorblock.models.Action
import app.exmusic.providers.sponsorblock.models.Category
import app.exmusic.providers.sponsorblock.requests.segments
import com.zemer.cipher.CipherDeobfuscator
import com.zemer.cipher.ZemerCipher
import com.zemer.cipher.potoken.PoTokenGenerator
import io.ktor.client.plugins.ClientRequestException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.cancellable
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapMerge
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import android.os.Binder as AndroidBinder
import app.exmusic.providers.innertube.requests.VideoIdMismatchException as InnertubeVideoIdMismatchException

const val LOCAL_KEY_PREFIX = "local:"
private const val TAG = "PlayerService"

/**
 * What the player needs to keep fetching a stream it has already resolved.
 */
data class StreamMeta(
    val contentLength: Long?,
    val headers: Map<String, String> = emptyMap(),
    /**
     * Client that produced the URL, used to avoid retrying failed clients.
     */
    val clientKey: String? = null,
    val isZemer: Boolean = false
)

/**
 * A stream URL plus the metadata worth persisting about it, regardless of where it came from.
 */
private data class ResolvedStream(
    val uri: Uri,
    val contentLength: Long?,
    val itag: Int?,
    val mimeType: String?,
    val bitrate: Long?,
    val loudnessDb: Float?,
    val lastModified: Long?,
    val approxDurationMs: Long?,
    val validUntil: Instant?,
    val headers: Map<String, String> = emptyMap(),
    val clientKey: String? = null,
    val isZemer: Boolean = false
)


private data class StreamResolutionAttempt(
    val stream: ResolvedStream? = null,
    val error: Throwable? = null
)

@get:OptIn(UnstableApi::class)
val DataSpec.isLocal get() = key?.startsWith(LOCAL_KEY_PREFIX) == true

val MediaItem.isLocal get() = mediaId.startsWith(LOCAL_KEY_PREFIX)
val Song.isLocal get() = id.startsWith(LOCAL_KEY_PREFIX)

private const val LIKE_ACTION = "app.exmusic.exilonium.LIKE"
private const val LOOP_ACTION = "app.exmusic.exilonium.LOOP"

@kotlin.OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass", "TooManyFunctions") // intended in this class: it is a service
@OptIn(UnstableApi::class)
class PlayerService : Service(), Player.Listener, PlaybackStatsListener.Callback {
    private val handler = Handler(Looper.getMainLooper())
    private val isLowRamDevice by lazy(LazyThreadSafetyMode.NONE) {
        getSystemService<ActivityManager>()?.isLowRamDevice == true
    }
    private lateinit var mediaSession: MediaSession
    private lateinit var cacheDeferred: Deferred<Cache>
    private lateinit var offlineCacheDeferred: Deferred<Cache>

    @Volatile
    private var resolvedCache: Cache? = null
    @Volatile
    private var resolvedOfflineCache: Cache? = null
    private lateinit var cache: Cache
    private lateinit var offlineCache: Cache
    private var activePlayerState by mutableStateOf<ExoPlayer?>(null)
    private var player: ExoPlayer
        get() = activePlayerState ?: error("Player accessed before onCreate")
        set(value) {
            activePlayerState = value
        }
    private var incomingPlayer: ExoPlayer? = null
    private var fadingPlayer: ExoPlayer? = null
    private var isCrossfading = false
    private var swappingCrossfade = false

    private val defaultActions =
        PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_REWIND or
            PlaybackState.ACTION_PLAY_FROM_SEARCH

    private val stateBuilder
        get() = PlaybackState.Builder().setActions(
            defaultActions.let {
                if (isAtLeastAndroid12) it or PlaybackState.ACTION_SET_PLAYBACK_SPEED else it
            }
        ).addCustomAction(
            PlaybackState.CustomAction.Builder(
                /* action = */
                LIKE_ACTION,
                /* name   = */
                getString(R.string.like),
                /* icon   = */
                if (isLikedState.value) R.drawable.heart else R.drawable.heart_outline
            ).build()
        ).addCustomAction(
            PlaybackState.CustomAction.Builder(
                /* action = */
                LOOP_ACTION,
                /* name   = */
                getString(R.string.queue_loop),
                /* icon   = */
                if (PlayerPreferences.trackLoopEnabled) R.drawable.repeat_on else R.drawable.repeat
            ).build()
        )

    private val playbackStateMutex = Mutex()
    private val metadataBuilder = MediaMetadata.Builder()

    private var timerJob: TimerJob? by mutableStateOf(null)
    private var radio: YouTubeRadio? = null
    private val recentAutoQueueIds = LinkedHashSet<String>()

    private fun recordRecentAutoQueueId(mediaId: String) {
        recentAutoQueueIds.remove(mediaId)
        recentAutoQueueIds.add(mediaId)
        while (recentAutoQueueIds.size > 40) {
            val iterator = recentAutoQueueIds.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            } else break
        }
    }
    @Volatile private var radioProcessJob: Job? = null
    @Volatile private var radioProcessGeneration = 0L

    private lateinit var bitmapProvider: BitmapProvider

    private val coroutineScope = CoroutineScope(Dispatchers.IO + Job())
    private var preferenceUpdaterJob: Job? = null
    private var volumeNormalizationJob: Job? = null
    private var crossfadeJob: Job? = null
    private var crossfadePairListener: Pair<ExoPlayer, Player.Listener>? = null
    private var sponsorBlockJob: Job? = null
    private var lockDurationLoopJob: Job? = null
    private var queuePersistenceJob: Job? = null

    private var isInvincibilityEnabled by mutableStateOf(PlayerPreferences.isInvincibilityEnabled)
    private var wasSystemRestart = false

    private var audioManager: AudioManager? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null

    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var bassBoost: BassBoost? = null
    private var reverb: PresetReverb? = null
    private var inAppEqualizer: Equalizer? = null
    private var virtualizer: Virtualizer? = null
    private var doubleAtmosEffect: AudioEffect? = null
    private val stereoBalanceAudioProcessor = StereoBalanceAudioProcessor()

    private val binder = Binder()

    private var isNotificationStarted = false

    // Track the item that has already received one retry.
    private var errorRecoveryMediaId: String? = null
    private val notificationActionReceiver = NotificationActionReceiver()

    private val mediaItemState = MutableStateFlow<MediaItem?>(null)
    private val isLikedState = mediaItemState
        .flatMapMerge { item ->
            item?.mediaId?.let {
                Database
                    .likedAt(it)
                    .distinctUntilChanged()
                    .cancellable()
            } ?: flowOf(null)
        }
        .map { it != null }
        .stateIn(
            scope = coroutineScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    private var poiTimestamp: Long? by mutableStateOf(null)

    override fun onBind(intent: Intent?): AndroidBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        wasSystemRestart = intent == null
        val keepService = isInvincibilityEnabled
        if (wasSystemRestart && keepService) {
            startForeground()
        }
        return if (keepService) START_STICKY else START_NOT_STICKY
    }

    @Suppress("CyclomaticComplexMethod")
    override fun onCreate() {
        super.onCreate()

        // Existing installations may still have the former true default persisted.
        if (!PlayerPreferences.skipOnErrorDefaultMigrationDone) {
            PlayerPreferences.skipOnError = false
            PlayerPreferences.skipOnErrorDefaultMigrationDone = true
        }

        notificationActionReceiver.register(flags = ContextCompat.RECEIVER_EXPORTED)

        bitmapProvider = BitmapProvider(
            getBitmapSize = {
                (512 * resources.displayMetrics.density)
                    .roundToInt()
                    .coerceAtMost(AppearancePreferences.maxThumbnailSize)
            },
            getColor = { isSystemInDarkMode ->
                if (isSystemInDarkMode) Color.BLACK else Color.WHITE
            },
            context = this
        )

        val deferred = Dependencies.takeOrCreateCacheDeferred(this)
        cacheDeferred = deferred
        cache = Proxy.newProxyInstance(
            Cache::class.java.classLoader,
            arrayOf(Cache::class.java)
        ) { _, method, args ->
            val resolved = resolvedCache ?: runBlocking { deferred.await() }.also { resolvedCache = it }
            try {
                method.invoke(resolved, *(args ?: emptyArray()))
            } catch (e: InvocationTargetException) {
                throw e.targetException
            }
        } as Cache
        offlineCacheDeferred = coroutineScope.async {
            createCache(
                context = this@PlayerService,
                directoryName = OFFLINE_CACHE_DIRECTORY,
                size = ExoPlayerDiskCacheSize.Unlimited
            )
        }
        offlineCache = Proxy.newProxyInstance(
            Cache::class.java.classLoader,
            arrayOf(Cache::class.java)
        ) { _, method, args ->
            val resolved = resolvedOfflineCache ?: runBlocking {
                offlineCacheDeferred.await()
            }.also { resolvedOfflineCache = it }
            try {
                method.invoke(resolved, *(args ?: emptyArray()))
            } catch (e: InvocationTargetException) {
                throw e.targetException
            }
        } as Cache
        player = createExoPlayer(handleAudioFocus = PlayerPreferences.handleAudioFocus).apply {
            addListener(this@PlayerService)
            addAnalyticsListener(
                PlaybackStatsListener(
                    /* keepHistory = */
                    false,
                    /* callback = */
                    this@PlayerService
                )
            )
        }

        updateRepeatMode()
        maybeRestorePlayerQueue()

        mediaSession = MediaSession(baseContext, TAG).apply {
            setCallback(SessionCallback())
            setPlaybackState(stateBuilder.build())
            setSessionActivity(
                activityPendingIntent<MainActivity>(
                    requestCode = 4102,
                    flags = PendingIntent.FLAG_UPDATE_CURRENT
                ) { putExtra(EXTRA_OPEN_PLAYER, true) }
            )
            isActive = true
        }

        coroutineScope.launch {
            var first = true
            combine(mediaItemState, isLikedState) { mediaItem, _ ->
                // work around NPE in other processes
                if (first) {
                    first = false
                    return@combine
                }

                if (mediaItem == null) return@combine
                withContext(Dispatchers.Main) {
                    updatePlaybackState()
                    if (isNotificationStarted) updateNotification()
                }
            }.collect()
        }

        maybeResumePlaybackWhenDeviceConnected()

        preferenceUpdaterJob = coroutineScope.launch {
            fun <T : Any> subscribe(
                prop: SharedPreferencesProperty<T>,
                callback: (T) -> Unit
            ) = launch { prop.stateFlow.collectLatest { handler.post { callback(it) } } }

            subscribe(AppearancePreferences.isShowingThumbnailInLockscreenProperty) {
                maybeShowSongCoverInLockScreen()
            }

            subscribe(PlayerPreferences.bassBoostLevelProperty) { maybeBassBoost() }
            subscribe(PlayerPreferences.bassBoostProperty) { enabled ->
                if (enabled && PlayerPreferences.bassReducer) {
                    PlayerPreferences.bassReducer = false
                }
                maybeBassBoost()
            }
            subscribe(PlayerPreferences.bassReducerProperty) { enabled ->
                if (enabled && PlayerPreferences.bassBoost) {
                    PlayerPreferences.bassBoost = false
                }
                maybeInAppEqualizer()
            }
            subscribe(PlayerPreferences.bassReducerLevelProperty) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.trebleBoostProperty) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.trebleBoostLevelProperty) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.preampGainProperty) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.reverbProperty) { maybeReverb() }
            subscribe(PlayerPreferences.inAppEqualizerEnabledProperty) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand60Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand230Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand910Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand3600Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand14000Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand31Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand62Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand125Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand250Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand500Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand1000Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand2000Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand4000Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand8000Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.equalizerBand16000Property) { maybeInAppEqualizer() }
            subscribe(PlayerPreferences.virtualizerEnabledProperty) { enabled ->
                if (enabled && PlayerPreferences.monoAudio) {
                    PlayerPreferences.monoAudio = false
                }
                maybeVirtualizer()
            }
            subscribe(PlayerPreferences.doubleAtmosEnabledProperty) { maybeDoubleAtmos() }
            subscribe(PlayerPreferences.monoAudioProperty) { isMono ->
                if (isMono && PlayerPreferences.virtualizerEnabled) {
                    PlayerPreferences.virtualizerEnabled = false
                }
                stereoBalanceAudioProcessor.update(PlayerPreferences.stereoBalance, isMono)
            }
            subscribe(PlayerPreferences.stereoBalanceProperty) {
                stereoBalanceAudioProcessor.update(it, PlayerPreferences.monoAudio)
            }
            var isInitialRecoveryValue = true
            subscribe(PlayerPreferences.isInvincibilityEnabledProperty) { enabled ->
                isInvincibilityEnabled = enabled
                if (isInitialRecoveryValue) {
                    isInitialRecoveryValue = false
                } else if (player.currentMediaItem != null) {
                    startService(intent<PlayerService>())
                }
            }
            subscribe(PlayerPreferences.pitchProperty) {
                player.setPlaybackPitch(it.coerceAtLeast(0.01f))
            }
            subscribe(PlayerPreferences.queueLoopEnabledProperty) { updateRepeatMode() }
            subscribe(PlayerPreferences.resumePlaybackWhenDeviceConnectedProperty) {
                maybeResumePlaybackWhenDeviceConnected()
            }
            subscribe(PlayerPreferences.skipSilenceProperty) { player.skipSilenceEnabled = it }
            subscribe(PlayerPreferences.speedProperty) {
                player.setPlaybackSpeed(it.coerceAtLeast(0.01f))
                scheduleCrossfade()
            }
            subscribe(PlayerPreferences.lockDurationEnabledProperty) { updateLockDurationLoop() }
            subscribe(PlayerPreferences.lockDurationStartMsProperty) { updateLockDurationLoop() }
            subscribe(PlayerPreferences.lockDurationEndMsProperty) { updateLockDurationLoop() }
            subscribe(PlayerPreferences.trackLoopEnabledProperty) {
                updateRepeatMode()
                updateNotification()
            }
            subscribe(PlayerPreferences.volumeNormalizationBaseGainProperty) { maybeNormalizeVolume() }
            subscribe(PlayerPreferences.volumeNormalizationProperty) { maybeNormalizeVolume() }
            subscribe(PlayerPreferences.sponsorBlockEnabledProperty) { maybeSponsorBlock() }
            subscribe(PlayerPreferences.crossfadeDurationProperty) { scheduleCrossfade() }

            launch {
                val audioManager = getSystemService<AudioManager>()
                val stream = AudioManager.STREAM_MUSIC

                val min = when {
                    audioManager == null -> 0
                    isAtLeastAndroid9 -> audioManager.getStreamMinVolume(stream)
                    else -> 0
                }

                streamVolumeFlow(stream).collectLatest {
                    if (PlayerPreferences.stopOnMinimumVolume && it == min) handler.post(player::pause)
                }
            }
        }
    }

    private fun updateRepeatMode() {
        player.repeatMode = when {
            PlayerPreferences.trackLoopEnabled -> Player.REPEAT_MODE_ONE
            PlayerPreferences.queueLoopEnabled -> Player.REPEAT_MODE_ALL
            else -> Player.REPEAT_MODE_OFF
        }
        scheduleCrossfade()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        maybeSavePlayerQueue()
        if (PlayerPreferences.stopWhenClosed) {
            broadcastPendingIntent<NotificationDismissReceiver>().send()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        PlayerPreferences.resumePlaybackAfterServiceRestart = playWhenReady
        if (!playWhenReady) maybeSavePlayerQueue() else maybeRecoverPlaybackError()
    }

    override fun onDestroy() {
        runCatching {
            maybeSavePlayerQueue()

            abortCrossfade()
            lockDurationLoopJob?.cancel()
            lockDurationLoopJob = null
            queuePersistenceJob?.cancel()
            queuePersistenceJob = null
            binder.stopRadio()

            player.removeListener(this)
            player.stop()
            player.release()

            unregisterReceiver(notificationActionReceiver)

            mediaSession.isActive = false
            mediaSession.release()
            if (cacheDeferred.isCompleted) cache.release() else cacheDeferred.cancel()
            if (offlineCacheDeferred.isCompleted) offlineCache.release() else offlineCacheDeferred.cancel()

            loudnessEnhancer?.release()
            bassBoost?.release()
            reverb?.release()
            inAppEqualizer?.release()
            virtualizer?.release()
            doubleAtmosEffect?.release()
            if (isAtLeastAndroid6) audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback)
            preferenceUpdaterJob?.cancel()

            coroutineScope.cancel()
        }.let { }

        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        handler.post {
            if (!bitmapProvider.setDefaultBitmap() || player.currentMediaItem == null) return@post
            updateNotification()
        }

        super.onConfigurationChanged(newConfig)
    }

    override fun onPlaybackStatsReady(
        eventTime: AnalyticsListener.EventTime,
        playbackStats: PlaybackStats
    ) {
        val totalPlayTimeMs = playbackStats.totalPlayTimeMs
        if (totalPlayTimeMs < 5000) return

        val mediaItem = eventTime.timeline[eventTime.windowIndex].mediaItem
        val declaredWrapperMediaType = mediaItem.mediaMetadata.extras?.songBundle?.wrapperMediaType
            ?.takeIf { it == EventMediaType.SONG || it == EventMediaType.VIDEO }
        val historyMediaType = if (mediaItem.isLocal) {
            EventMediaType.UNKNOWN
        } else {
            declaredWrapperMediaType ?: EventMediaType.UNKNOWN
        }
        val playedAt = System.currentTimeMillis()
        val wrapperProfileKey = WrapperProfileKey.from(LocalProfileStore.currentProfile)
            ?: WrapperProfileKey.from(LocalProfileStore.load(applicationContext))

        persistPlaybackStats(
            mediaItem = mediaItem,
            totalPlayTimeMs = totalPlayTimeMs,
            playedAt = playedAt,
            historyMediaType = historyMediaType,
            declaredWrapperMediaType = declaredWrapperMediaType,
            wrapperProfileKey = wrapperProfileKey
        )
        maybeHarvestRelatedSongs(mediaItem)
    }

    private fun persistPlaybackStats(
        mediaItem: MediaItem,
        totalPlayTimeMs: Long,
        playedAt: Long,
        historyMediaType: String,
        declaredWrapperMediaType: String?,
        wrapperProfileKey: String?
    ) {
        if (DataPreferences.pausePlaytime && DataPreferences.pauseHistory) return

        transaction {
            if (!DataPreferences.pausePlaytime) {
                runCatching {
                    Database.incrementTotalPlayTimeMs(mediaItem.mediaId, totalPlayTimeMs)
                }.let { }
            }
            if (!DataPreferences.pauseHistory) {
                persistPlaybackHistory(
                    mediaItem = mediaItem,
                    totalPlayTimeMs = totalPlayTimeMs,
                    playedAt = playedAt,
                    historyMediaType = historyMediaType,
                    declaredWrapperMediaType = declaredWrapperMediaType,
                    wrapperProfileKey = wrapperProfileKey
                )
            }
        }
    }

    private fun persistPlaybackHistory(
        mediaItem: MediaItem,
        totalPlayTimeMs: Long,
        playedAt: Long,
        historyMediaType: String,
        declaredWrapperMediaType: String?,
        wrapperProfileKey: String?
    ) {
        runCatching {
            if (!mediaItem.isLocal) Database.insert(mediaItem)
            Database.insert(
                Event(
                    songId = mediaItem.mediaId,
                    timestamp = playedAt,
                    playTime = totalPlayTimeMs,
                    mediaType = historyMediaType
                )
            )
            if (!mediaItem.isLocal && declaredWrapperMediaType != null && wrapperProfileKey != null) {
                Database.recordWrapperPlayback(
                    mediaId = mediaItem.mediaId,
                    mediaType = declaredWrapperMediaType,
                    timestamp = playedAt,
                    playTime = totalPlayTimeMs,
                    profileKey = wrapperProfileKey
                )
            }
        }.let { }
    }

    /** Keeps what YouTube would play next to this song, as material for quick picks. */
    private val harvestingMediaIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val relatedHarvestSemaphore = Semaphore(permits = 2)

    private fun maybeHarvestRelatedSongs(mediaItem: MediaItem) {
        if (mediaItem.isLocal || DataPreferences.pauseHistory) return

        val mediaId = mediaItem.mediaId
        if (!harvestingMediaIds.add(mediaId)) return

        coroutineScope.launch {
            try {
                relatedHarvestSemaphore.withPermit {
                    val known = runCatching { Database.hasRelatedSongs(mediaId) }.getOrDefault(false)
                    if (!known) storeRelatedPage(mediaItem)
                }
            } finally {
                harvestingMediaIds.remove(mediaId)
            }
        }
    }

    override fun onAudioSessionIdChanged(audioSessionId: Int) {
        loudnessEnhancer?.release()
        loudnessEnhancer = null
        bassBoost?.release()
        bassBoost = null
        reverb?.release()
        reverb = null
        inAppEqualizer?.release()
        inAppEqualizer = null
        virtualizer?.release()
        virtualizer = null
        doubleAtmosEffect?.release()
        doubleAtmosEffect = null

        maybeNormalizeVolume()
        maybeBassBoost()
        maybeReverb()
        maybeInAppEqualizer()
        maybeVirtualizer()
        maybeDoubleAtmos()
        stereoBalanceAudioProcessor.update(PlayerPreferences.stereoBalance, PlayerPreferences.monoAudio)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // The retry budget belongs to one queue item. Re-preparing the same item must not reset it.
        errorRecoveryMediaId = null
        if (!swappingCrossfade) abortCrossfade()

        if (shouldSkipExplicitMediaItem(mediaItem)) {
            player.forceSeekToNext()
            return
        }

        resetLockDurationForDifferentTrack(mediaItem)
        mediaItemState.update { mediaItem }
        updateLockDurationLoop()
        handleRadioMediaItemTransition(mediaItem, reason)
        mediaItem?.let(::maybeHarvestRelatedSongs)

        maybeSavePlayerQueue()
        maybeRecoverPlaybackError()
        maybeNormalizeVolume()
        maybeProcessRadio()
        if (!swappingCrossfade) scheduleCrossfade()

        updateTransitionArtwork(mediaItem)
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
            updateMediaSessionQueue(player.currentTimeline)
        }
    }

    private fun shouldSkipExplicitMediaItem(mediaItem: MediaItem?): Boolean =
        AppearancePreferences.hideExplicit &&
            mediaItem?.mediaMetadata?.extras?.songBundle?.explicit == true

    private fun resetLockDurationForDifferentTrack(mediaItem: MediaItem?) {
        if (mediaItemState.value?.mediaId == mediaItem?.mediaId) return

        PlayerPreferences.lockDurationEnabled = false
        PlayerPreferences.lockDurationStartMs = 0L
        PlayerPreferences.lockDurationEndMs = 0L
        PlayerPreferences.lockDurationMediaId = ""
    }

    private fun handleRadioMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val transitionedItem = mediaItem ?: return
        val activeRadio = radio ?: return
        val remainsInRadio = activeRadio.contains(transitionedItem.mediaId)

        if (!remainsInRadio) {
            // Playback was replaced by a track outside this radio; discard stale continuation.
            binder.stopRadio()
            return
        }
        recordRecentAutoQueueId(transitionedItem.mediaId)
        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) return
        maybeProcessRadio()
    }

    private fun updateTransitionArtwork(mediaItem: MediaItem?) {
        with(bitmapProvider) {
            when {
                mediaItem == null -> load(null)
                mediaItem.mediaMetadata.artworkUri == lastUri -> load(lastUri)
            }
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_READY) {
            updateLockDurationLoop()
            scheduleCrossfade()
        } else if (
            playbackState == Player.STATE_ENDED &&
            PlayerPreferences.lockDurationEnabled &&
            !swappingCrossfade
        ) {
            val loopEndMs = PlayerPreferences.lockDurationEndMs
            val loopEndReached = player.currentPosition >=
                (loopEndMs - 250L).coerceAtLeast(PlayerPreferences.lockDurationStartMs + 1L)
            if (loopEndReached) {
                player.seekTo(PlayerPreferences.lockDurationStartMs)
                player.play()
            } else {
                PlayerPreferences.lockDurationEnabled = false
                abortCrossfade()
            }
        } else if (
            playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE
        ) {
            if (!swappingCrossfade) abortCrossfade()
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        updateLockDurationLoop()
        updateQueuePersistence(isPlaying)
        scheduleCrossfade()
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int
    ) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) {
            if (
                PlayerPreferences.lockDurationEnabled &&
                PlayerPreferences.lockDurationMediaId == player.currentMediaItem?.mediaId &&
                oldPosition.mediaItemIndex == newPosition.mediaItemIndex
            ) {
                val startMs = PlayerPreferences.lockDurationStartMs
                val endMs = PlayerPreferences.lockDurationEndMs
                if (newPosition.positionMs < startMs || newPosition.positionMs >= endMs) {
                    player.seekTo(startMs)
                    return
                }
            }
            if (isCrossfading && !swappingCrossfade) abortCrossfade()
            scheduleCrossfade()
        }
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) return
        updateMediaSessionQueue(timeline)
        maybeSavePlayerQueue()
        scheduleCrossfade()
    }

    override fun onMediaMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) {
        mediaItemState.update { player.currentMediaItem }
        updateNotification()
    }

    override fun onPlayerError(error: PlaybackException) {
        super.onPlayerError(error)
        if (!player.playWhenReady) return

        val isRangeNotSatisfiable =
            error.findCause<InvalidResponseCodeException>()?.responseCode == 416
        if (isRangeNotSatisfiable) {
            val currentId = player.currentMediaItem?.mediaId
            if (currentId != null && currentId != errorRecoveryMediaId) {
                errorRecoveryMediaId = currentId
                player.pause()
                player.prepare()
                player.play()
                return
            }
        }

        // Retry the current item once; skip it if the retry also fails.
        val mediaId = player.currentMediaItem?.mediaId
        if (mediaId != null && mediaId != errorRecoveryMediaId) {
            errorRecoveryMediaId = mediaId
            player.prepare()
            player.play()
            return
        }

        if (!PlayerPreferences.skipOnError || !player.hasNextMediaItem()) {
            abortCrossfade()
            return
        }

        val prev = player.currentMediaItem ?: return
        player.seekToNextMediaItem()

        ServiceNotifications.autoSkip.sendNotification(this) {
            this
                .setSmallIcon(R.drawable.app_icon)
                .setCategory(NotificationCompat.CATEGORY_ERROR)
                .setOnlyAlertOnce(false)
                .setContentIntent(activityPendingIntent<MainActivity>())
                .setContentText(
                    prev.mediaMetadata.title?.let {
                        getString(R.string.skip_on_error_notification, it)
                    } ?: getString(R.string.skip_on_error_notification_unknown_song)
                )
                .setContentTitle(getString(R.string.skip_on_error))
        }
    }

    private fun updateMediaSessionQueue(timeline: Timeline) = mediaSession.setQueue(
        List(timeline.windowCount) { index ->
            val mediaItem = timeline.getWindow(index, Timeline.Window()).mediaItem
            MediaSession.QueueItem(
                MediaDescription.Builder()
                    .setMediaId(mediaItem.mediaId)
                    .setTitle(mediaItem.mediaMetadata.title)
                    .setSubtitle(mediaItem.mediaMetadata.artist)
                    .setIconUri(mediaItem.mediaMetadata.artworkUri)
                    .build(),
                index.toLong()
            )
        }
    )

    private fun maybeRecoverPlaybackError() {
        if (player.playerError != null) player.prepare()
    }

    private fun cancelRadioProcessing() {
        radioProcessGeneration++
        radioProcessJob?.cancel()
        radioProcessJob = null
    }

    private fun maybeProcessRadio() {
        if (player.mediaItemCount - player.currentMediaItemIndex > 3) return
        if (binder.isLoadingRadio || radioProcessJob?.isActive == true) return

        val activeRadio = radio ?: return
        val generation = ++radioProcessGeneration
        radioProcessJob = coroutineScope.launch {
            try {
                val candidates = try {
                    activeRadio.process().let { Database.filterBlacklistedSongs(it) }
                } catch (error: kotlinx.coroutines.CancellationException) {
                    throw error
                } catch (_: Exception) {
                    emptyList()
                }
                if (candidates.isEmpty() || generation != radioProcessGeneration) return@launch

                withContext(Dispatchers.Main) {
                    if (radio !== activeRadio || generation != radioProcessGeneration) {
                        return@withContext
                    }
                    val queuedIds = player.currentTimeline.mediaItems
                        .mapTo(mutableSetOf()) { it.mediaId }
                    val additions = candidates.filterNot { it.mediaId in queuedIds }
                    if (additions.isNotEmpty()) player.addMediaItems(additions)
                }
            } finally {
                if (generation == radioProcessGeneration) radioProcessJob = null
            }
        }
    }

    private fun updateQueuePersistence(isPlaying: Boolean) {
        queuePersistenceJob?.cancel()
        queuePersistenceJob = null
        if (!isPlaying || !PlayerPreferences.persistentQueue) return

        queuePersistenceJob = coroutineScope.launch {
            while (isActive) {
                delay(60_000L)
                withContext(Dispatchers.Main.immediate) {
                    if (player.isPlaying) maybeSavePlayerQueue()
                }
            }
        }
    }

    private fun maybeSavePlayerQueue() {
        if (!PlayerPreferences.persistentQueue) return

        val mediaItems = player.currentTimeline.mediaItems
        val mediaItemIndex = player.currentMediaItemIndex
        val mediaItemPosition = player.currentPosition

        transaction {
            runCatching {
                Database.clearQueue()
                Database.insert(
                    mediaItems.mapIndexed { index, mediaItem ->
                        QueuedMediaItem(
                            mediaItem = mediaItem,
                            position = if (index == mediaItemIndex) mediaItemPosition else null
                        )
                    }
                )
            }.let { }
        }
    }

    private fun finishEmptyStickyRestart() {
        if (!wasSystemRestart) return
        wasSystemRestart = false
        isNotificationStarted = false
        stopForeground(true)
        ServiceNotifications.default.cancel(this)
        stopSelf()
    }

    private fun maybeRestorePlayerQueue() {
        if (!PlayerPreferences.persistentQueue) {
            handler.post(::finishEmptyStickyRestart)
            return
        }

        transaction {
            val queue = Database.queue()
            if (queue.isEmpty()) {
                handler.post(::finishEmptyStickyRestart)
                return@transaction
            }

            val index = queue
                .indexOfFirst { it.position != null }
                .coerceAtLeast(0)

            handler.post {
                val restored = runCatching {
                    player.setMediaItems(
                        /* mediaItems = */
                        queue.map { item ->
                            item.mediaItem.withRestoredPlaybackUri().apply {
                                mediaMetadata.extras?.songBundle?.apply {
                                    isFromPersistentQueue = true
                                }
                            }
                        },
                        /* startIndex = */
                        index,
                        /* startPositionMs = */
                        queue[index].position ?: C.TIME_UNSET
                    )
                    player.prepare()
                    Dependencies.initialQueueItem = null
                    if (wasSystemRestart && PlayerPreferences.resumePlaybackAfterServiceRestart) {
                        player.play()
                    }
                    true
                }.getOrDefault(false)
                if (wasSystemRestart) {
                    if (restored) wasSystemRestart = false
                    else finishEmptyStickyRestart()
                }
            }
        }
    }

    private fun maybeNormalizeVolume() {
        if (!PlayerPreferences.volumeNormalization) {
            loudnessEnhancer?.enabled = false
            loudnessEnhancer?.release()
            loudnessEnhancer = null
            volumeNormalizationJob?.cancel()
            volumeNormalizationJob?.invokeOnCompletion { volumeNormalizationJob = null }
            // The crossfade loop owns the volume while it runs
            if (!isCrossfading) player.volume = 1f
            return
        }

        if (player.audioSessionId == C.AUDIO_SESSION_ID_UNSET) return

        runCatching {
            if (loudnessEnhancer == null) loudnessEnhancer = LoudnessEnhancer(player.audioSessionId)
        }.onFailure { return }

        val songId = player.currentMediaItem?.mediaId ?: return
        volumeNormalizationJob?.cancel()
        volumeNormalizationJob = coroutineScope.launch {
            runCatching {
                fun Float?.toMb() = ((this ?: 0f) * 100).toInt()

                Database.loudnessDb(songId).distinctUntilChanged().cancellable().collectLatest { loudness ->
                    val loudnessMb = loudness.toMb().let {
                        if (it !in -2000..2000) {
                            withContext(Dispatchers.Main) {
                                toast(
                                    getString(
                                        R.string.loudness_normalization_extreme,
                                        getString(R.string.format_db, (it / 100f).toString())
                                    )
                                )
                            }

                            0
                        } else {
                            it
                        }
                    }

                    Database.loudnessBoost(songId).distinctUntilChanged().cancellable().collectLatest { boost ->
                        withContext(Dispatchers.Main) {
                            loudnessEnhancer?.setTargetGain(
                                PlayerPreferences.volumeNormalizationBaseGain.toMb() + boost.toMb() - loudnessMb
                            )
                            loudnessEnhancer?.enabled = true
                        }
                    }
                }
            }.let { }
        }
    }

    private fun updateLockDurationLoop() {
        lockDurationLoopJob?.cancel()
        lockDurationLoopJob = null

        if (!PlayerPreferences.lockDurationEnabled) {
            scheduleCrossfade()
            return
        }

        val targetMediaId = player.currentMediaItem?.mediaId ?: return
        if (PlayerPreferences.lockDurationMediaId != targetMediaId) {
            PlayerPreferences.lockDurationEnabled = false
            PlayerPreferences.lockDurationStartMs = 0L
            PlayerPreferences.lockDurationEndMs = 0L
            PlayerPreferences.lockDurationMediaId = ""
            return
        }
        val startMs = PlayerPreferences.lockDurationStartMs
        val endMs = PlayerPreferences.lockDurationEndMs
        if (!isValidLockDurationRange(startMs, endMs)) {
            PlayerPreferences.lockDurationEnabled = false
            PlayerPreferences.lockDurationMediaId = ""
            return
        }

        abortCrossfade()
        player.volume = 1f
        if (!player.isPlaying) return

        lockDurationLoopJob = coroutineScope.launch(Dispatchers.Main) {
            runLockDurationLoop(targetMediaId, startMs, endMs)
            if (!PlayerPreferences.lockDurationEnabled) scheduleCrossfade()
        }
    }

    private fun isValidLockDurationRange(startMs: Long, endMs: Long): Boolean =
        startMs >= 0L && endMs > startMs && endMs - startMs >= 500L

    private suspend fun runLockDurationLoop(
        targetMediaId: String,
        startMs: Long,
        endMs: Long
    ) {
        val coroutineContext = currentCoroutineContext()
        while (
            coroutineContext.isActive &&
            PlayerPreferences.lockDurationEnabled &&
            player.isPlaying &&
            player.currentMediaItem?.mediaId == targetMediaId
        ) {
            val durationMs = player.duration
            if (durationMs > 0L && endMs > durationMs) {
                PlayerPreferences.lockDurationEnabled = false
            } else {
                val loopTriggerMs = (endMs - 35L).coerceAtLeast(startMs + 1L)
                val remainingMediaMs = loopTriggerMs - player.currentPosition
                if (remainingMediaMs <= 0L) {
                    player.seekTo(startMs)
                    delay(60L)
                } else {
                    delay(lockDurationPollDelayMs(remainingMediaMs))
                }
            }
        }
    }

    private fun lockDurationPollDelayMs(remainingMediaMs: Long): Long {
        val mediaPollIntervalMs = when {
            remainingMediaMs > 2_000L -> 120L
            remainingMediaMs > 500L -> 60L
            else -> 25L
        }
        val speed = player.playbackParameters.speed.coerceAtLeast(0.1f)
        return (mediaPollIntervalMs / speed).toLong().coerceAtLeast(10L)
    }

    private fun scheduleCrossfade() {
        if (PlayerPreferences.lockDurationEnabled) {
            if (isCrossfading) abortCrossfade()
            player.volume = 1f
            return
        }
        if (isCrossfading) return
        abortCrossfade()

        val seconds = PlayerPreferences.crossfadeDuration
        if (isLowRamDevice || seconds <= 0) {
            player.volume = 1f
            return
        }
        val fadeMs = seconds * 1_000L
        val duration = player.duration
        val readyToSchedule = player.isPlaying &&
            player.repeatMode != Player.REPEAT_MODE_ONE &&
            player.nextMediaItemIndex != C.INDEX_UNSET &&
            duration != C.TIME_UNSET &&
            duration > fadeMs
        if (!readyToSchedule) return

        val remainingMs = duration - player.currentPosition
        if (remainingMs <= 500L) return

        val speed = player.playbackParameters.speed.coerceAtLeast(0.1f)
        val armDelayMs = ((remainingMs - fadeMs - 4_000L) / speed).toLong().coerceAtLeast(0L)
        val targetMediaId = player.currentMediaItem?.mediaId

        crossfadeJob = launchCrossfade(targetMediaId, armDelayMs, fadeMs)
    }

    private fun launchCrossfade(targetMediaId: String?, armDelayMs: Long, fadeMs: Long): Job =
        coroutineScope.launch(Dispatchers.Main) {
            var handedOff = false
            try {
                if (armDelayMs > 0L) delay(armDelayMs)
                if (isActive && player.currentMediaItem?.mediaId == targetMediaId && player.isPlaying) {
                    handedOff = runCrossfade(targetMediaId, fadeMs)
                }
            } finally {
                runCatching {
                    fadingPlayer?.volume = 0f
                    player.volume = 1f
                }.let { }
                cleanupCrossfade()
                if (handedOff) runCatching { scheduleCrossfade() }.let { }
            }
        }

    private suspend fun runCrossfade(targetMediaId: String?, fadeMs: Long): Boolean {
        val outgoing = player
        val nextPlayer = prepareIncomingPlayer(outgoing) ?: return false
        incomingPlayer = nextPlayer

        val effectiveFadeMs = awaitCrossfadePoint(outgoing, nextPlayer, targetMediaId, fadeMs)
            ?: return false

        isCrossfading = true
        nextPlayer.playWhenReady = true
        if (!awaitIncomingPlaying(outgoing, nextPlayer)) return false

        return rampCrossfade(outgoing, nextPlayer, effectiveFadeMs)
    }

    private fun prepareIncomingPlayer(outgoing: ExoPlayer): ExoPlayer? {
        val targetIndex = outgoing.nextMediaItemIndex
        if (targetIndex == C.INDEX_UNSET || targetIndex >= outgoing.mediaItemCount) return null

        val items = (0 until outgoing.mediaItemCount).map { outgoing.getMediaItemAt(it) }
        return createExoPlayer(handleAudioFocus = false).apply {
            setMediaItems(items)
            if (outgoing.shuffleModeEnabled) copyPlayOrder(from = outgoing, to = this)
            repeatMode = outgoing.repeatMode
            shuffleModeEnabled = outgoing.shuffleModeEnabled
            playbackParameters = outgoing.playbackParameters
            volume = 0f
            seekTo(targetIndex, 0L)
            playWhenReady = false
            prepare()
        }
    }

    private suspend fun awaitCrossfadePoint(
        outgoing: ExoPlayer,
        nextPlayer: ExoPlayer,
        targetMediaId: String?,
        fadeMs: Long
    ): Long? {
        while (currentCoroutineContext().isActive) {
            val activeSameTrack = player === outgoing &&
                outgoing.currentMediaItem?.mediaId == targetMediaId &&
                outgoing.isPlaying &&
                outgoing.repeatMode != Player.REPEAT_MODE_ONE
            if (!activeSameTrack) return null

            val remainingMs = (outgoing.duration - outgoing.currentPosition).coerceAtLeast(0L)
            if (remainingMs <= 300L || nextPlayer.playbackState == Player.STATE_IDLE) return null
            if (remainingMs <= fadeMs && nextPlayer.playbackState == Player.STATE_READY) {
                return remainingMs.coerceAtMost(fadeMs)
            }
            delay(40.milliseconds)
        }
        return null
    }

    private suspend fun awaitIncomingPlaying(outgoing: ExoPlayer, nextPlayer: ExoPlayer): Boolean {
        val deadline = SystemClock.elapsedRealtime() + 2_000L
        while (currentCoroutineContext().isActive && !nextPlayer.isPlaying) {
            if (!outgoing.isPlaying || SystemClock.elapsedRealtime() > deadline) return false
            delay(30.milliseconds)
        }
        return currentCoroutineContext().isActive
    }

    private suspend fun rampCrossfade(
        outgoing: ExoPlayer,
        nextPlayer: ExoPlayer,
        effectiveFadeMs: Long
    ): Boolean {
        val startOutVolume = runCatching { outgoing.volume }.getOrDefault(1f)
        var handedOff = false
        var heardMs = 0L
        var lastClock = SystemClock.elapsedRealtime()
        var lastPosition = nextPlayer.currentPosition

        while (currentCoroutineContext().isActive && heardMs < effectiveFadeMs) {
            delay(30.milliseconds)
            if (!handedOff && !outgoing.playWhenReady) return false

            val now = SystemClock.elapsedRealtime()
            val position = nextPlayer.currentPosition
            heardMs += heardDeltaMs(nextPlayer, now - lastClock, position - lastPosition)
            lastClock = now
            lastPosition = position

            val progress = (heardMs.toFloat() / effectiveFadeMs).coerceIn(0f, 1f)
            if (!applyCrossfadeGains(outgoing, nextPlayer, startOutVolume, progress)) break

            if (!handedOff && (progress >= 0.5f || outgoing.playbackState == Player.STATE_ENDED)) {
                handoffCrossfade(outgoing, nextPlayer)
                handedOff = true
            }
        }

        if (!handedOff && currentCoroutineContext().isActive) {
            handoffCrossfade(outgoing, nextPlayer)
            handedOff = true
        }
        return handedOff
    }

    private fun heardDeltaMs(nextPlayer: ExoPlayer, wallMs: Long, movedMs: Long): Long {
        val speed = nextPlayer.playbackParameters.speed.coerceAtLeast(0.1f)
        return when {
            movedMs in 0..(wallMs * 4 + 250) -> (movedMs / speed).toLong()
            nextPlayer.isPlaying -> wallMs
            else -> 0L
        }
    }

    private fun applyCrossfadeGains(
        outgoing: ExoPlayer,
        nextPlayer: ExoPlayer,
        startOutVolume: Float,
        progress: Float
    ): Boolean = try {
        val angle = progress * Math.PI / 2.0
        nextPlayer.volume = sin(angle).toFloat()
        outgoing.volume = startOutVolume * cos(angle).toFloat()
        true
    } catch (_: Exception) {
        false
    }

    private fun copyPlayOrder(from: Player, to: ExoPlayer) {
        val timeline = from.currentTimeline
        if (timeline.isEmpty || timeline.windowCount != to.mediaItemCount) return
        val order = ArrayList<Int>(timeline.windowCount)
        var index = timeline.getFirstWindowIndex(true)
        while (index != C.INDEX_UNSET && order.size < timeline.windowCount) {
            order += index
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, true)
        }
        if (order.size != timeline.windowCount) return
        to.setShuffleOrder(DefaultShuffleOrder(order.toIntArray(), System.currentTimeMillis()))
    }

    private fun handoffCrossfade(outgoing: ExoPlayer, nextPlayer: ExoPlayer) {
        incomingPlayer = null
        fadingPlayer = outgoing

        outgoing.removeListener(this)
        outgoing.pauseAtEndOfMediaItems = true

        val attributes = createAudioAttributes()
        outgoing.setAudioAttributes(attributes, false)
        nextPlayer.setAudioAttributes(attributes, PlayerPreferences.handleAudioFocus)

        player = nextPlayer
        nextPlayer.addListener(this)
        nextPlayer.addAnalyticsListener(PlaybackStatsListener(false, this))

        crossfadePairListener?.let { (p, l) -> runCatching { p.removeListener(l) }.let { } }
        val pairListener = object : Player.Listener {
            private fun follow() {
                val out = fadingPlayer
                if (!isCrossfading || out == null) {
                    nextPlayer.removeListener(this)
                    return
                }
                if (!nextPlayer.playWhenReady) {
                    out.pause()
                    return
                }
                val finished = out.playbackState == Player.STATE_ENDED ||
                    (out.duration > 0 && out.currentPosition >= out.duration - 250)
                if (!finished && !out.playWhenReady) out.play()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) = follow()
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = follow()
        }
        nextPlayer.addListener(pairListener)
        crossfadePairListener = nextPlayer to pairListener

        swappingCrossfade = true
        try {
            onAudioSessionIdChanged(nextPlayer.audioSessionId)
            onMediaItemTransition(player.currentMediaItem, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
            updateMediaSessionMetadata()
            updatePlaybackState()
            if (isNotificationStarted) updateNotification()
        } finally {
            swappingCrossfade = false
        }
    }

    private fun abortCrossfade() {
        crossfadeJob?.cancel()
        crossfadeJob = null
        cleanupCrossfade()
        runCatching { player.volume = 1f }.let { }
    }

    private fun cleanupCrossfade() {
        crossfadePairListener?.let { (p, l) -> runCatching { p.removeListener(l) }.let { } }
        crossfadePairListener = null
        listOfNotNull(incomingPlayer, fadingPlayer).forEach { extra ->
            runCatching {
                extra.stop()
                extra.clearMediaItems()
                extra.release()
            }.let { }
        }
        incomingPlayer = null
        fadingPlayer = null
        isCrossfading = false
    }

    private fun createAudioAttributes() = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    private fun createExoPlayer(handleAudioFocus: Boolean): ExoPlayer =
        ExoPlayer.Builder(this, createRendersFactory(), createMediaSourceFactory())
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        30_000,
                        120_000,
                        1_500,
                        3_000
                    )
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build()
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setAudioAttributes(
                /* audioAttributes = */
                createAudioAttributes(),
                /* handleAudioFocus = */
                handleAudioFocus
            )
            .setUsePlatformDiagnostics(false)
            .build()
            .apply {
                skipSilenceEnabled = PlayerPreferences.skipSilence
            }

    @Suppress("CyclomaticComplexMethod")
    private fun maybeSponsorBlock() {
        poiTimestamp = null

        if (!PlayerPreferences.sponsorBlockEnabled) {
            sponsorBlockJob?.cancel()
            sponsorBlockJob?.invokeOnCompletion { sponsorBlockJob = null }
            return
        }

        sponsorBlockJob?.cancel()
        sponsorBlockJob = coroutineScope.launch {
            mediaItemState.onStart { emit(mediaItemState.value) }.collectLatest { mediaItem ->
                poiTimestamp = null
                val videoId = mediaItem?.mediaId
                    ?.removePrefix("https://youtube.com/watch?v=")
                    ?.takeIf { it.isNotBlank() } ?: return@collectLatest

                SponsorBlock
                    .segments(videoId)
                    ?.onSuccess { segments ->
                        poiTimestamp =
                            segments.find { it.category == Category.PoiHighlight }?.start?.inWholeMilliseconds
                    }
                    ?.map { segments ->
                        segments
                            .sortedBy { it.start.inWholeMilliseconds }
                            .filter { it.action == Action.Skip }
                    }
                    ?.mapCatching { segments ->
                        suspend fun playerState() = withContext(Dispatchers.Main) {
                            player.currentPosition to player.playbackParameters.speed.toDouble()
                        }

                        suspend fun seek(millis: Long) =
                            withContext(Dispatchers.Main) { player.seekTo(millis) }

                        val ctx = currentCoroutineContext()
                        val lastSegmentEnd =
                            segments.lastOrNull()?.end?.inWholeMilliseconds ?: return@mapCatching

                        @Suppress("LoopWithTooManyJumpStatements")
                        do {
                            val (pos, speed) = playerState()
                            if (lastSegmentEnd < pos) {
                                // All segments passed; only a backwards seek can bring one back
                                delay(1.seconds)
                                continue
                            }

                            val nextSegment =
                                segments.firstOrNull { pos < it.end.inWholeMilliseconds }

                            if (nextSegment == null) {
                                delay(1.seconds)
                                continue
                            }

                            // Wait for next segment
                            if (nextSegment.start.inWholeMilliseconds > pos) {
                                val timeNextSegment = nextSegment.start.inWholeMilliseconds - pos
                                delay((timeNextSegment / speed).milliseconds)
                            }

                            val (currentPos, _) = playerState()
                            if (currentPos.milliseconds !in nextSegment.start..nextSegment.end) {
                                // Player is not in the segment for some reason, maybe the user seeked in the meantime
                                delay(500.milliseconds)
                                continue
                            }

                            seek(nextSegment.end.inWholeMilliseconds)
                        } while (ctx.isActive)
                    }?.onFailure {
                        it.printStackTrace()
                    }
            }
        }
    }

    private fun maybeBassBoost() {
        if (!PlayerPreferences.bassBoost) {
            runCatching {
                bassBoost?.enabled = false
                bassBoost?.release()
            }.let { }
            bassBoost = null
            maybeNormalizeVolume()
            return
        }

        if (player.audioSessionId == C.AUDIO_SESSION_ID_UNSET) return

        runCatching {
            if (bassBoost == null) bassBoost = BassBoost(0, player.audioSessionId)
            bassBoost?.setStrength(PlayerPreferences.bassBoostLevel.toShort())
            bassBoost?.enabled = true
        }.onFailure {
            toast(getString(R.string.error_bassboost_init))
        }
    }

    private fun interpolateBandGainDb(centerHz: Int, targetFrequencies: IntArray, gains: FloatArray): Float {
        val logCenter = kotlin.math.ln(centerHz.coerceAtLeast(1).toDouble())
        val firstLog = kotlin.math.ln(targetFrequencies.first().toDouble())
        val lastLog = kotlin.math.ln(targetFrequencies.last().toDouble())
        if (logCenter <= firstLog) return gains.first()
        if (logCenter >= lastLog) return gains.last()
        for (i in 0 until targetFrequencies.lastIndex) {
            val lo = kotlin.math.ln(targetFrequencies[i].toDouble())
            val hi = kotlin.math.ln(targetFrequencies[i + 1].toDouble())
            if (logCenter in lo..hi) {
                val fraction = ((logCenter - lo) / (hi - lo)).toFloat()
                return gains[i] + (gains[i + 1] - gains[i]) * fraction
            }
        }
        return 0f
    }

    private fun computeBandExtraGainDb(centerHz: Int): Float {
        var extraDb = PlayerPreferences.preampGain
        if (PlayerPreferences.bassReducer) {
            val cutMaxDb = (PlayerPreferences.bassReducerLevel / 100f).coerceIn(0f, 10f)
            val bassWeight = when {
                centerHz <= 125 -> 1f
                centerHz <= 250 -> 0.65f
                centerHz <= 500 -> 0.25f
                else -> 0f
            }
            extraDb -= cutMaxDb * bassWeight
        }
        if (PlayerPreferences.trebleBoost) {
            val boostMaxDb = (PlayerPreferences.trebleBoostLevel / 100f).coerceIn(0f, 10f)
            val trebleWeight = when {
                centerHz >= 8000 -> 1f
                centerHz >= 4000 -> 0.7f
                centerHz >= 2000 -> 0.3f
                else -> 0f
            }
            extraDb += boostMaxDb * trebleWeight
        }
        return extraDb
    }

    private fun shouldEnableInAppEqualizer(): Boolean =
        PlayerPreferences.inAppEqualizerEnabled ||
            PlayerPreferences.bassReducer ||
            PlayerPreferences.trebleBoost ||
            PlayerPreferences.preampGain != 0f

    private fun maybeInAppEqualizer() {
        if (!shouldEnableInAppEqualizer()) {
            runCatching { inAppEqualizer?.enabled = false }
            inAppEqualizer?.release()
            inAppEqualizer = null
            return
        }
        if (player.audioSessionId == C.AUDIO_SESSION_ID_UNSET) return

        runCatching {
            val effect = inAppEqualizer ?: Equalizer(0, player.audioSessionId).also {
                inAppEqualizer = it
            }
            val range = effect.bandLevelRange
            val targetFrequencies = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
            val gains = if (PlayerPreferences.inAppEqualizerEnabled) {
                floatArrayOf(
                    PlayerPreferences.equalizerBand31,
                    PlayerPreferences.equalizerBand62,
                    PlayerPreferences.equalizerBand125,
                    PlayerPreferences.equalizerBand250,
                    PlayerPreferences.equalizerBand500,
                    PlayerPreferences.equalizerBand1000,
                    PlayerPreferences.equalizerBand2000,
                    PlayerPreferences.equalizerBand4000,
                    PlayerPreferences.equalizerBand8000,
                    PlayerPreferences.equalizerBand16000
                )
            } else {
                FloatArray(targetFrequencies.size)
            }
            for (band in 0 until effect.numberOfBands.toInt()) {
                val centerHz = (effect.getCenterFreq(band.toShort()) / 1000).coerceAtLeast(1)
                val bandDb = interpolateBandGainDb(centerHz, targetFrequencies, gains) +
                    computeBandExtraGainDb(centerHz)
                val level = (bandDb * 100f).toInt().coerceIn(range[0].toInt(), range[1].toInt())
                effect.setBandLevel(band.toShort(), level.toShort())
            }
            check(effect.setEnabled(true) == AudioEffect.SUCCESS) {
                "The in-app equalizer could not be enabled for this audio session."
            }
        }.onFailure {
            inAppEqualizer?.release()
            inAppEqualizer = null
            toast(getString(R.string.no_equalizer_installed))
        }
    }

    private fun maybeVirtualizer() {
        if (!PlayerPreferences.virtualizerEnabled) {
            runCatching { virtualizer?.enabled = false }
            virtualizer?.release()
            virtualizer = null
            return
        }
        if (player.audioSessionId == C.AUDIO_SESSION_ID_UNSET) return

        runCatching {
            val effect = virtualizer ?: Virtualizer(0, player.audioSessionId).also {
                virtualizer = it
            }
            check(effect.strengthSupported) { "This device does not support 3D audio." }
            effect.setStrength(700.toShort())
            check(effect.setEnabled(true) == AudioEffect.SUCCESS) {
                "The 3D audio effect could not be enabled."
            }
        }.onFailure {
            PlayerPreferences.virtualizerEnabled = false
            virtualizer?.release()
            virtualizer = null
        }
    }

    private fun createVendorAudioEffect(
        effectType: java.util.UUID,
        implementationUuid: java.util.UUID,
        audioSessionId: Int
    ): AudioEffect {
        val constructor = AudioEffect::class.java.getDeclaredConstructor(
            java.util.UUID::class.java,
            java.util.UUID::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!
        )
        constructor.isAccessible = true
        return constructor.newInstance(effectType, implementationUuid, 0, audioSessionId)
    }

    private fun maybeDoubleAtmos() {
        if (!PlayerPreferences.doubleAtmosEnabled) {
            runCatching { doubleAtmosEffect?.enabled = false }
            doubleAtmosEffect?.release()
            doubleAtmosEffect = null
            return
        }
        if (player.audioSessionId == C.AUDIO_SESSION_ID_UNSET) return

        runCatching {
            val descriptor = AudioEffect.queryEffects().orEmpty().firstOrNull { candidate ->
                val identity = "${candidate.name} ${candidate.implementor}"
                identity.contains("atmos", ignoreCase = true)
            } ?: error("A Dolby Atmos effect is not exposed by this device.")
            val effect = doubleAtmosEffect ?: createVendorAudioEffect(
                descriptor.type,
                descriptor.uuid,
                player.audioSessionId
            ).also { doubleAtmosEffect = it }
            check(effect.setEnabled(true) == AudioEffect.SUCCESS) {
                "The system Atmos effect could not be enabled for this audio session."
            }
        }.onFailure { error ->
            PlayerPreferences.doubleAtmosEnabled = false
            doubleAtmosEffect?.release()
            doubleAtmosEffect = null
            Log.w(TAG, "Dolby Atmos could not be enabled for this audio session", error)
            toast(getString(R.string.spatial_audio_not_supported))
        }
    }

    private fun maybeReverb() {
        if (PlayerPreferences.reverb == PlayerPreferences.Reverb.None) {
            runCatching {
                reverb?.enabled = false
                player.clearAuxEffectInfo()
                reverb?.release()
            }.let { }
            reverb = null
            return
        }

        if (player.audioSessionId == C.AUDIO_SESSION_ID_UNSET) return

        runCatching {
            if (reverb == null) reverb = PresetReverb(1, player.audioSessionId)
            reverb?.preset = PlayerPreferences.reverb.preset
            reverb?.enabled = true
            reverb?.id?.let { player.setAuxEffectInfo(AuxEffectInfo(it, 1f)) }
        }.let { }
    }

    private fun maybeShowSongCoverInLockScreen() = handler.post {
        val bitmap = if (isAtLeastAndroid13 || AppearancePreferences.isShowingThumbnailInLockscreen) {
            bitmapProvider.bitmap
        } else {
            null
        }
        val uri = player.mediaMetadata.artworkUri?.toString()?.thumbnail(512)

        metadataBuilder.putBitmap(MediaMetadata.METADATA_KEY_ART, bitmap)
        metadataBuilder.putString(MediaMetadata.METADATA_KEY_ART_URI, uri)

        metadataBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, bitmap)
        metadataBuilder.putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, uri)

        if (isAtLeastAndroid13 && player.currentMediaItemIndex == 0) {
            metadataBuilder.putText(
                MediaMetadata.METADATA_KEY_TITLE,
                "${player.mediaMetadata.title} "
            )
        }

        mediaSession.setMetadata(metadataBuilder.build())
    }

    private fun maybeResumePlaybackWhenDeviceConnected() {
        if (!isAtLeastAndroid6) return

        if (!PlayerPreferences.resumePlaybackWhenDeviceConnected) {
            audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback)
            audioDeviceCallback = null
            return
        }
        if (audioManager == null) audioManager = getSystemService<AudioManager>()
        audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback)

        audioDeviceCallback = object : AudioDeviceCallback() {
            private fun canPlayMusic(audioDeviceInfo: AudioDeviceInfo) =
                audioDeviceInfo.isSink && (
                    audioDeviceInfo.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        audioDeviceInfo.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        audioDeviceInfo.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                    )
                    .let {
                        if (!isAtLeastAndroid8) {
                            it
                        } else {
                            it || audioDeviceInfo.type == AudioDeviceInfo.TYPE_USB_HEADSET
                        }
                    }

            override fun onAudioDevicesAdded(addedDevices: Array<AudioDeviceInfo>) {
                if (!player.isPlaying && addedDevices.any(::canPlayMusic)) player.play()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<AudioDeviceInfo>) = Unit
        }

        audioManager?.registerAudioDeviceCallback(audioDeviceCallback, handler)
    }

    private fun openEqualizer() =
        EqualizerIntentBundleAccessor.sendOpenEqualizer(player.audioSessionId)

    private fun closeEqualizer() =
        EqualizerIntentBundleAccessor.sendCloseEqualizer(player.audioSessionId)

    private fun updatePlaybackState() = coroutineScope.launch {
        playbackStateMutex.withLock {
            withContext(Dispatchers.Main) {
                mediaSession.setPlaybackState(
                    stateBuilder
                        .setActiveQueueItemId(player.currentMediaItemIndex.toLong())
                        .setState(
                            player.androidPlaybackState,
                            player.currentPosition,
                            player.playbackParameters.speed,
                            SystemClock.elapsedRealtime()
                        )
                        .setBufferedPosition(player.bufferedPosition)
                        .build()
                )
            }
        }
    }

    private val Player.androidPlaybackState
        get() = when (playbackState) {
            Player.STATE_BUFFERING -> if (playWhenReady) PlaybackState.STATE_BUFFERING else PlaybackState.STATE_PAUSED
            Player.STATE_READY -> if (playWhenReady) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
            Player.STATE_ENDED -> PlaybackState.STATE_STOPPED
            Player.STATE_IDLE -> PlaybackState.STATE_NONE
            else -> PlaybackState.STATE_NONE
        }

    private fun updateMediaSessionMetadata() {
        metadataBuilder
            .putText(
                MediaMetadata.METADATA_KEY_TITLE,
                player.mediaMetadata.title?.toString().orEmpty()
            )
            .putText(
                MediaMetadata.METADATA_KEY_ARTIST,
                player.mediaMetadata.artist?.toString().orEmpty()
            )
            .putText(
                MediaMetadata.METADATA_KEY_ALBUM,
                player.mediaMetadata.albumTitle?.toString().orEmpty()
            )
        if (player.duration != C.TIME_UNSET) {
            metadataBuilder.putLong(MediaMetadata.METADATA_KEY_DURATION, player.duration)
        }
        mediaSession.setMetadata(metadataBuilder.build())
    }

    // legacy behavior may cause inconsistencies, but not available on sdk 24 or lower
    @Suppress("DEPRECATION")
    override fun onEvents(player: Player, events: Player.Events) {
        // Metadata lives in the timeline/media item; pushing it over IPC on every event is wasteful
        if (
            events.containsAny(
                Player.EVENT_MEDIA_METADATA_CHANGED,
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_TIMELINE_CHANGED
            ) && player.duration != C.TIME_UNSET
        ) {
            updateMediaSessionMetadata()
        }

        if (
            events.containsAny(
                Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_IS_LOADING_CHANGED,
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_PLAYBACK_PARAMETERS_CHANGED
            )
        ) updatePlaybackState()

        if (
            !events.containsAny(
                Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_IS_LOADING_CHANGED,
                Player.EVENT_MEDIA_METADATA_CHANGED
            )
        ) {
            return
        }

        val notification = notification()

        if (notification == null) {
            if (wasSystemRestart) return
            isNotificationStarted = false
            stopForeground(false)
            closeEqualizer()
            ServiceNotifications.default.cancel(this)
            return
        }

        if (player.shouldBePlaying && !isNotificationStarted) {
            isNotificationStarted = true
            startForegroundService(this@PlayerService, intent<PlayerService>())
            startForeground()
            openEqualizer()
        } else if (isNotificationStarted) {
            if (!player.shouldBePlaying) closeEqualizer() else openEqualizer()
            updateNotification()
        }
    }

    private fun notification(): (NotificationCompat.Builder.() -> NotificationCompat.Builder)? {
        if (player.currentMediaItem == null) return null

        val mediaMetadata = player.mediaMetadata

        bitmapProvider.load(mediaMetadata.artworkUri) {
            maybeShowSongCoverInLockScreen()
            updateNotification()
        }

        return {
            @Suppress("DEPRECATION")
            this
                .setContentTitle(mediaMetadata.title?.toString().orEmpty())
                .setContentText(mediaMetadata.artist?.toString().orEmpty())
                .setSubText(player.playerError?.message)
                .setLargeIcon(bitmapProvider.bitmap)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setSmallIcon(
                    player.playerError?.let { R.drawable.alert_circle } ?: R.drawable.app_icon
                )
                .setOngoing(false)
                .setContentIntent(
                    activityPendingIntent<MainActivity>(
                        requestCode = 4102,
                        flags = PendingIntent.FLAG_UPDATE_CURRENT
                    ) { putExtra(EXTRA_OPEN_PLAYER, true) }
                )
                .setDeleteIntent(broadcastPendingIntent<NotificationDismissReceiver>())
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .addAction(
                    R.drawable.play_skip_back,
                    getString(R.string.skip_back),
                    notificationActionReceiver.previous.pendingIntent
                )
                .let {
                    if (player.shouldBePlaying) {
                        it.addAction(
                            R.drawable.pause,
                            getString(R.string.pause),
                            notificationActionReceiver.pause.pendingIntent
                        )
                    } else {
                        it.addAction(
                            R.drawable.play,
                            getString(R.string.play),
                            notificationActionReceiver.play.pendingIntent
                        )
                    }
                }
                .addAction(
                    R.drawable.play_skip_forward,
                    getString(R.string.skip_forward),
                    notificationActionReceiver.next.pendingIntent
                )
                .addAction(
                    if (isLikedState.value) R.drawable.heart else R.drawable.heart_outline,
                    getString(R.string.like),
                    notificationActionReceiver.like.pendingIntent
                )
                .addAction(
                    if (PlayerPreferences.trackLoopEnabled) R.drawable.repeat_on else R.drawable.repeat,
                    getString(R.string.queue_loop),
                    notificationActionReceiver.loop.pendingIntent
                )
                .setStyle(
                    androidx.media.app.NotificationCompat.MediaStyle()
                        .setShowActionsInCompactView(0, 1, 2)
                        .setMediaSession(MediaSessionCompat.Token.fromToken(mediaSession.sessionToken))
                )
        }
    }

    private fun updateNotification() = runCatching {
        handler.post {
            notification()?.let { ServiceNotifications.default.sendNotification(this, it) }
        }
    }

    private fun startForeground() {
        notification()?.let { content ->
            isNotificationStarted = true
            ServiceNotifications.default.startForeground(this, content)
        }
    }

    private fun createMediaSourceFactory() = DefaultMediaSourceFactory(
        /* dataSourceFactory = */
        createYouTubeDataSourceResolverFactory(
            findMediaItem = { videoId ->
                withContext(Dispatchers.Main) {
                    player.findNextMediaItemById(videoId)
                }
            },
            context = applicationContext,
            cache = cache,
            offlineCache = offlineCache
        ),
        /* extractorsFactory = */
        DefaultExtractorsFactory()
    ).setLoadErrorHandlingPolicy(
        object : DefaultLoadErrorHandlingPolicy() {
            override fun isEligibleForFallback(exception: IOException) = true
        }
    )

    private fun createRendersFactory() = object : DefaultRenderersFactory(this) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean
        ): AudioSink {
            val minimumSilenceDuration =
                PlayerPreferences.minimumSilence.coerceIn(1000L..2_000_000L)

            @Suppress("DEPRECATION")
            return DefaultAudioSink.Builder(applicationContext)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
                .setAudioOffloadSupportProvider(
                    DefaultAudioOffloadSupportProvider(applicationContext)
                )
                .setAudioProcessorChain(
                    DefaultAudioProcessorChain(
                        arrayOf(stereoBalanceAudioProcessor),
                        SilenceSkippingAudioProcessor(
                            /* minimumSilenceDurationUs = */
                            minimumSilenceDuration,
                            /* silenceRetentionRatio = */
                            0.01f,
                            /* maxSilenceToKeepDurationUs = */
                            minimumSilenceDuration,
                            /* minVolumeToKeepPercentageWhenMuting = */
                            0,
                            /* silenceThresholdLevel = */
                            256
                        ),
                        SonicAudioProcessor()
                    )
                )
                .build()
                .apply {
                    if (isAtLeastAndroid10) setOffloadMode(AudioSink.OFFLOAD_MODE_DISABLED)
                }
        }
    }

    @Stable
    inner class Binder : AndroidBinder() {
        val player: ExoPlayer
            get() = this@PlayerService.player

        val cache: Cache
            get() = this@PlayerService.cache

        val offlineCache: Cache
            get() = this@PlayerService.offlineCache

        fun offlineMediaType(mediaId: String): String? {
            val qualities = PlayerPreferences.StreamQuality.entries.map { it.key }
            return listOf(EventMediaType.SONG, EventMediaType.VIDEO).firstOrNull { type ->
                qualities.any { quality ->
                    val key = "$mediaId|$type|$quality"
                    val length = ContentMetadata.getContentLength(offlineCache.getContentMetadata(key))
                    length > 0L && offlineCache.isCached(key, 0L, length)
                }
            }
        }

        val mediaSession
            get() = this@PlayerService.mediaSession

        val sleepTimerMillisLeft: StateFlow<Long?>?
            get() = timerJob?.millisLeft

        private var radioJob: Job? = null

        var isLoadingRadio by mutableStateOf(false)
            private set

        var invincible
            get() = isInvincibilityEnabled
            set(value) {
                PlayerPreferences.isInvincibilityEnabled = value
            }

        val poiTimestamp get() = this@PlayerService.poiTimestamp

        fun setBitmapListener(listener: ((Bitmap?) -> Unit)?) = bitmapProvider.setListener(listener)

        fun startSleepTimer(delayMillis: Long) {
            timerJob?.cancel()

            timerJob = coroutineScope.timer(delayMillis) {
                ServiceNotifications.sleepTimer.sendNotification(this@PlayerService) {
                    this
                        .setContentTitle(getString(R.string.sleep_timer_ended))
                        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                        .setAutoCancel(true)
                        .setOnlyAlertOnce(true)
                        .setShowWhen(true)
                        .setSmallIcon(R.drawable.app_icon)
                }

                handler.post {
                    player.pause()
                    player.stop()
                }
            }
        }

        fun cancelSleepTimer() {
            timerJob?.cancel()
            timerJob = null
        }

        fun setupRadio(endpoint: NavigationEndpoint.Endpoint.Watch?) =
            startRadio(endpoint = endpoint, justAdd = true)

        fun playRadio(endpoint: NavigationEndpoint.Endpoint.Watch?) =
            startRadio(endpoint = endpoint, justAdd = false)

        private fun resolveSeedMediaType(): String =
            player.currentMediaItem?.mediaMetadata?.extras?.songBundle?.wrapperMediaType
                ?.takeIf { it == EventMediaType.SONG || it == EventMediaType.VIDEO }
                ?: EventMediaType.SONG

        private suspend fun fetchRadioItems(
            radioData: YouTubeRadio,
            isExplicitPlaylist: Boolean
        ): List<MediaItem> {
            val rawItems = try {
                radioData.process().let { Database.filterBlacklistedSongs(it) }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                emptyList()
            }
            if (isExplicitPlaylist) return rawItems
            val fresh = rawItems.filterNot { it.mediaId in recentAutoQueueIds }
            return (if (fresh.isNotEmpty()) fresh else rawItems).shuffled()
        }

        private fun applyRadioItems(items: List<MediaItem>, justAdd: Boolean) {
            if (!justAdd) {
                player.forcePlayFromBeginning(items)
                return
            }
            val queuedIds = player.currentTimeline.mediaItems.mapTo(mutableSetOf()) { it.mediaId }
            val additions = items.filterNot { it.mediaId in queuedIds }
            if (additions.isNotEmpty()) {
                player.addMediaItems(additions)
                additions.forEach { recordRecentAutoQueueId(it.mediaId) }
            }
        }

        private fun startRadio(endpoint: NavigationEndpoint.Endpoint.Watch?, justAdd: Boolean) {
            radioJob?.cancel()
            cancelRadioProcessing()
            radio = null

            val isExplicitPlaylist = endpoint?.playlistId?.let {
                it.isNotBlank() && !it.startsWith("RD")
            } == true
            endpoint?.videoId?.let(::recordRecentAutoQueueId)

            val radioData = YouTubeRadio(
                videoId = endpoint?.videoId,
                playlistId = endpoint?.playlistId,
                playlistSetVideoId = endpoint?.playlistSetVideoId,
                parameters = endpoint?.params,
                mediaType = if (isExplicitPlaylist) null else resolveSeedMediaType()
            )
            radio = radioData
            isLoadingRadio = true
            radioJob = coroutineScope.launch {
                try {
                    val items = fetchRadioItems(radioData, isExplicitPlaylist)
                    withContext(Dispatchers.Main) {
                        if (radio === radioData) applyRadioItems(items, justAdd)
                    }
                } finally {
                    withContext(Dispatchers.Main) {
                        if (radio === radioData) isLoadingRadio = false
                    }
                }
            }
        }

        fun stopRadio() {
            isLoadingRadio = false
            radioJob?.cancel()
            radioJob = null
            cancelRadioProcessing()
            radio = null
        }

        /**
         * This method should ONLY be called when the application (sc. activity) is in the foreground!
         */
        fun restartForegroundOrStop() {
            player.pause()
            PlayerPreferences.isInvincibilityEnabled = false
            stopForeground(true)
            stopSelf()
        }

        fun isCached(song: SongWithContentLength) = isOfflineCached(
            mediaId = song.song.id,
            legacyLength = song.contentLength,
            mediaType = null,
            allowAnyQuality = true
        )

        fun isOfflineCached(
            mediaId: String,
            legacyLength: Long? = null,
            mediaType: String? = null,
            quality: String = PlayerPreferences.streamQuality.key,
            allowAnyQuality: Boolean = false
        ): Boolean {
            val mediaTypes = if (mediaType != null) {
                listOf(mediaType)
            } else {
                listOf(EventMediaType.SONG, EventMediaType.VIDEO)
            }
            val qualities = if (allowAnyQuality) {
                (listOf(quality) + PlayerPreferences.StreamQuality.entries.map { it.key }).distinct()
            } else {
                listOf(quality)
            }
            val hasCompleteVariant = mediaTypes.any { type ->
                qualities.any { selectedQuality ->
                    val key = "$mediaId|$type|$selectedQuality"
                    val length = ContentMetadata.getContentLength(offlineCache.getContentMetadata(key))
                    length > 0L && offlineCache.isCached(key, 0L, length)
                }
            }
            if (hasCompleteVariant) return true
            if (mediaType == EventMediaType.SONG) return false
            return legacyLength?.let { cache.isCached(mediaId, 0L, it) } ?: false
        }

        fun removeOfflineCache(mediaId: String) {
            offlineCache.keys.filter { it.startsWith("$mediaId|") }.forEach(offlineCache::removeResource)
            cache.removeResource(mediaId)
            cache.keys.filter { it.startsWith("$mediaId|") }.forEach(cache::removeResource)
        }

        fun setStreamQuality(value: PlayerPreferences.StreamQuality) {
            PlayerPreferences.streamQuality = value
        }

        fun playFromSearch(query: String) {
            coroutineScope.launch {
                Innertube.searchPage(
                    body = SearchBody(
                        query = query,
                        params = Innertube.SearchFilter.Song.value
                    ),
                    fromMusicShelfRendererContent = Innertube.SongItem.Companion::from
                )
                    ?.getOrNull()
                    ?.items
                    ?.firstOrNull()
                    ?.info
                    ?.endpoint
                    ?.let { playRadio(it) }
            }
        }
    }

    private fun likeAction() = mediaItemState.value?.let { mediaItem ->
        query {
            runCatching {
                Database.like(
                    songId = mediaItem.mediaId,
                    likedAt = if (isLikedState.value) null else System.currentTimeMillis()
                )
            }.let { }
        }
    }.let { }

    private fun loopAction() {
        PlayerPreferences.trackLoopEnabled = !PlayerPreferences.trackLoopEnabled
    }

    private inner class SessionCallback : MediaSession.Callback() {
        override fun onPlay() = player.play()
        override fun onPause() = player.pause()
        override fun onSkipToPrevious() = runCatching(player::forceSeekToPrevious).let { }
        override fun onSkipToNext() = runCatching(player::forceSeekToNext).let { }
        override fun onSeekTo(pos: Long) = player.seekTo(pos)
        override fun onStop() = player.pause()
        override fun onRewind() = player.seekToDefaultPosition()
        override fun onSkipToQueueItem(id: Long) =
            runCatching { player.seekToDefaultPosition(id.toInt()) }.let { }

        override fun onSetPlaybackSpeed(speed: Float) {
            PlayerPreferences.speed = speed.coerceIn(0.01f..2f)
        }

        override fun onPlayFromSearch(query: String?, extras: Bundle?) {
            if (query.isNullOrBlank()) return
            binder.playFromSearch(query)
        }

        override fun onCustomAction(action: String, extras: Bundle?) {
            super.onCustomAction(action, extras)
            when (action) {
                LIKE_ACTION -> likeAction()
                LOOP_ACTION -> loopAction()
            }
        }
    }

    inner class NotificationActionReceiver internal constructor() :
        ActionReceiver("app.exmusic.exilonium") {
        val pause by action { _, _ ->
            player.pause()
        }
        val play by action { _, _ ->
            player.play()
        }
        val next by action { _, _ ->
            player.forceSeekToNext()
        }
        val previous by action { _, _ ->
            player.forceSeekToPrevious()
        }
        val like by action { _, _ ->
            likeAction()
        }
        val loop by action { _, _ ->
            loopAction()
        }
    }

    class NotificationDismissReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = with(context) {
            stopService(intent<PlayerService>())
            Unit
        }
    }

    companion object {
        private const val DEFAULT_CACHE_DIRECTORY = "exoplayer"
        private const val OFFLINE_CACHE_DIRECTORY = "offline-downloads"
        private const val PRECACHE_CHUNK_LENGTH = 512 * 1024L

        @Volatile
        private var databaseProvider: StandaloneDatabaseProvider? = null

        fun createDatabaseProvider(context: Context): StandaloneDatabaseProvider =
            databaseProvider ?: synchronized(this) {
                databaseProvider ?: StandaloneDatabaseProvider(context.applicationContext).also {
                    databaseProvider = it
                }
            }
        fun createCache(
            context: Context,
            directoryName: String = DEFAULT_CACHE_DIRECTORY,
            size: ExoPlayerDiskCacheSize = DataPreferences.exoPlayerDiskCacheMaxSize
        ) = with(context) {
            val cacheEvictor = when (size) {
                ExoPlayerDiskCacheSize.Unlimited -> NoOpCacheEvictor()
                else -> LeastRecentlyUsedCacheEvictor(size.bytes)
            }

            val directory = noBackupFilesDir.resolve(directoryName).apply {
                if (!exists()) mkdir()
            }

            SimpleCache(directory, cacheEvictor, createDatabaseProvider(context))
        }

        /**
         * Restates a resolution failure as the matching playback exception, so the player surfaces
         * why a song would not play rather than a generic error.
         */
        private fun Throwable.asPlaybackException(): PlaybackException = when (this) {
            is LoginRequiredPlaybackException -> LoginRequiredException(this)
            is UnplayablePlaybackException -> UnplayableException(this)
            is NoPlayableFormatException -> PlayableFormatNotFoundException(this)
            is InnertubeVideoIdMismatchException -> VideoIdMismatchException(this)
            is PlaybackStatusException -> RestrictedVideoException(this)
            else -> UnplayableException(this)
        }

        @Volatile
        private var zemerCipherInitialized = false

        private fun ensureZemerCipherInitialized(context: Context) {
            if (zemerCipherInitialized) return
            synchronized(this) {
                if (zemerCipherInitialized) return
                ZemerCipher.initialize(
                    context = context.applicationContext,
                    debugLogging = BuildConfig.DEBUG
                )
                zemerCipherInitialized = true
            }
        }

        /**
         * Resolves a stream according to [source], falling back to Zemer Cipher or yt-dlp when
         * YouTube Music could not produce a playable URL and the user allows it.
         */
        private suspend fun resolveStream(
            context: Context,
            mediaId: String,
            mediaType: String,
            quality: String,
            source: PlayerPreferences.StreamSource
        ): ResolvedStream {
            val expectedMediaType = if (mediaType == EventMediaType.SONG) {
                PlaybackMediaType.SONG
            } else {
                PlaybackMediaType.VIDEO
            }
            val wasGated = BotGate.isUp
            val attempt = if (source.useYouTubeMusic) {
                resolveFromConfiguredMusicSources(
                    context = context,
                    mediaId = mediaId,
                    expectedMediaType = expectedMediaType,
                    quality = quality
                )
            } else {
                StreamResolutionAttempt()
            }
            attempt.stream?.let { return it }

            if (!source.useYouTubeDl) throw attempt.error ?: UnplayableException()
            attempt.error?.let { if (wasGated && it.isBotCheck) throw it }

            val youtubeDlAttempt = attemptStreamResolution(attempt.error) {
                resolveFromYouTubeDl(mediaId, quality)
            }
            return youtubeDlAttempt.stream
                ?: throw youtubeDlAttempt.error ?: UnplayableException()
        }

        /**
         * Tries the configured Music API, Zemer Cipher, and (for songs only) NewPipe
         * in priority order. The first successful resolver wins.
         */
        private suspend fun resolveFromConfiguredMusicSources(
            context: Context,
            mediaId: String,
            expectedMediaType: PlaybackMediaType,
            quality: String
        ): StreamResolutionAttempt {
            val contexts = app.exmusic.providers.innertube.models.Context.PlaybackContexts

            var attempt = attemptStreamResolution {
                resolveFromYouTubeMusic(mediaId, contexts, expectedMediaType, quality)
            }
            attempt.stream?.let { return attempt }

            attempt = attemptStreamResolution(attempt.error) {
                resolveFromZemerCipher(context, mediaId, expectedMediaType, quality)
            }
            attempt.stream?.let { return attempt }

            attempt = attemptStreamResolution(attempt.error) {
                resolveFromNewPipe(mediaId, quality)
            }
            return attempt
        }

        private suspend fun attemptStreamResolution(
            previousError: Throwable? = null,
            resolver: suspend () -> ResolvedStream
        ): StreamResolutionAttempt = runCatching {
            resolver()
        }.fold(
            onSuccess = { StreamResolutionAttempt(stream = it) },
            onFailure = { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                previousError?.let(error::addSuppressed)
                StreamResolutionAttempt(error = error)
            }
        )

        private suspend fun fetchZemerPlayerResponse(
            webContext: app.exmusic.providers.innertube.models.Context,
            mediaId: String,
            sts: String?,
            playerRequestPoToken: String?
        ): app.exmusic.providers.innertube.models.PlayerResponse {
            val response = Innertube.player(
                body = PlayerBody(
                    context = webContext,
                    videoId = mediaId,
                    playbackContext = sts?.let {
                        PlayerBody.PlaybackContext(
                            PlayerBody.PlaybackContext.ContentPlaybackContext(signatureTimestamp = it)
                        )
                    },
                    serviceIntegrityDimensions = playerRequestPoToken?.let {
                        PlayerBody.ServiceIntegrityDimensions(poToken = it)
                    }
                ),
                checkIsValid = false,
                contexts = listOf(webContext)
            )?.getOrElse { throw it.asPlaybackException() } ?: throw UnplayableException()

            when (val status = response.playabilityStatus?.status) {
                "OK" -> Unit
                "LOGIN_REQUIRED" -> throw LoginRequiredException(null)
                "UNPLAYABLE" -> throw UnplayableException(null)
                else -> throw UnplayableException(PlaybackStatusException(status, response.playabilityStatus?.reason))
            }

            return response
        }

        private suspend fun buildZemerStreamUri(
            mediaId: String,
            format: app.exmusic.providers.innertube.models.PlayerResponse.StreamingData.AdaptiveFormat,
            cpn: String?,
            streamingDataPoToken: String?
        ): Uri {
            val baseUrl = format.signatureCipher
                ?.let { CipherDeobfuscator.deobfuscateStreamUrl(it, mediaId) }
                ?: format.url
                ?: throw UnplayableException()
            val resolvedUrl = CipherDeobfuscator.transformNParamInUrl(baseUrl)

            return resolvedUrl.toUri().buildUpon().apply {
                cpn?.let { appendQueryParameter("cpn", it) }
                streamingDataPoToken?.let { appendQueryParameter("pot", it) }
            }.build()
        }

        private suspend fun resolveZemerClient(
            webContext: app.exmusic.providers.innertube.models.Context,
            mediaId: String,
            sts: String?,
            poToken: com.zemer.cipher.potoken.PoTokenResult?,
            expectedMediaType: PlaybackMediaType,
            quality: String
        ): ResolvedStream {
            val response = fetchZemerPlayerResponse(
                webContext = webContext,
                mediaId = mediaId,
                sts = sts,
                playerRequestPoToken = poToken?.playerRequestPoToken
            )

            if (!response.matchesMediaType(expectedMediaType)) {
                throw PlaybackMediaTypeMismatchException(
                    expected = expectedMediaType,
                    actual = response.videoDetails?.musicVideoType
                )
            }

            val streamingData = response.streamingData ?: throw UnplayableException()
            val format = streamingData.selectAudioFormat(quality)
                ?: throw UnplayableException()
            val headers = webContext.client.streamHeaders
            val streamingPot = poToken?.streamingDataPoToken

            var uri = buildZemerStreamUri(mediaId, format, response.cpn, streamingPot)
            if (!Innertube.servesBytes(uri.toString(), headers)) {
                val configChanged = runCatching { CipherDeobfuscator.onStreamRejected() }.getOrDefault(false)
                if (!configChanged) throw UnplayableException()

                uri = buildZemerStreamUri(mediaId, format, response.cpn, streamingPot)
                if (!Innertube.servesBytes(uri.toString(), headers)) throw UnplayableException()
            }

            return ResolvedStream(
                uri = uri,
                contentLength = format.contentLength,
                itag = format.itag,
                mimeType = format.mimeType,
                bitrate = format.bitrate,
                loudnessDb = response.playerConfig?.audioConfig?.normalizedLoudnessDb,
                lastModified = format.lastModified,
                approxDurationMs = format.approxDurationMs,
                validUntil = streamingData.expiresInSeconds
                    ?.seconds
                    ?.let { Clock.System.now() + it },
                headers = headers,
                isZemer = true
            )
        }

        private suspend fun resolveFromZemerCipher(
            context: Context,
            mediaId: String,
            expectedMediaType: PlaybackMediaType,
            quality: String
        ): ResolvedStream {
            ensureZemerCipherInitialized(context)

            val sts = CipherDeobfuscator.signatureTimestamp()?.toString()
            val visitorData = VisitorData.get()
            val poToken = if (visitorData == VisitorData.FALLBACK) null else runCatching {
                PoTokenGenerator.getWebClientPoToken(mediaId, visitorData)
            }.getOrNull()

            val clients = listOf(
                app.exmusic.providers.innertube.models.Context.DefaultWeb,
                app.exmusic.providers.innertube.models.Context.DefaultTvSimply
            )

            var lastError: Throwable? = null
            for (client in clients) {
                runCatching {
                    resolveZemerClient(client, mediaId, sts, poToken, expectedMediaType, quality)
                }.onSuccess { return it }.onFailure { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    lastError?.let(error::addSuppressed)
                    lastError = error
                }
            }

            throw lastError ?: UnplayableException()
        }

        private suspend fun resolveFromYouTubeMusic(
            mediaId: String,
            contexts: List<app.exmusic.providers.innertube.models.Context>,
            expectedMediaType: PlaybackMediaType,
            quality: String
        ): ResolvedStream {
            val playback = Innertube.playback(
                videoId = mediaId,
                contexts = contexts,
                audioQuality = quality,
                expectedMediaType = expectedMediaType
            )
                ?.getOrElse { throw it.asPlaybackException() }
                ?: throw UnplayableException()

            val uri = playback.url.toUri().let {
                if (playback.cpn == null) it
                else it
                    .buildUpon()
                    .appendQueryParameter("cpn", playback.cpn)
                    .build()
            }

            return ResolvedStream(
                uri = uri,
                contentLength = playback.format.contentLength,
                itag = playback.format.itag,
                mimeType = playback.format.mimeType,
                bitrate = playback.format.bitrate,
                loudnessDb = playback.loudnessDb,
                lastModified = playback.format.lastModified,
                approxDurationMs = playback.format.approxDurationMs,
                validUntil = playback.expiresInSeconds
                    ?.seconds
                    ?.let { Clock.System.now() + it },
                headers = playback.streamHeaders,
                clientKey = playback.clientKey
            )
        }

        private suspend fun resolveFromNewPipe(mediaId: String, quality: String): ResolvedStream {
            val stream = NewPipeAudioResolver.resolve(
                videoId = mediaId,
                quality = quality
            )
            return ResolvedStream(
                uri = stream.url.toUri(),
                contentLength = stream.contentLength,
                itag = stream.itag,
                mimeType = null,
                bitrate = stream.bitrate,
                loudnessDb = null,
                lastModified = null,
                approxDurationMs = stream.durationMs,
                // Stream URLs expire; resolve them again instead of treating them as permanent.
                validUntil = Clock.System.now() + 3.hours
            )
        }

        private suspend fun resolveFromYouTubeDl(mediaId: String, quality: String): ResolvedStream {
            val body = Innertube.player(PlayerBody(videoId = mediaId))?.getOrNull()
            val youtubeFormat = body?.streamingData?.highestQualityFormat

            // Keep yt-dlp failures distinct from media-ID mismatches.
            val info = runCatching {
                Dependencies.runDownload(mediaId, quality)
            }.mapCatching {
                YouTubeDLResponse.fromString(it)
            }.getOrElse {
                it.printStackTrace()
                throw UnplayableException(it)
            }
            if (info.id != mediaId) throw VideoIdMismatchException()
            val format = info.formats?.firstOrNull { it.formatId == info.formatId }

            val uri = runCatching { info.url?.toUri() }.getOrNull() ?: throw UnplayableException()

            return ResolvedStream(
                uri = uri,
                contentLength = info.contentLength,
                itag = info.formatId?.toIntOrNull(),
                mimeType = youtubeFormat?.mimeType,
                bitrate = format?.abr?.let { it * 1000 }?.toLong(),
                loudnessDb = body?.playerConfig?.audioConfig?.normalizedLoudnessDb,
                lastModified = youtubeFormat?.lastModified,
                approxDurationMs = youtubeFormat?.approxDurationMs,
                // yt-dlp URLs carry their own expiry, which we cannot read here
                validUntil = null
            )
        }

        @Suppress("CyclomaticComplexMethod", "LongMethod")
        fun createYouTubeDataSourceResolverFactory(
            context: Context,
            cache: Cache,
            offlineCache: Cache = cache,
            cacheStreams: Boolean = true,
            chunkedPrecache: Boolean = false,
            findMediaItem: suspend (videoId: String) -> MediaItem? = { null },
            uriCache: UriCache<String, StreamMeta> = UriCache()
        ): DataSource.Factory {
            val networkFactory: DataSource.Factory = if (chunkedPrecache) {
                ChunkedDataSourceFactory(context.defaultDataSource, PRECACHE_CHUNK_LENGTH)
            } else {
                context.defaultDataSource
            }
            // Offline downloads are read-only during playback. Disabling the CacheDataSink is
            // important: throwing from Cache.startFile() can happen after CacheDataSource.open(),
            // while bytes are being read, so an open-only fallback is not sufficient.
            val offlineReadFactory: DataSource.Factory = CacheDataSource.Factory()
                .setCache(offlineCache)
                .setUpstreamDataSourceFactory(networkFactory)
                .setCacheWriteDataSinkFactory(null)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

            // Keep stream-cache reads available while cache writing is paused. Select a real
            // read-only CacheDataSource instead of a Cache proxy that throws mid-stream.
            val streamCacheReadOnlyFactory: DataSource.Factory = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(offlineReadFactory)
                .setCacheWriteDataSinkFactory(null)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            val streamCacheWritableFactory: DataSource.Factory = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(offlineReadFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            val streamCacheFactory = ConditionalCacheDataSourceFactory(
                cacheDataSourceFactory = streamCacheReadOnlyFactory,
                upstreamDataSourceFactory = streamCacheWritableFactory,
                shouldCache = { PlayerPreferences.pauseCache }
            )

            val upstreamFactory = if (cacheStreams) offlineReadFactory else networkFactory
            val resolvingCacheFactory = ConditionalCacheDataSourceFactory(
                cacheDataSourceFactory = streamCacheFactory,
                upstreamDataSourceFactory = upstreamFactory,
                shouldCache = { cacheStreams && !it.isLocal }
            )

            fun complete(cacheStore: Cache, key: String): Boolean {
                val length = ContentMetadata.getContentLength(cacheStore.getContentMetadata(key))
                return length > 0L && cacheStore.isCached(key, 0L, length)
            }

            fun DataSpec.withCacheKey(key: String) = buildUpon().setKey(key).build()

            return ResolvingDataSource.Factory(resolvingCacheFactory) resolver@{ dataSpec ->
                if (dataSpec.isLocal) return@resolver dataSpec
                val suppliedKey = dataSpec.key ?: error("A key must be set")
                val keyParts = suppliedKey.split('|')
                val mediaId = keyParts.first().removePrefix("https://youtube.com/watch?v=")
                val suppliedType = keyParts.getOrNull(1)?.takeIf {
                    it == EventMediaType.SONG || it == EventMediaType.VIDEO
                }
                val requestedQuality = keyParts.getOrNull(2)?.takeIf(String::isNotBlank)
                    ?: PlayerPreferences.streamQuality.key
                val mediaItem = runBlocking(Dispatchers.IO) {
                    runCatching { findMediaItem(mediaId) }.getOrNull()
                }
                val mediaType = suppliedType
                    ?: mediaItem?.mediaMetadata?.extras?.songBundle?.wrapperMediaType
                        ?.takeIf { it == EventMediaType.SONG || it == EventMediaType.VIDEO }
                    ?: EventMediaType.SONG
                val selectedCacheKey = "$mediaId|$mediaType|$requestedQuality"
                val offlineQualityKeys = (
                    listOf(requestedQuality) + PlayerPreferences.StreamQuality.entries.map { it.key }
                    ).distinct()
                val offlineMediaTypes = listOf(
                    mediaType,
                    if (mediaType == EventMediaType.SONG) EventMediaType.VIDEO else EventMediaType.SONG
                )
                val cachedOfflineKey = offlineMediaTypes
                    .asSequence()
                    .flatMap { type -> offlineQualityKeys.asSequence().map { quality -> "$mediaId|$type|$quality" } }
                    .firstOrNull { key -> complete(offlineCache, key) }

                val requestSpec = if (dataSpec.isLocal) {
                    dataSpec
                } else {
                    dataSpec.withCacheKey(cachedOfflineKey ?: selectedCacheKey)
                }

                // Normal playback must expose the complete resolved stream to ExoPlayer. Capping
                // every progressive read to 512 KiB makes the extractor see a premature EOF and
                // can restart/rebuffer the same media in the middle of playback. The precache path
                // still uses ChunkedDataSourceFactory, which advances ranges transparently.
                fun DataSpec.withStreamHeaders(meta: StreamMeta): DataSpec =
                    if (meta.headers.isEmpty()) this else withAdditionalHeaders(meta.headers)

                if (cachedOfflineKey != null || complete(cache, selectedCacheKey)) {
                    requestSpec
                } else {
                    val legacyLength = ContentMetadata.getContentLength(cache.getContentMetadata(mediaId))
                        .takeIf { it != C.LENGTH_UNSET.toLong() }
                        ?: runCatching { Database.formatContentLength(mediaId) }.getOrNull()
                    val legacyCached = mediaType != EventMediaType.SONG && legacyLength?.let { length ->
                        length > 0L && cache.isCached(mediaId, 0L, length)
                    } == true

                    if (legacyCached) {
                        dataSpec.withCacheKey(mediaId)
                    } else {
                        uriCache[selectedCacheKey]?.let { cachedUri ->
                            requestSpec.withUri(cachedUri.uri).withStreamHeaders(cachedUri.meta)
                        } ?: run {
                            val stream = runBlocking(Dispatchers.IO) {
                                resolveStream(
                                    context = context,
                                    mediaId = mediaId,
                                    mediaType = mediaType,
                                    quality = requestedQuality,
                                    source = PlayerPreferences.streamSource
                                )
                            }

                            val extras = mediaItem?.mediaMetadata?.extras?.songBundle
                            if (extras?.durationText == null) stream.approxDurationMs
                                ?.div(1000)
                                ?.let(DateUtils::formatElapsedTime)
                                ?.removePrefix("0")
                                ?.let { durationText ->
                                    extras?.durationText = durationText
                                    Database.updateDurationText(mediaId, durationText)
                                }

                            transaction {
                                runCatching {
                                    mediaItem?.let(Database::insert)
                                    Database.insert(
                                        Format(
                                            songId = mediaId,
                                            itag = stream.itag,
                                            mimeType = stream.mimeType,
                                            bitrate = stream.bitrate,
                                            loudnessDb = stream.loudnessDb,
                                            contentLength = stream.contentLength,
                                            lastModified = stream.lastModified
                                        )
                                    )
                                }.let { }
                            }

                            val meta = StreamMeta(
                                contentLength = stream.contentLength,
                                headers = stream.headers,
                                clientKey = stream.clientKey,
                                isZemer = stream.isZemer
                            )
                            uriCache.push(
                                key = selectedCacheKey,
                                meta = meta,
                                uri = stream.uri,
                                validUntil = stream.validUntil
                            )
                            requestSpec.withUri(stream.uri).withStreamHeaders(meta)
                        }
                    }
                }
            }
                .retryIf(
                    maxRetries = 1,
                    printStackTrace = true
                ) { dataSpec, ex ->
                    val isForbidden = ex.findCause<InvalidResponseCodeException>()?.responseCode == 403 ||
                        ex.findCause<ClientRequestException>()?.response?.status?.value == 403 ||
                        ex.findCause<InvalidHttpCodeException>() != null

                    if (isForbidden) {
                        dataSpec.key?.let { key ->
                            val mediaId = key.substringBefore('|')
                            val meta = uriCache[key]?.meta
                            when {
                                meta?.clientKey != null -> {
                                    Innertube.markPlaybackFailure(videoId = mediaId, clientKey = meta.clientKey)
                                }
                                meta?.isZemer == true -> {
                                    runBlocking {
                                        runCatching { CipherDeobfuscator.onStreamRejected() }
                                    }
                                }
                            }
                        }
                    }
                    dataSpec.key?.let(uriCache::remove)
                    isForbidden
                }
                .handleRangeErrors()
                .handleUnknownErrors()
        }
    }
}
