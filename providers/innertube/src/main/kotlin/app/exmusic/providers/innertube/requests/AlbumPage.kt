package app.exmusic.providers.innertube.requests

import app.exmusic.providers.innertube.Innertube
import app.exmusic.providers.innertube.models.NavigationEndpoint
import app.exmusic.providers.innertube.models.bodies.BrowseBody
import io.ktor.http.Url

suspend fun Innertube.albumPage(body: BrowseBody) =
    playlistPage(body)
        ?.map { album ->
            if (!album.songsPage?.items.isNullOrEmpty()) return@map album
            val listId = album.url?.let { runCatching { Url(it).parameters["list"] }.getOrNull() }
                ?.takeIf(String::isNotBlank)
                ?: return@map album
            playlistPage(body = BrowseBody(browseId = "VL$listId"))
                ?.getOrNull()
                ?.let { playlist -> album.copy(songsPage = playlist.songsPage) }
                ?: album
        }
        ?.map { album ->
            album.copy(
                songsPage = album.songsPage?.copy(
                    items = album.songsPage.items?.map { song ->
                        song.copy(
                            authors = song.authors ?: album.authors,
                            album = Innertube.Info(
                                name = album.title,
                                endpoint = NavigationEndpoint.Endpoint.Browse(
                                    browseId = body.browseId,
                                    params = body.params
                                )
                            ),
                            thumbnail = album.thumbnail
                        )
                    }
                )
            )
        }
