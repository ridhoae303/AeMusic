package app.exmusic.providers.innertube.utils

import app.exmusic.providers.innertube.Innertube
import app.exmusic.providers.innertube.models.PlaylistPanelVideoRenderer
import app.exmusic.providers.innertube.models.isExplicit
import app.exmusic.providers.innertube.models.largest

fun Innertube.SongItem.Companion.from(renderer: PlaylistPanelVideoRenderer) = Innertube.SongItem(
    info = Innertube.Info(
        name = renderer
            .title
            ?.text,
        endpoint = renderer
            .navigationEndpoint
            ?.watchEndpoint
    ),
    authors = renderer
        .longBylineText
        ?.splitBySeparator()
        ?.getOrNull(0)
        ?.map(Innertube::Info),
    album = renderer
        .longBylineText
        ?.splitBySeparator()
        ?.getOrNull(1)
        ?.getOrNull(0)
        ?.let(Innertube::Info),
    thumbnail = renderer
        .thumbnail
        ?.thumbnails
        ?.largest,
    durationText = renderer
        .lengthText
        ?.text,
    explicit = renderer.badges.isExplicit
).takeIf { song ->
    val endpoint = song.info?.endpoint ?: return@takeIf false
    val type = endpoint.watchEndpointMusicSupportedConfigs?.watchEndpointMusicConfig?.musicVideoType
    endpoint.videoId != null && (type == "MUSIC_VIDEO_TYPE_ATV" ||
        type == "MUSIC_VIDEO_TYPE_PRIVATELY_OWNED_TRACK")
}


/** Maps a non-audio playlist row to the video model instead of coercing every row to a song. */
fun Innertube.VideoItem.Companion.from(renderer: PlaylistPanelVideoRenderer) = runCatching {
    val endpoint = renderer.navigationEndpoint?.watchEndpoint ?: return@runCatching null
    val videoId = endpoint.videoId?.takeIf(String::isNotBlank) ?: return@runCatching null
    val musicVideoType = endpoint.watchEndpointMusicSupportedConfigs
        ?.watchEndpointMusicConfig
        ?.musicVideoType

    if (musicVideoType == "MUSIC_VIDEO_TYPE_ATV" ||
        musicVideoType == "MUSIC_VIDEO_TYPE_PRIVATELY_OWNED_TRACK") {
        return@runCatching null
    }

    Innertube.VideoItem(
        info = Innertube.Info(
            name = renderer.title?.text,
            endpoint = endpoint
        ),
        authors = renderer.longBylineText
            ?.splitBySeparator()
            ?.getOrNull(0)
            ?.map(Innertube::Info),
        viewsText = null,
        durationText = renderer.lengthText?.text,
        thumbnail = app.exmusic.providers.innertube.models.videoThumbnail(videoId)
            ?: renderer.thumbnail?.thumbnails?.largest
    )
}.getOrNull()
