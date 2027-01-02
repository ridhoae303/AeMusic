package app.exmusic.exilonium.utils

import androidx.media3.common.MediaItem
import app.exmusic.exilonium.models.EventMediaType
import app.exmusic.providers.innertube.Innertube
import app.exmusic.providers.innertube.models.bodies.ContinuationBody
import app.exmusic.providers.innertube.models.bodies.NextBody
import app.exmusic.providers.innertube.requests.nextPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Paginates YouTube's AutoMix queue for one seed video.
 *
 * Only one page request may advance the continuation at a time. IDs are remembered across pages so
 * a repeated or replayed continuation cannot append the same recommendation again. A terminal or
 * non-advancing continuation is treated as exhausted instead of restarting the first page.
 */
class YouTubeRadio(
    private val videoId: String? = null,
    private var playlistId: String? = null,
    private var playlistSetVideoId: String? = null,
    private var parameters: String? = null,
    val mediaType: String? = null
) {
    private val processMutex = Mutex()
    private val seenMediaIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val seenContinuations = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var nextContinuation: String? = null
    private var exhausted = false

    fun contains(mediaId: String): Boolean =
        mediaId == videoId || mediaId in seenMediaIds

    suspend fun process(): List<MediaItem> = processMutex.withLock {
        if (exhausted) return@withLock emptyList()

        val collected = LinkedHashMap<String, MediaItem>()
        repeat(MAX_EMPTY_PAGES) {
            if (collected.isNotEmpty() || exhausted) {
                return@withLock collected.values.toList()
            }

            val requestedContinuation = nextContinuation
            val response = fetchNextPage(requestedContinuation)
                ?: return@withLock emptyList() // Keep the cursor for retry after transient failures.
            val page = response.itemsPage
            if (page == null) {
                exhausted = true
                return@withLock collected.values.toList()
            }

            advanceContinuation(page.continuation, requestedContinuation)
            val pageItems = page.items.orEmpty()
            if (mediaType == EventMediaType.VIDEO) {
                collectUniqueItems(
                    items = pageItems.filterIsInstance<Innertube.VideoItem>(),
                    mediaId = { it.key },
                    toMediaItem = { it.asMediaItem },
                    destination = collected
                )
            } else {
                collectUniqueItems(
                    items = pageItems.filterIsInstance<Innertube.SongItem>(),
                    mediaId = { it.key },
                    toMediaItem = { it.asMediaItem },
                    destination = collected
                )
            }
        }

        collected.values.toList()
    }

    private suspend fun fetchNextPage(continuation: String?): Innertube.NextPage? =
        withContext(Dispatchers.IO) {
            if (continuation == null) {
                Innertube.nextPage(
                    NextBody(
                        videoId = videoId,
                        playlistId = playlistId,
                        params = parameters,
                        playlistSetVideoId = playlistSetVideoId
                    )
                )?.getOrNull()?.also { result ->
                    playlistId = result.playlistId
                    parameters = result.params
                    playlistSetVideoId = result.playlistSetVideoId
                }
            } else {
                Innertube.nextPage(
                    ContinuationBody(continuation = continuation)
                )?.getOrNull()?.let { itemsPage ->
                    Innertube.NextPage(
                        itemsPage = itemsPage,
                        playlistId = playlistId,
                        params = parameters,
                        playlistSetVideoId = playlistSetVideoId
                    )
                }
            }
        }

    private fun advanceContinuation(newContinuation: String?, requestedContinuation: String?) {
        val token = newContinuation?.takeIf(String::isNotBlank)
        val advanced = token != null &&
            token != requestedContinuation &&
            seenContinuations.add(token)

        if (advanced) {
            nextContinuation = token
        } else {
            // Detect both immediately repeated tokens and longer A -> B -> A cycles.
            exhausted = true
        }
    }

    private fun <T> collectUniqueItems(
        items: List<T>?,
        mediaId: (T) -> String,
        toMediaItem: (T) -> MediaItem,
        destination: LinkedHashMap<String, MediaItem>
    ) {
        items.orEmpty().forEach { item ->
            val id = mediaId(item)
            if (id != videoId && seenMediaIds.add(id)) {
                destination.putIfAbsent(id, toMediaItem(item))
            }
        }
    }

    private companion object {
        const val MAX_EMPTY_PAGES = 4
    }
}
