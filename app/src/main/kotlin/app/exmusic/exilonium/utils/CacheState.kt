package app.exmusic.exilonium.utils

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAll
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.core.ui.utils.songBundle
import app.exmusic.exilonium.Database
import app.exmusic.exilonium.LocalPlayerServiceBinder
import app.exmusic.exilonium.R
import app.exmusic.exilonium.models.Format
import app.exmusic.exilonium.preferences.PlayerPreferences
import app.exmusic.exilonium.service.LOCAL_KEY_PREFIX
import app.exmusic.exilonium.service.PlayerService
import app.exmusic.exilonium.service.PrecacheService
import app.exmusic.exilonium.service.downloadState
import app.exmusic.exilonium.service.downloadProgress
import app.exmusic.exilonium.ui.components.themed.CircularProgressIndicator
import app.exmusic.exilonium.ui.components.themed.HeaderIconButton
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.distinctUntilChanged
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun PlaylistDownloadIcon(
    songs: ImmutableList<MediaItem>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val (colorPalette) = LocalAppearance.current

    val isDownloading by downloadState.collectAsState()
    val precacheProgress by downloadProgress.collectAsState()

    AnimatedContent(
        targetState = isDownloading,
        label = "",
        transitionSpec = { fadeIn() togetherWith fadeOut() }
    ) { currentIsDownloading ->
        when {
            currentIsDownloading -> CircularProgressIndicator(
                progress = precacheProgress,
                modifier = Modifier.size(18.dp)
            )

            !songs.fastAll { mediaItem ->
                isCached(
                    mediaId = mediaItem.mediaId,
                    mediaType = mediaItem.mediaMetadata.extras?.songBundle?.wrapperMediaType,
                    key = isDownloading
                )
            } -> HeaderIconButton(
                icon = R.drawable.download,
                color = colorPalette.text,
                onClick = {
                    songs.forEach {
                        PrecacheService.scheduleCache(context.applicationContext, it)
                    }
                },
                modifier = modifier
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun isCached(
    mediaId: String,
    key: Any? = Unit,
    mediaType: String? = null,
    binder: PlayerService.Binder? = LocalPlayerServiceBinder.current
): Boolean {
    if (mediaId.startsWith(LOCAL_KEY_PREFIX)) return true

    var format: Format? by remember { mutableStateOf(null) }

    LaunchedEffect(mediaId, key) {
        Database
            .format(mediaId)
            .distinctUntilChanged()
            .collect { format = it }
    }

    val selectedQuality = PlayerPreferences.streamQuality.key
    return remember(mediaId, mediaType, binder, format, key, selectedQuality) {
        binder?.isOfflineCached(mediaId, format?.contentLength, mediaType, selectedQuality, allowAnyQuality = true) ?: false
    }
}

@OptIn(UnstableApi::class)
class ConditionalCacheDataSourceFactory(
    private val cacheDataSourceFactory: DataSource.Factory,
    private val upstreamDataSourceFactory: DataSource.Factory,
    private val shouldCache: (DataSpec) -> Boolean
) : DataSource.Factory {

    override fun createDataSource() = object : DataSource {
        private var source: DataSource? = null
        private val transferListeners = mutableListOf<TransferListener>()
        private val open = AtomicBoolean(false)

        private fun createSource(factory: DataSource.Factory) =
            factory.createDataSource().apply {
                transferListeners.forEach(::addTransferListener)
            }

        private fun currentSource(): DataSource = source ?: throw PlaybackException(
            /* message = */ "Illegal access of data source methods before calling open()",
            /* cause = */ null,
            /* errorCode = */ PlaybackException.ERROR_CODE_UNSPECIFIED
        )

        override fun read(buffer: ByteArray, offset: Int, length: Int) =
            currentSource().read(buffer, offset, length)

        override fun addTransferListener(transferListener: TransferListener) {
            transferListeners += transferListener
            source?.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            if (open.get()) close()
            val selectedFactory =
                if (shouldCache(dataSpec)) cacheDataSourceFactory else upstreamDataSourceFactory
            val newSource = createSource(selectedFactory)
            source = newSource
            // Keep the source marked open when open() throws: callers are still allowed to invoke
            // close(), which is required by the DataSource contract after a failed open attempt.
            open.set(true)
            return newSource.open(dataSpec)
        }

        override fun getUri() = if (open.get()) source?.uri else null

        override fun close() {
            if (open.compareAndSet(true, false)) {
                val activeSource = source
                source = null
                activeSource?.close()
            }
        }
    }
}
