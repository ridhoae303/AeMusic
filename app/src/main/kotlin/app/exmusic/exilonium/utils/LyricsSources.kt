package app.exmusic.exilonium.utils

import app.exmusic.exilonium.preferences.PlayerPreferences
import app.exmusic.providers.innertube.Innertube
import app.exmusic.providers.innertube.models.bodies.NextBody
import app.exmusic.providers.innertube.requests.lyrics
import app.exmusic.providers.kugou.KuGou
import app.exmusic.providers.lrclib.LrcLib
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.selects.select
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

enum class LyricsProviderState {
    NOT_FETCHED,
    FETCHING,
    FOUND,
    NOT_FOUND
}

enum class LyricsSource(
    val label: String,
    val detail: String,
    val wordSynced: Boolean
) {
    LRCRED(
        label = "LRCRed",
        detail = "Apple Music timings by recording",
        wordSynced = true
    ),
    BETTER_LYRICS(
        label = "BetterLyrics",
        detail = "Apple Music TTML, word by word",
        wordSynced = true
    ),
    BETTER_LYRICS_PORTATO(
        label = "BetterLyrics Portato",
        detail = "QQ Music karaoke timings",
        wordSynced = true
    ),
    LYRICS_PLUS(
        label = "LyricsPlus",
        detail = "Syllable-synced community mirrors",
        wordSynced = true
    ),
    BINI_LYRICS(
        label = "Bini Lyrics",
        detail = "Binimum Apple Music TTML",
        wordSynced = true
    ),
    PAXSENIX(
        label = "Paxsenix",
        detail = "Apple Music syllable & line sync",
        wordSynced = true
    ),
    YOULYPLUS(
        label = "YouLyPlus",
        detail = "Multi-server KPoe word sync",
        wordSynced = true
    ),
    UNISON(
        label = "Unison",
        detail = "Listener-contributed word sync",
        wordSynced = true
    ),
    SIMP_MUSIC(
        label = "SimpMusic",
        detail = "Matched by video ID",
        wordSynced = true
    ),
    LRCLIB(
        label = "LRCLIB",
        detail = "Line-synced & plain lyrics",
        wordSynced = false
    ),
    KUGOU(
        label = "KuGou",
        detail = "Line-synced, strong outside English",
        wordSynced = false
    ),
    YOUTUBE_MUSIC(
        label = "YouTube Music",
        detail = "Official plain lyrics tab",
        wordSynced = false
    );

    companion object {
        private val prevDefaults = setOf(
            "LRCRED,BETTER_LYRICS,BETTER_LYRICS_PORTATO,LYRICS_PLUS,SIMP_MUSIC,UNISON,LRCLIB,KUGOU,YOUTUBE_MUSIC",
            "LRCRED,BETTER_LYRICS,LYRICS_PLUS,UNISON,BETTER_LYRICS_PORTATO,LRCLIB,KUGOU,YOUTUBE_MUSIC,SIMP_MUSIC",
            "LRCRED,BINI_LYRICS,BETTER_LYRICS,PAXSENIX,BETTER_LYRICS_PORTATO,LYRICS_PLUS," +
                "YOULYPLUS,SIMP_MUSIC,UNISON,LRCLIB,KUGOU,YOUTUBE_MUSIC"
        )
        val defaultOrderString: String = entries.joinToString(",") { it.name }

        private fun parseTokens(raw: String): List<LyricsSource> =
            if (raw.isBlank()) emptyList()
            else raw.split(",").mapNotNull { token -> entries.firstOrNull { it.name == token.trim() } }

        fun resolveOrder(savedOrder: String): List<LyricsSource> {
            if (savedOrder.isBlank() || savedOrder in prevDefaults) return entries
            val parsed = parseTokens(savedOrder).distinct()
            return parsed + entries.filterNot { it in parsed }
        }

        fun parseDisabled(savedDisabled: String): Set<LyricsSource> = parseTokens(savedDisabled).toSet()

        fun serialize(sources: Collection<LyricsSource>): String =
            sources.joinToString(",") { it.name }

        fun currentOrder(): List<LyricsSource> = resolveOrder(PlayerPreferences.lyricsSourceOrder)

        fun currentEnabled(): Set<LyricsSource> =
            entries.toSet() - parseDisabled(PlayerPreferences.disabledLyricsSources)

        fun summary(): String {
            val disabled = parseDisabled(PlayerPreferences.disabledLyricsSources)
            val active = currentOrder().filter { it !in disabled }
            return if (active.isEmpty()) "None" else active.joinToString(", ") { it.label }
        }
    }
}

object LyricsRepository {
    private const val BETTER_LYRICS_URL = "https://lyrics-api.boidu.dev/getLyrics"
    private const val BETTER_LYRICS_PORTATO_URL = "https://lyrics-api.boidu.dev/qq/getLyrics"
    private const val PROVIDER_TIMEOUT_MS = 3_500L
    private const val SIMP_MUSIC_URL = "https://api-lyrics.simpmusic.org/v1/"
    private const val SIMP_MUSIC_TOLERANCE_SEC = 10L

    data class Result(val fixed: String?, val synced: String?, val source: LyricsSource? = null)
    data class LyricsPickMatch(val title: String, val subtitle: String, val lyrics: String)

    private val cachedBySong = ConcurrentHashMap<String, ConcurrentHashMap<LyricsSource, String>>()
    private val currentSources = ConcurrentHashMap<String, LyricsSource>()
    private val manualSourceMediaIds = ConcurrentHashMap.newKeySet<String>()
    private val statesBySong = ConcurrentHashMap<String, MutableStateFlow<Map<LyricsSource, LyricsProviderState>>>()

    fun providerStatesFlow(mediaId: String): StateFlow<Map<LyricsSource, LyricsProviderState>> =
        statesBySong.getOrPut(mediaId) { MutableStateFlow(emptyMap()) }.asStateFlow()

    fun currentSource(mediaId: String): LyricsSource? = currentSources[mediaId]

    fun hasManualSource(mediaId: String): Boolean = mediaId in manualSourceMediaIds

    fun clearManualSource(mediaId: String) {
        manualSourceMediaIds.remove(mediaId)
    }

    private fun toResult(source: LyricsSource, raw: String): Result =
        if (source == LyricsSource.YOUTUBE_MUSIC) Result(fixed = raw, synced = null, source = source)
        else Result(fixed = SynchronizedLyricsParser.extractPlainText(raw), synced = raw, source = source)

    private fun updateProviderState(mediaId: String, source: LyricsSource, state: LyricsProviderState) {
        statesBySong.getOrPut(mediaId) { MutableStateFlow(emptyMap()) }
            .update { it + (source to state) }
    }

    suspend fun fetchFromSource(
        mediaId: String,
        source: LyricsSource,
        videoId: String?,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long
    ): Result? = withContext(Dispatchers.IO) {
        cachedBySong[mediaId]?.get(source)?.let { cached ->
            currentSources[mediaId] = source
            manualSourceMediaIds.add(mediaId)
            return@withContext toResult(source, cached)
        }

        updateProviderState(mediaId, source, LyricsProviderState.FETCHING)
        val durationSec = if (durationMs > 0) durationMs / 1000 else 0L
        val raw = withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
            if (source == LyricsSource.YOUTUBE_MUSIC) {
                videoId?.takeIf { it.isNotBlank() }
                    ?.let { Innertube.lyrics(NextBody(videoId = it))?.getOrNull() }
            } else {
                fetchSyncedFromSource(source, videoId, title, artist, album, durationMs, durationSec)
            }
        }?.takeIf { it.isNotBlank() }

        if (raw == null) {
            updateProviderState(mediaId, source, LyricsProviderState.NOT_FOUND)
            return@withContext null
        }

        cachedBySong.getOrPut(mediaId) { ConcurrentHashMap() }[source] = raw
        updateProviderState(mediaId, source, LyricsProviderState.FOUND)
        currentSources[mediaId] = source
        manualSourceMediaIds.add(mediaId)
        toResult(source, raw)
    }

    private data class LyricsFetchPlan(
        val cachedSynced: Pair<LyricsSource, String>?,
        val cachedYoutube: String?,
        val syncedTasks: List<Pair<LyricsSource, Deferred<String?>>>,
        val fixedTask: Deferred<String?>?
    )

    suspend fun fetchBestLyrics(
        mediaId: String,
        videoId: String?,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long,
        existingFixed: String?,
        existingSynced: String?,
        @Suppress("UNUSED_PARAMETER") preferWordSynced: Boolean
    ): Result = withContext(Dispatchers.IO) {
        val order = LyricsSource.currentOrder()
        val enabled = LyricsSource.currentEnabled()
        coroutineScope {
            val plan = createLyricsFetchPlan(
                mediaId, videoId, title, artist, album, durationMs, existingFixed, existingSynced, order, enabled
            )
            val picked = chooseLyricsCandidate(plan, existingFixed, existingSynced)
            if (picked != null) cancelUnneededLyricsTasks(plan, picked)
            val synced = existingSynced?.takeIf { it.isNotBlank() }
                ?: picked?.raw?.takeIf { picked.isSynced }
            picked?.source?.let { currentSources[mediaId] = it }
            val fixed = resolveFetchedFixedLyrics(
                existingFixed, plan.cachedYoutube, picked, synced, plan.fixedTask,
                title, artist, album, durationMs, LyricsSource.LRCLIB in enabled
            )
            if (!fixed.isNullOrBlank()) plan.fixedTask?.cancel()
            Result(fixed = fixed, synced = synced, source = currentSources[mediaId] ?: picked?.source)
        }
    }

    private fun CoroutineScope.createLyricsFetchPlan(
        mediaId: String,
        videoId: String?,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long,
        existingFixed: String?,
        existingSynced: String?,
        order: List<LyricsSource>,
        enabled: Set<LyricsSource>
    ): LyricsFetchPlan {
        // Shuffle concurrently-started sources so simultaneous responses do not always favor
        // the same provider when their completion times are effectively tied.
        val activeOrder = order.filter { it in enabled }
        val songCache = cachedBySong[mediaId].orEmpty()
        val cachedSynced = findCachedSyncedLyrics(activeOrder, songCache, existingSynced)
        val cachedYoutube = songCache[LyricsSource.YOUTUBE_MUSIC]?.takeIf { it.isNotBlank() }
        val shouldSearchProviders = existingSynced.isNullOrBlank() && cachedSynced == null
        val syncedTasks = if (shouldSearchProviders) {
            launchSyncedLyricsTasks(
                activeOrder, mediaId, videoId, title, artist, album, durationMs
            )
        } else emptyList()
        val youtubeVideoId = videoId?.takeIf { candidate ->
            shouldFetchYoutubeLyrics(candidate, existingFixed, cachedYoutube, enabled)
        }
        val fixedTask = youtubeVideoId?.let { id -> async { fetchYoutubeLyrics(mediaId, id) } }
        return LyricsFetchPlan(cachedSynced, cachedYoutube, syncedTasks, fixedTask)
    }

    private fun findCachedSyncedLyrics(
        activeOrder: List<LyricsSource>,
        songCache: Map<LyricsSource, String>,
        existingSynced: String?
    ): Pair<LyricsSource, String>? = if (existingSynced.isNullOrBlank()) {
        activeOrder.firstNotNullOfOrNull { source ->
            if (source == LyricsSource.YOUTUBE_MUSIC) null
            else songCache[source]
                ?.takeIf { raw ->
                    raw.isNotBlank() && SynchronizedLyricsParser.parse(raw).sentences?.isNotEmpty() == true
                }
                ?.let { source to it }
        }
    } else null

    private fun CoroutineScope.launchSyncedLyricsTasks(
        activeOrder: List<LyricsSource>,
        mediaId: String,
        videoId: String?,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long
    ): List<Pair<LyricsSource, Deferred<String?>>> = activeOrder
        .filter { it != LyricsSource.YOUTUBE_MUSIC }
        .map { source ->
            source to async {
                fetchAndTrackSource(
                    mediaId, source, videoId, title, artist, album, durationMs,
                    if (durationMs > 0) durationMs / 1000 else 0L
                )
            }
        }

    private fun shouldFetchYoutubeLyrics(
        videoId: String,
        existingFixed: String?,
        cachedYoutube: String?,
        enabled: Set<LyricsSource>
    ): Boolean = existingFixed.isNullOrBlank() &&
        cachedYoutube == null &&
        LyricsSource.YOUTUBE_MUSIC in enabled &&
        videoId.isNotBlank()

    private suspend fun fetchYoutubeLyrics(mediaId: String, videoId: String): String? {
        val lyrics = withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
            Innertube.lyrics(NextBody(videoId = videoId))?.getOrNull()
        }
        val state = if (!lyrics.isNullOrBlank()) LyricsProviderState.FOUND
        else LyricsProviderState.NOT_FOUND
        if (!lyrics.isNullOrBlank()) {
            cachedBySong.getOrPut(mediaId) { ConcurrentHashMap() }[LyricsSource.YOUTUBE_MUSIC] = lyrics
        }
        updateProviderState(mediaId, LyricsSource.YOUTUBE_MUSIC, state)
        return lyrics
    }

    private suspend fun chooseLyricsCandidate(
        plan: LyricsFetchPlan,
        existingFixed: String?,
        existingSynced: String?
    ): LyricsCandidate? = when {
        !existingSynced.isNullOrBlank() -> null
        plan.cachedSynced != null -> LyricsCandidate(
            plan.cachedSynced.first, plan.cachedSynced.second, isSynced = true
        )
        else -> pickFirstAvailableLyrics(plan.syncedTasks, plan.fixedTask)
            ?: plan.cachedYoutube?.let {
                LyricsCandidate(LyricsSource.YOUTUBE_MUSIC, it, isSynced = false)
            }
    }

    private fun cancelUnneededLyricsTasks(plan: LyricsFetchPlan, picked: LyricsCandidate) {
        plan.syncedTasks.forEach { (_, task) -> if (!task.isCompleted) task.cancel() }
        if (picked.isSynced && plan.fixedTask?.isCompleted == false) plan.fixedTask.cancel()
    }

    private suspend fun resolveFetchedFixedLyrics(
        existingFixed: String?,
        cachedYoutube: String?,
        picked: LyricsCandidate?,
        synced: String?,
        fixedTask: Deferred<String?>?,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long,
        lrclibEnabled: Boolean
    ): String? = when {
        !existingFixed.isNullOrBlank() -> existingFixed
        picked != null && !picked.isSynced -> picked.raw
        !synced.isNullOrBlank() -> SynchronizedLyricsParser.extractPlainText(synced)
        !cachedYoutube.isNullOrBlank() -> cachedYoutube
        else -> resolvePlainText(
            existingFixed = null,
            youtubeTask = fixedTask,
            synced = synced,
            lrclibEnabled = lrclibEnabled,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs
        )
    }

    private suspend fun fetchAndTrackSource(
        mediaId: String,
        source: LyricsSource,
        videoId: String?,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long,
        durationSec: Long
    ): String? {
        updateProviderState(mediaId, source, LyricsProviderState.FETCHING)
        try {
            val found = withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                fetchSyncedFromSource(
                    source,
                    videoId,
                    title,
                    artist,
                    album,
                    durationMs,
                    durationSec
                )
            }?.takeIf { it.isNotBlank() }
            if (found != null) {
                cachedBySong.getOrPut(mediaId) { ConcurrentHashMap() }[source] = found
                updateProviderState(mediaId, source, LyricsProviderState.FOUND)
            } else {
                updateProviderState(mediaId, source, LyricsProviderState.NOT_FOUND)
            }
            return found
        } catch (e: CancellationException) {
            updateProviderState(mediaId, source, LyricsProviderState.NOT_FETCHED)
            throw e
        } catch (_: Exception) {
            updateProviderState(mediaId, source, LyricsProviderState.NOT_FOUND)
            return null
        }
    }

    private suspend fun resolvePlainText(
        existingFixed: String?,
        youtubeTask: Deferred<String?>?,
        synced: String?,
        lrclibEnabled: Boolean,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long
    ): String? = existingFixed?.takeIf { it.isNotBlank() }
        // Reuse the synchronized result already fetched above before waiting on another provider.
        ?: synced?.let { SynchronizedLyricsParser.extractPlainText(it) }
        ?: youtubeTask?.await()
        ?: if (lrclibEnabled) {
            withTimeoutOrNull(2_500L) {
                LrcLib.bestLyrics(
                    artist = artist,
                    title = title,
                    duration = durationMs.milliseconds,
                    album = album,
                    synced = false
                )?.map { it?.text }?.getOrNull()
            }
        } else null

    suspend fun fetchAllWordSyncMatches(
        title: String,
        artist: String,
        durationSeconds: Long,
        videoId: String? = null
    ): List<LyricsPlus.WordSyncMatch> = withContext(Dispatchers.IO) {
        val enabled = LyricsSource.currentEnabled()
        val candidates = LyricsSource.currentOrder().filter { it in enabled && it.wordSynced }
        coroutineScope {
            candidates
                .map { source ->
                    async {
                        fetchSyncedFromSource(source, videoId, title, artist, null, 0L, durationSeconds)
                            ?.let { source.label to it }
                    }
                }
                .mapNotNull { it.await() }
                .distinctBy { it.second }
                .map { (source, raw) ->
                    LyricsPlus.WordSyncMatch(
                        source = source,
                        lyrics = raw,
                        isWordSynced = SynchronizedLyricsParser.hasWordSync(raw)
                    )
                }
        }
    }

    suspend fun fetchAllPickMatches(
        query: String,
        artist: String,
        durationSeconds: Long,
        videoId: String? = null,
        synced: Boolean
    ): List<LyricsPickMatch> = withContext(Dispatchers.IO) {
        val enabled = LyricsSource.currentEnabled()
        val active = LyricsSource.currentOrder().filter {
            it in enabled && (synced.not() || it != LyricsSource.YOUTUBE_MUSIC)
        }
        coroutineScope {
            active.map { source ->
                async {
                    fetchPickMatchesForSource(source, query, artist, durationSeconds, videoId, synced)
                }
            }.flatMap { it.await() }.distinctBy { it.lyrics }
        }
    }

    private suspend fun fetchPickMatchesForSource(
        source: LyricsSource,
        query: String,
        artist: String,
        durationSeconds: Long,
        videoId: String?,
        synced: Boolean
    ): List<LyricsPickMatch> = when (source) {
        LyricsSource.LRCLIB -> {
            LrcLib.lyrics(query = query, synced = synced)?.getOrNull().orEmpty().mapNotNull { track ->
                val text = (if (synced) track.syncedLyrics else track.plainLyrics)?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val total = track.duration.toInt()
                val dur = "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
                LyricsPickMatch(
                    title = track.trackName,
                    subtitle = "${LyricsSource.LRCLIB.label} • ${track.artistName} • $dur",
                    lyrics = text
                )
            }
        }

        LyricsSource.YOUTUBE_MUSIC -> {
            val plain = videoId?.takeIf { it.isNotBlank() }
                ?.let { Innertube.lyrics(NextBody(videoId = it))?.getOrNull() }
                ?.takeIf { it.isNotBlank() }
                ?: return emptyList()
            val firstLine = plain.lineSequence().firstOrNull { it.isNotBlank() } ?: source.label
            listOf(LyricsPickMatch(title = firstLine, subtitle = source.label, lyrics = plain))
        }

        else -> {
            val raw = if (synced) {
                fetchSyncedFromSource(source, videoId, query, artist, null, durationSeconds * 1000L, durationSeconds)
                    ?.takeIf { it.isNotBlank() && SynchronizedLyricsParser.parse(it).sentences?.isNotEmpty() == true }
            } else {
                fetchPlainFromSource(source, videoId, query, artist, durationSeconds)
            }?.takeIf { it.isNotBlank() } ?: return emptyList()
            val previewSource = if (synced) SynchronizedLyricsParser.extractPlainText(raw).orEmpty() else raw
            val firstLine = previewSource.lineSequence().firstOrNull { it.isNotBlank() } ?: source.label
            listOf(LyricsPickMatch(title = firstLine, subtitle = source.label, lyrics = raw))
        }
    }

    private suspend fun fetchPlainFromSource(
        source: LyricsSource,
        videoId: String?,
        title: String,
        artist: String,
        durationSec: Long
    ): String? {
        val raw = when (source) {
            LyricsSource.YOULYPLUS ->
                LyricsPlus.fetchYouLyPlus(title, artist, null, durationSec, videoId, allowPlain = true)

            LyricsSource.PAXSENIX ->
                LyricsPlus.fetchPaxsenix(title, artist, durationSec, allowPlain = true)

            else -> fetchSyncedFromSource(source, videoId, title, artist, null, durationSec * 1000L, durationSec)
        }?.takeIf { it.isNotBlank() } ?: return null
        return SynchronizedLyricsParser.extractPlainText(raw)
            ?: raw.takeIf { !it.trimStart().startsWith("{") }
    }

    private data class LyricsCandidate(
        val source: LyricsSource?,
        val raw: String,
        val isSynced: Boolean
    )

    private suspend fun pickFirstAvailableLyrics(
        tasks: List<Pair<LyricsSource, Deferred<String?>>>,
        fixedTask: Deferred<String?>?
    ): LyricsCandidate? {
        // Use the first valid result and cancel requests that can no longer improve it.
        val pending = tasks.toMutableList()
        var fixedPending = fixedTask != null
        while (pending.isNotEmpty() || fixedPending) {
            var completedTask: Deferred<String?>? = null
            val (source, raw) = select<Pair<LyricsSource?, String?>>() {
                pending.forEach { (candidate, deferred) ->
                    deferred.onAwait { value ->
                        completedTask = deferred
                        candidate to value
                    }
                }
                fixedTask?.takeIf { fixedPending }?.onAwait { value ->
                    null to value
                }
            }

            if (source == null) {
                fixedPending = false
            } else {
                completedTask?.let { finished -> pending.removeAll { it.second === finished } }
            }

            val available = raw?.takeIf { it.isNotBlank() } ?: continue
            // Return the first usable result; users can select another source later.
            pending.forEach { (_, task) -> if (!task.isCompleted) task.cancel() }
            if (fixedTask?.isCompleted == false) fixedTask.cancel()

            if (source == null) {
                return LyricsCandidate(LyricsSource.YOUTUBE_MUSIC, available, isSynced = false)
            }

            val isUsableSyncedLyrics = SynchronizedLyricsParser.parse(available)
                .sentences?.isNotEmpty() == true
            return LyricsCandidate(source, available, isSynced = isUsableSyncedLyrics)
        }
        return null
    }

    private suspend fun fetchSyncedFromSource(
        source: LyricsSource,
        videoId: String?,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long,
        durationSec: Long
    ): String? = when (source) {
        LyricsSource.LRCRED ->
            LyricsPlus.fetchLrcRedMatch(title, artist, durationSec)
                ?: LyricsPlus.fetchLrcred(title, artist, durationSec)

        LyricsSource.BETTER_LYRICS -> fetchBetterLyrics(BETTER_LYRICS_URL, title, artist, album, durationSec)

        LyricsSource.BETTER_LYRICS_PORTATO ->
            fetchBetterLyrics(BETTER_LYRICS_PORTATO_URL, title, artist, album, durationSec)

        LyricsSource.LYRICS_PLUS -> LyricsPlus.fetchKpoe(title, artist, durationSec)

        LyricsSource.UNISON -> LyricsPlus.fetchUnison(videoId)

        LyricsSource.SIMP_MUSIC -> fetchSimpMusic(videoId, durationSec)

        LyricsSource.YOULYPLUS ->
            LyricsPlus.fetchYouLyPlus(title, artist, album, durationSec, videoId, allowPlain = false)

        LyricsSource.PAXSENIX ->
            LyricsPlus.fetchPaxsenix(title, artist, durationSec, allowPlain = false)

        LyricsSource.BINI_LYRICS ->
            LyricsPlus.fetchBiniLyrics(title, artist, album, durationSec)

        LyricsSource.LRCLIB -> fetchLrcLibSynced(title, artist, album, durationMs)

        LyricsSource.KUGOU -> KuGou.lyrics(artist = artist, title = title, duration = durationSec)
            ?.map { it?.value }?.getOrNull()

        LyricsSource.YOUTUBE_MUSIC -> null
    }

    private suspend fun fetchLrcLibSynced(
        title: String,
        artist: String,
        album: String?,
        durationMs: Long
    ): String? = LrcLib.bestLyrics(
        artist = artist,
        title = title,
        duration = durationMs.milliseconds,
        album = album
    )?.map { it?.text }?.getOrNull()
        ?: LrcLib.bestLyrics(
            artist = artist,
            title = title.split("(")[0].trim(),
            duration = durationMs.milliseconds,
            album = album
        )?.map { it?.text }?.getOrNull()

    private fun fetchBetterLyrics(
        endpoint: String,
        title: String,
        artist: String,
        album: String?,
        durationSec: Long
    ): String? {
        val cTitle = URLEncoder.encode(LyricsPlus.cleanTitle(title), "UTF-8")
        val cArtist = URLEncoder.encode(LyricsPlus.cleanArtist(artist), "UTF-8")
        val url = buildString {
            append(endpoint)
            append("?s=").append(cTitle)
            append("&a=").append(cArtist)
            if (durationSec > 0) append("&d=").append(durationSec)
            if (!album.isNullOrBlank()) append("&al=").append(URLEncoder.encode(album, "UTF-8"))
        }
        val raw = LyricsPlus.httpGet(url) ?: return null
        val content = unwrapBetterLyrics(raw) ?: return null
        return if (content.contains("<tt", ignoreCase = true) || content.contains("<p", ignoreCase = true)) {
            LyricsPlus.parseTtml(content)
        } else {
            content.takeIf { SynchronizedLyricsParser.parse(it).sentences?.isNotEmpty() == true }
        }
    }

    private fun unwrapBetterLyrics(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (!trimmed.startsWith("{")) return trimmed
        val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
        return listOf("ttml", "lyrics", "lrc", "data")
            .firstNotNullOfOrNull { key -> obj.optString(key, "").takeIf { it.isNotBlank() } }
    }

    private fun fetchSimpMusic(videoId: String?, durationSec: Long): String? {
        if (videoId.isNullOrBlank()) return null
        val raw = LyricsPlus.httpGet("$SIMP_MUSIC_URL$videoId") ?: return null
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (!root.optBoolean("success", false)) return null
        val data = root.optJSONArray("data") ?: return null
        return (0 until data.length())
            .mapNotNull { data.optJSONObject(it) }
            .mapNotNull { item -> simpMusicCandidate(item, durationSec) }
            .minByOrNull { it.first }
            ?.second
    }

    private fun simpMusicCandidate(item: JSONObject, durationSec: Long): Pair<Long, String>? {
        val itemDur = item.optLong("duration", 0L)
        val diff = if (durationSec > 0 && itemDur > 0) abs(itemDur - durationSec) else 0L
        if (durationSec > 0 && itemDur > 0 && diff > SIMP_MUSIC_TOLERANCE_SEC) return null
        val synced = item.optString("richSyncLyrics", "").takeIf { it.isNotBlank() }?.let(::decodeHtmlEntities)
            ?: item.optString("syncedLyrics", "").takeIf { it.isNotBlank() }
            ?: return null
        return diff to synced
    }

    private fun decodeHtmlEntities(text: String): String = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
}
