package app.exmusic.exilonium.service

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Last-resort YouTube audio resolver backed by the pinned NewPipeExtractor release. */
internal object NewPipeAudioResolver {
    data class Resolved(
        val url: String,
        val itag: Int?,
        val bitrate: Long?,
        val contentLength: Long?,
        val durationMs: Long?
    )

    @Volatile
    private var initialized = false

    suspend fun resolve(videoId: String, quality: String): Resolved = withContext(Dispatchers.IO) {
        require(videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) { "Invalid YouTube video ID." }
        initialize()

        val info = StreamInfo.getInfo(
            NewPipe.getService("YouTube"),
            "https://www.youtube.com/watch?v=$videoId"
        )
        val streams = info.audioStreams.filter { stream ->
            stream.isUrl && stream.content.startsWith("https://")
        }
        require(streams.isNotEmpty()) { "NewPipeExtractor returned no direct audio stream." }

        val byBitrate = streams.sortedBy { it.safeBitrate() }
        val selected = when (quality) {
            "high" -> byBitrate.last()
            "standard" -> byBitrate
                .filter { it.codec.orEmpty().contains("mp4a", ignoreCase = true) }
                .minByOrNull { kotlin.math.abs(it.safeBitrate() - 128_000) }
                ?: byBitrate.minByOrNull { kotlin.math.abs(it.safeBitrate() - 128_000) }
                ?: byBitrate[byBitrate.size / 2]
            "data_saver" -> byBitrate.first()
            else -> streams.filter { it.codec.orEmpty().contains("opus", ignoreCase = true) }
                .maxByOrNull { it.safeBitrate() }
                ?: byBitrate.last()
        }
        val itagItem = selected.itagItem
        Resolved(
            url = selected.content,
            itag = selected.itag.takeIf { it >= 0 },
            bitrate = selected.safeBitrate().takeIf { it > 0 }?.toLong(),
            contentLength = itagItem?.contentLength?.takeIf { it > 0L },
            durationMs = info.duration.takeIf { it > 0L }?.times(1_000L)
        )
    }

    @Synchronized
    private fun initialize() {
        if (initialized) return
        NewPipe.init(NewPipeHttpDownloader)
        initialized = true
    }

    private fun AudioStream.safeBitrate(): Int = maxOf(averageBitrate, bitrate).coerceAtLeast(0)

    private object NewPipeHttpDownloader : Downloader() {
        override fun execute(request: Request): Response {
            val connection = URL(request.url()).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = request.httpMethod()
                connection.instanceFollowRedirects = true
                connection.connectTimeout = 15_000
                connection.readTimeout = 20_000
                connection.setRequestProperty("Accept-Encoding", "identity")

                request.headers().orEmpty().forEach { (name, values) ->
                    values.forEachIndexed { index, value ->
                        if (index == 0) connection.setRequestProperty(name, value)
                        else connection.addRequestProperty(name, value)
                    }
                }

                request.dataToSend()?.let { body ->
                    connection.doOutput = true
                    connection.outputStream.use { it.write(body) }
                }

                val status = connection.responseCode
                val responseStream = if (status in 200..399) connection.inputStream else connection.errorStream
                val body = responseStream?.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_RESPONSE_BYTES) {
                            throw IOException("NewPipeExtractor response exceeded the safe size limit.")
                        }
                        output.write(buffer, 0, count)
                    }
                    String(output.toByteArray(), Charsets.UTF_8)
                }.orEmpty()
                val headers = connection.headerFields.entries
                    .filter { it.key != null }
                    .associate { it.key!! to it.value.orEmpty() }

                return Response(
                    status,
                    connection.responseMessage.orEmpty(),
                    headers,
                    body,
                    connection.url.toString()
                )
            } finally {
                connection.disconnect()
            }
        }
    }

    private const val MAX_RESPONSE_BYTES = 16 * 1024 * 1024
}
