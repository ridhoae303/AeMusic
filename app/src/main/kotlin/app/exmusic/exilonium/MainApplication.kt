package app.exmusic.exilonium

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.StrictMode
import android.os.StrictMode.VmPolicy
import android.provider.MediaStore
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.only
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.coerceAtLeast
import androidx.core.net.toUri
import androidx.credentials.CredentialManager
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.work.Configuration
import app.exmusic.compose.persist.PersistMap
import app.exmusic.compose.preferences.PreferencesHolder
import app.exmusic.core.ui.utils.isAtLeastAndroid12
import app.exmusic.core.ui.utils.isAtLeastAndroid17
import app.exmusic.exilonium.preferences.DataPreferences
import app.exmusic.exilonium.preferences.PlayerPreferences
import app.exmusic.exilonium.service.PlayerService
import app.exmusic.exilonium.service.ServiceNotifications
import app.exmusic.exilonium.ui.screens.settings.VersionCheckWorker
import app.exmusic.exilonium.utils.AutoBackupWorker
import app.exmusic.exilonium.utils.withStoredAppLocale
import app.exmusic.exilonium.utils.withRestoredPlaybackUri
import app.exmusic.providers.innertube.VisitorData
import app.exmusic.providers.innertube.requests.song
import app.exmusic.providers.utils.sharedHttpClient
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.bitmapFactoryExifOrientationStrategy
import coil3.decode.DataSource
import coil3.decode.ExifOrientationStrategy
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.intercept.Interceptor
import coil3.memory.MemoryCache
import coil3.network.CacheStrategy
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.Options
import coil3.request.SuccessResult
import coil3.request.crossfade
import coil3.util.DebugLogger
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.kieronquinn.monetcompat.core.MonetCompat
import io.ktor.client.plugins.HttpTimeout
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.FileSystem


private val LOCAL_MEDIA_ALBUMART_REGEX by lazy { Regex("""^/[^/]+/audio/media/\d+/albumart$""") }
internal val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class MainApplication : Application(), SingletonImageLoader.Factory, Configuration.Provider {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base.withStoredAppLocale())
    }

    override fun onCreate() {
        if (isTagEditorWorkerProcess()) {
            super.onCreate()
            return
        }
        if (BuildConfig.DEBUG) StrictMode.setVmPolicy(
            VmPolicy.Builder()
                .let {
                    if (isAtLeastAndroid12) it.detectUnsafeIntentLaunch()
                    else it
                }
                .let {
                    if (isAtLeastAndroid17) it.detectImplicitUriPermissionGrant()
                    else it
                }
                .penaltyLog()
                .penaltyDeath()
                .build()
        )
        Dependencies.init(this)

        MonetCompat.debugLog = BuildConfig.DEBUG
        super.onCreate()

        coroutineScope.launch {
            VisitorData.restore(DataPreferences.visitorData)
            VisitorData.onMinted = { DataPreferences.visitorData = it }
            DatabaseDependency.instance
            if (PlayerPreferences.persistentQueue) {
                val queue = Database.queue()
                val index = queue.indexOfFirst { it.position != null }.coerceAtLeast(0)
                Dependencies.initialQueueItem = queue.getOrNull(index)?.mediaItem?.withRestoredPlaybackUri()
            }
            delay(3_000L)
            val period = DataPreferences.versionCheckPeriod
            VersionCheckWorker.upsert(this@MainApplication, period.period)
            if (period.period != null) VersionCheckWorker.checkNow(this@MainApplication)
            AutoBackupWorker.upsertPeriodic(
                this@MainApplication,
                DataPreferences.autoBackupPeriod.period,
                replace = false
            )
        }
        Dependencies.prewarmCache()

        MonetCompat.enablePaletteCompat()
        ServiceNotifications.createAll()
    }

    private fun isTagEditorWorkerProcess(): Boolean {
        val processName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            getSystemService(ActivityManager::class.java)
                ?.runningAppProcesses
                ?.firstOrNull { it.pid == Process.myPid() }
                ?.processName
        }
        return processName == "$packageName:tag_editor"
    }

    @OptIn(ExperimentalCoilApi::class)
    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(this)
        .crossfade((context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice != true)
        .components {
            // Read embedded artwork only for local MediaStore tracks.
            add(EmbeddedArtworkFetcher.Factory(this@MainApplication))
            // Try higher-resolution YouTube thumbnails and save the first valid result.
            add(
                Interceptor { chain ->
                    val url = chain.request.data.toString()
                    val match = YTIMG_THUMBNAIL_REGEX.matchEntire(url)
                        ?: return@Interceptor chain.proceed()

                    val videoId = match.groupValues[1]
                    if (url.endsWith("/maxresdefault.jpg")) return@Interceptor chain.proceed()

                    var originalFailedResult: coil3.request.ImageResult? = null
                    for (quality in YTIMG_QUALITIES) {
                        val candidate = "https://i.ytimg.com/vi/$videoId/$quality.jpg"
                        val result = chain.withRequest(
                            chain.request.newBuilder().data(candidate).build()
                        ).proceed()
                        if (result is SuccessResult) {
                            if (candidate != url) query {
                                Database.updateThumbnailUrl(videoId, candidate)
                            }
                            return@Interceptor result
                        }
                        if (candidate == url) originalFailedResult = result
                    }

                    originalFailedResult ?: chain.proceed()
                }
            )
            // Allow enough time for uncached artwork responses from the image CDN.
            add(
                // cacheStrategy restates its default: a second argument is needed to pick the
                // four-parameter overload over the deprecated single-parameter one
                KtorNetworkFetcherFactory(
                    httpClient = {
                        sharedHttpClient.config {
                            install(HttpTimeout) {
                                connectTimeoutMillis = 10_000
                                socketTimeoutMillis = 30_000
                                requestTimeoutMillis = 60_000
                            }
                        }
                    },
                    cacheStrategy = { CacheStrategy.DEFAULT }
                )
            )
        }
        .memoryCache {
            MemoryCache.Builder()
                .maxSizePercent(
                    context,
                    if ((context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true) 0.04 else 0.08
                )
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(context.cacheDir.resolve("coil"))
                .maxSizeBytes(DataPreferences.coilDiskCacheMaxSize.bytes)
                .build()
        }
        .bitmapFactoryExifOrientationStrategy(ExifOrientationStrategy.IGNORE)
        .let { if (BuildConfig.DEBUG) it.logger(DebugLogger()) else it }
        .build()

    val persistMap = PersistMap()

    override val workManagerConfiguration = Configuration.Builder()
        .setMinimumLoggingLevel(if (BuildConfig.DEBUG) Log.DEBUG else Log.INFO)
        .build()

    private companion object {
        val YTIMG_THUMBNAIL_REGEX = Regex("""^https://i\.ytimg\.com/vi/([^/]+)/[^/?]+(\?.*)?$""")
        val YTIMG_QUALITIES = listOf("maxresdefault", "hq720", "sddefault", "hqdefault")
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
object Dependencies {
    lateinit var application: MainApplication
        private set

    val py by lazy {
        if (!Python.isStarted()) Python.start(AndroidPlatform(application))
        Python.getInstance()
    }

    private val module by lazy { py.getModule("download") }

    val quickjsPath by lazy {
        File(application.applicationInfo.nativeLibraryDir, "libqjs.so")
            .also { if (!it.canExecute()) it.setExecutable(true) }
    }

    /** Pass the current visitor ID to yt-dlp for consistent YouTube requests. */
    fun runDownload(id: String, audioQuality: String = "auto"): String = module
        .callAttr("download", quickjsPath.absolutePath, id, VisitorData.peek(), audioQuality)
        .toString()

    var initialQueueItem by mutableStateOf<MediaItem?>(null)

    private var prewarmedCache: Deferred<Cache>? = null

    fun prewarmCache() {
        if (prewarmedCache == null) {
            prewarmedCache = coroutineScope.async { PlayerService.createCache(application) }
        }
    }

    fun takeOrCreateCacheDeferred(context: Context): Deferred<Cache> =
        prewarmedCache?.also { prewarmedCache = null }
            ?: coroutineScope.async { PlayerService.createCache(context) }

    val credentialManager by lazy { CredentialManager.create(application) }

    internal fun init(application: MainApplication) {
        this.application = application
    }
}

open class GlobalPreferencesHolder : PreferencesHolder(Dependencies.application, "preferences")

private class EmbeddedArtworkFetcher(
    private val context: Context,
    private val audioUri: Uri,
    private val noArtCache: LruCache<String, Boolean>
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val key = audioUri.toString()
        if (noArtCache.get(key) == true) throw FileNotFoundException("No embedded artwork")

        val bytes = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, audioUri)
                retriever.embeddedPicture
            } catch (_: Exception) {
                null
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                }
            }
        }
        if (bytes == null || bytes.isEmpty()) {
            noArtCache.put(key, true)
            throw FileNotFoundException("No embedded artwork")
        }

        return SourceFetchResult(
            source = ImageSource(
                source = Buffer().write(bytes),
                fileSystem = FileSystem.SYSTEM
            ),
            mimeType = null,
            dataSource = DataSource.DISK
        )
    }

    class Factory(private val context: Context) : Fetcher.Factory<coil3.Uri> {
        private val noArtCache = LruCache<String, Boolean>(NO_ART_CACHE_SIZE)

        override fun create(
            data: coil3.Uri,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher? {
            val path = data.path ?: return null
            if (
                data.scheme != "content" ||
                data.authority != "media" ||
                !LOCAL_MEDIA_ALBUMART_REGEX.matches(path)
            ) return null
            val audioUri = data.toString().removeSuffix("/albumart").toUri()
            return EmbeddedArtworkFetcher(context, audioUri, noArtCache)
        }
    }

    private companion object {
        const val NO_ART_CACHE_SIZE = 512
    }
}
