@file:OptIn(UnstableApi::class)

package app.exmusic.exilonium.utils

import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.format.DateUtils
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import app.exmusic.core.ui.utils.SongBundleAccessor
import app.exmusic.core.ui.utils.songBundle
import app.exmusic.exilonium.R
import app.exmusic.exilonium.models.EventMediaType
import app.exmusic.exilonium.models.Song
import app.exmusic.exilonium.preferences.AppearancePreferences
import app.exmusic.exilonium.service.LOCAL_KEY_PREFIX
import app.exmusic.exilonium.service.isLocal
import app.exmusic.providers.innertube.Innertube
import app.exmusic.providers.innertube.models.bodies.ContinuationBody
import app.exmusic.providers.innertube.models.resizedThumbnail
import app.exmusic.providers.innertube.requests.playlistPage
import app.exmusic.providers.piped.models.Playlist
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlin.time.Duration

val Innertube.SongItem.asMediaItem: MediaItem
    get() {
        val artistReferences = authors.orEmpty().mapNotNull { author ->
            val name = author.name?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val id = author.endpoint?.browseId ?: return@mapNotNull null
            name to id
        }
        return MediaItem.Builder()
        .setMediaId(key)
        .setUri(key)
        .setCustomCacheKey("$key|SONG")
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(info?.name)
                .setArtist(authors?.joinToString(", ") { it.name.orEmpty() })
                .setAlbumTitle(album?.name)
                .setArtworkUri(thumbnail?.url?.toUri())
                .setExtras(
                    SongBundleAccessor.bundle {
                        albumId = album?.endpoint?.browseId
                        durationText = this@asMediaItem.durationText
                        artistNames = artistReferences.map { it.first }
                        artistIds = artistReferences.map { it.second }
                        explicit = this@asMediaItem.explicit
                        wrapperMediaType = EventMediaType.SONG
                    }
                )
                .build()
        )
        .build()
    }

val Innertube.VideoItem.asMediaItem: MediaItem
    get() {
        val artistReferences = authors.orEmpty().mapNotNull { author ->
            val name = author.name?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val id = author.endpoint?.browseId ?: return@mapNotNull null
            name to id
        }
        return MediaItem.Builder()
        .setMediaId(key)
        .setUri(key)
        .setCustomCacheKey("$key|VIDEO")
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(info?.name)
                .setArtist(authors?.joinToString(", ") { it.name.orEmpty() })
                .setArtworkUri(thumbnail?.url?.toUri())
                .setExtras(
                    SongBundleAccessor.bundle {
                        durationText = this@asMediaItem.durationText
                        // The by-line supplies the uploader used by channel ranking.
                        artistNames = artistReferences.map { it.first }
                        artistIds = artistReferences.map { it.second }
                        wrapperMediaType = EventMediaType.VIDEO
                    }
                )
                .build()
        )
        .build()
    }

val Playlist.Video.asMediaItem: MediaItem?
    get() {
        val key = id ?: return null

        return MediaItem.Builder()
            .setMediaId(key)
            .setUri(key)
            .setCustomCacheKey("$key|VIDEO")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(uploaderName)
                    .also {
                        runCatching { thumbnailUrl.toString().toUri() }.getOrNull()
                            ?.let { uri -> it.setArtworkUri(uri) }
                    }
                    .setExtras(
                        SongBundleAccessor.bundle {
                            durationText = duration.toComponents { minutes, seconds, _ ->
                                "$minutes:${seconds.toString().padStart(2, '0')}"
                            }
                            artistNames = listOf(uploaderName)
                            artistIds = uploaderId?.let { listOf(it) }
                            wrapperMediaType = EventMediaType.VIDEO
                        }
                    )
                    .build()
            )
            .build()
    }

val Song.asMediaItem: MediaItem
    get() = asMediaItem(EventMediaType.SONG)

fun Song.asMediaItem(mediaType: String): MediaItem {
    val local = isLocal
    val resolvedType = if (mediaType == EventMediaType.VIDEO) {
        EventMediaType.VIDEO
    } else {
        EventMediaType.SONG
    }
    return MediaItem.Builder()
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artistsText)
                .setArtworkUri(thumbnailUrl?.toUri())
                .setExtras(
                    SongBundleAccessor.bundle {
                        durationText = this@asMediaItem.durationText
                        explicit = this@asMediaItem.explicit
                        // Local MediaStore rows have no Wrapper media type.
                        wrapperMediaType = resolvedType.takeUnless { local }
                    }
                )
                .build()
        )
        .setMediaId(id)
        .setUri(
            if (local) {
                val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                } else {
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                }
                ContentUris.withAppendedId(
                    collection,
                    id.substringAfter(LOCAL_KEY_PREFIX).toLong()
                )
            } else id.toUri()
        )
        .setCustomCacheKey(if (local) id else "$id|$resolvedType")
        .build()
}

/** Rebuilds the playback URI from the stable media ID after a persisted queue is restored. */
fun MediaItem.withRestoredPlaybackUri(): MediaItem {
    val restoredUri = if (isLocal) {
        // MediaItem is persisted in Room with its original MediaStore URI. Preserve that exact
        // URI first: external_primary and removable-volume URIs are not interchangeable with a
        // URI reconstructed from a `local:<row-id>` key after process death.
        val persistedMediaStoreUri = localConfiguration?.uri?.takeIf { uri ->
            uri.scheme == "content" &&
                uri.authority == "media" &&
                uri.pathSegments.any { it == "audio" } &&
                uri.pathSegments.any { it == "media" }
        }
        persistedMediaStoreUri ?: run {
            val audioId = mediaId.removePrefix(LOCAL_KEY_PREFIX).toLongOrNull() ?: return this
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }
            ContentUris.withAppendedId(collection, audioId)
        }
    } else {
        mediaId.toUri()
    }
    val wrapperMediaType = mediaMetadata.extras?.songBundle?.wrapperMediaType
    val restoredCacheKey = when {
        isLocal -> mediaId
        wrapperMediaType == EventMediaType.SONG -> "$mediaId|SONG"
        wrapperMediaType == EventMediaType.VIDEO -> "$mediaId|VIDEO"
        else -> mediaId
    }
    return buildUpon()
        .setUri(restoredUri)
        .setCustomCacheKey(restoredCacheKey)
        .build()
}

val Duration.formatted
    @Composable get() = toComponents { hours, minutes, _, _ ->
        when {
            hours == 0L -> stringResource(id = R.string.format_minutes, minutes)
            hours < 24L -> stringResource(id = R.string.format_hours, hours)
            else -> stringResource(id = R.string.format_days, hours / 24)
        }
    }

/**
 * Requests this Google image at [size].
 *
 * The url usually arrives carrying the size it was listed at — thumbnails come out of Innertube as
 * the smallest variant, tagged `=w60-h60-l90-rj` — so the directive has to replace that one rather
 * than follow it, or the CDN keeps serving the size it was first asked for.
 */
fun String?.thumbnail(
    size: Int,
    maxSize: Int = AppearancePreferences.maxThumbnailSize
) = this?.resizedThumbnail(size.coerceAtMost(maxSize))

fun Uri?.thumbnail(size: Int) = toString().thumbnail(size)?.toUri()

fun formatAsDuration(millis: Long) = DateUtils.formatElapsedTime(millis / 1000).removePrefix("0")

@Suppress("LoopWithTooManyJumpStatements")
suspend fun Result<Innertube.PlaylistOrAlbumPage>.completed(
    maxDepth: Int = Int.MAX_VALUE,
    shouldDedup: Boolean = false
) = runCatching {
    val page = getOrThrow()
    val songs = page.songsPage?.items.orEmpty().toMutableList()

    if (songs.isEmpty()) return@runCatching page

    var continuation = page.songsPage?.continuation
    var depth = 0

    val context = currentCoroutineContext()

    while (continuation != null && depth++ < maxDepth && context.isActive) {
        val newSongs = Innertube
            .playlistPage(
                body = ContinuationBody(continuation = continuation)
            )
            ?.getOrNull()
            ?.takeUnless { it.items.isNullOrEmpty() } ?: break

        if (shouldDedup && newSongs.items?.any { it in songs } != false) break

        newSongs.items?.let { songs += it }
        continuation = newSongs.continuation
    }

    page.copy(
        songsPage = Innertube.ItemsPage(
            items = songs,
            continuation = null
        )
    )
}.also { it.exceptionOrNull()?.printStackTrace() }

fun <T> Flow<T>.onFirst(block: suspend (T) -> Unit): Flow<T> {
    var isFirst = true

    return onEach {
        if (!isFirst) return@onEach

        block(it)
        isFirst = false
    }
}

inline fun <reified T : Throwable> Throwable.findCause(): T? {
    if (this is T) return this

    var th = cause
    while (th != null) {
        if (th is T) return th
        th = th.cause
    }

    return null
}
