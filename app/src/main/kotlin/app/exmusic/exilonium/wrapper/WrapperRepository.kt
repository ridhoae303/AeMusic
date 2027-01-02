package app.exmusic.exilonium.wrapper

import app.exmusic.exilonium.Database
import app.exmusic.exilonium.models.EventMediaType
import app.exmusic.exilonium.models.WrapperAlbumStat
import app.exmusic.exilonium.models.WrapperActivityStat
import app.exmusic.exilonium.models.WrapperCreatorStat
import app.exmusic.exilonium.models.WrapperMediaStat
import app.exmusic.exilonium.models.WrapperSummary

data class WrapperSnapshot(
    val startMs: Long,
    val endMs: Long,
    val overall: WrapperSummary,
    val songs: WrapperSummary,
    val videos: WrapperSummary,
    val topSongs: List<WrapperMediaStat>,
    val topVideos: List<WrapperMediaStat>,
    val topArtists: List<WrapperCreatorStat>,
    val topChannels: List<WrapperCreatorStat>,
    val topAlbums: List<WrapperAlbumStat>,
    val mostActiveMonth: WrapperActivityStat?,
    val songsMostActiveMonth: WrapperActivityStat?,
    val videosMostActiveMonth: WrapperActivityStat?,
    val firstPlayedMedia: WrapperMediaStat?,
    val firstPlayedSong: WrapperMediaStat?,
    val firstPlayedVideo: WrapperMediaStat?
)

object WrapperRepository {
    fun load(startMs: Long, endMs: Long, profileKey: String): WrapperSnapshot {
        require(profileKey.isNotBlank()) { "Wrapper requires a verified account." }
        require(startMs >= 0L) { "The Wrapper start date is invalid." }
        require(endMs > startMs) { "The Wrapper end date must be after its start date." }

        return WrapperSnapshot(
            startMs = startMs,
            endMs = endMs,
            overall = Database.wrapperSummary(startMs, endMs, profileKey),
            songs = Database.wrapperSummary(startMs, endMs, profileKey, EventMediaType.SONG),
            videos = Database.wrapperSummary(startMs, endMs, profileKey, EventMediaType.VIDEO),
            topSongs = Database.wrapperTopMedia(startMs, endMs, profileKey, EventMediaType.SONG, 5),
            topVideos = Database.wrapperTopMedia(startMs, endMs, profileKey, EventMediaType.VIDEO, 5),
            topArtists = Database.wrapperTopCreators(startMs, endMs, profileKey, EventMediaType.SONG, 5),
            topChannels = Database.wrapperTopCreators(startMs, endMs, profileKey, EventMediaType.VIDEO, 5),
            topAlbums = Database.wrapperTopAlbums(startMs, endMs, profileKey, 5),
            mostActiveMonth = Database.wrapperMostActiveMonth(startMs, endMs, profileKey),
            songsMostActiveMonth = Database.wrapperMostActiveMonth(startMs, endMs, profileKey, EventMediaType.SONG),
            videosMostActiveMonth = Database.wrapperMostActiveMonth(startMs, endMs, profileKey, EventMediaType.VIDEO),
            firstPlayedMedia = Database.wrapperFirstPlayedMedia(startMs, endMs, profileKey),
            firstPlayedSong = Database.wrapperFirstPlayedMedia(startMs, endMs, profileKey, EventMediaType.SONG),
            firstPlayedVideo = Database.wrapperFirstPlayedMedia(startMs, endMs, profileKey, EventMediaType.VIDEO)
        )
    }
}
