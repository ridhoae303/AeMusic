package app.exmusic.exilonium.ui.components.themed

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

internal object TagEditorWorkerContract {
    const val READ = 1
    const val WRITE = 2
    const val READ_COVER = 3
}

internal fun readEmbeddedCover(context: Context, uri: Uri): ByteArray? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.embeddedPicture?.takeIf { it.isNotEmpty() && it.size <= MAX_TAG_COVER_BYTES }
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

internal fun cacheLocalAudioCover(
    context: Context,
    uri: Uri,
    mediaId: String,
    artworkUri: Uri?
): String? {
    val mediaStoreArtworkUri = uri.takeIf {
        it.scheme == "content" && it.authority == "media" && it.lastPathSegment != "albumart"
    }?.buildUpon()?.appendPath("albumart")?.build()
    val artworkUris = listOfNotNull(artworkUri, mediaStoreArtworkUri).distinct()
    val cover = readEmbeddedCover(context, uri)
        ?: artworkUris.firstNotNullOfOrNull { artwork ->
            runCatching {
                context.contentResolver.openInputStream(artwork)?.use { input ->
                    input.readLimitedBytes(MAX_TAG_COVER_BYTES).takeIf { it.isNotEmpty() }
                }
            }.getOrNull()
        }
        ?: return null
    val folder = File(context.filesDir, "tag-editor-covers").apply { mkdirs() }
    val file = File(folder, "${mediaId.hashCode()}.${imageExtension(cover)}")
    FileOutputStream(file).use { it.write(cover) }
    return file.absolutePath
}

internal fun imageExtension(bytes: ByteArray): String = when {
    bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "png"
    bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "jpg"
    bytes.size >= 12 && bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" -> "webp"
    bytes.size >= 6 && bytes.copyOfRange(0, 3).toString(Charsets.US_ASCII) == "GIF" -> "gif"
    else -> "jpg"
}


class LocalTagEditorWorkerService : Service() {
    private val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val operationMutex = Mutex()
    private val messenger by lazy { Messenger(IncomingHandler()) }

    override fun onBind(intent: Intent?) = messenger.binder

    override fun onDestroy() {
        workerScope.cancel()
        super.onDestroy()
    }

    private inner class IncomingHandler : Handler(Looper.getMainLooper()) {
        override fun handleMessage(message: Message) {
            val replyTo = message.replyTo ?: return
            val request = Bundle(message.data)
            val operation = request.getInt("operation", message.what)
            workerScope.launch {
                val result = runCatching {
                    operationMutex.withLock {
                        @Suppress("DEPRECATION")
                        val uri = request.getParcelable<Uri>("uri")
                            ?: error("The selected audio file is unavailable.")
                        @Suppress("DEPRECATION")
                        val artworkUri = request.getParcelable<Uri>("artworkUri")
                        when (operation) {
                            TagEditorWorkerContract.READ_COVER -> Bundle().apply {
                                putString(
                                    "coverCachePath",
                                    cacheLocalAudioCover(
                                        context = this@LocalTagEditorWorkerService,
                                        uri = uri,
                                        mediaId = request.getString("mediaId").orEmpty(),
                                        artworkUri = artworkUri
                                    )
                                )
                            }
                            TagEditorWorkerContract.READ -> readLocalAudioTags(
                                context = this@LocalTagEditorWorkerService,
                                uri = uri
                            )
                            TagEditorWorkerContract.WRITE -> {
                                writeAudioTags(
                                    context = this@LocalTagEditorWorkerService,
                                    uri = uri,
                                    title = request.getString("title").orEmpty(),
                                    artist = request.getString("artist").orEmpty(),
                                    album = request.getString("album").orEmpty(),
                                    albumArtist = request.getString("albumArtist").orEmpty(),
                                    composer = request.getString("composer").orEmpty(),
                                    year = request.getString("year").orEmpty(),
                                    track = request.getString("track").orEmpty(),
                                    genre = request.getString("genre").orEmpty(),
                                    comment = request.getString("comment").orEmpty(),
                                    disc = request.getString("disc").orEmpty(),
                                    bpm = request.getString("bpm").orEmpty(),
                                    lyrics = request.getString("lyrics").orEmpty(),
                                    publisher = request.getString("publisher").orEmpty(),
                                    copyright = request.getString("copyright").orEmpty(),
                                    isrc = request.getString("isrc").orEmpty(),
                                    coverPath = request.getString("coverPath"),
                                    coverMime = request.getString("coverMime") ?: "image/jpeg"
                                )
                                Bundle()
                            }
                            else -> error("Unknown Tag Editor operation.")
                        }
                    }
                }
                val response = Bundle().apply {
                    putBoolean("ok", result.isSuccess)
                    result.getOrNull()?.let { putAll(it) }
                    result.exceptionOrNull()?.let { putString("error", it.message ?: "Tag Editor operation failed.") }
                }
                runCatching {
                    replyTo.send(Message.obtain(null, operation).apply { data = response })
                }
            }
        }
    }
}

internal suspend fun requestLocalTagEditorWorker(
    context: Context,
    operation: Int,
    data: Bundle
): Bundle = withTimeout(120_000L) {
    suspendCancellableCoroutine { continuation ->
        val appContext = context.applicationContext
        val completed = AtomicBoolean(false)
        var isBound = false

        fun cleanup(connection: ServiceConnection) {
            if (isBound) {
                isBound = false
                runCatching { appContext.unbindService(connection) }
            }
        }

        lateinit var connection: ServiceConnection
        fun fail(error: Throwable) {
            if (completed.compareAndSet(false, true)) {
                cleanup(connection)
                continuation.resumeWithException(error)
            }
        }

        val replyMessenger = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(message: Message) {
                val response = message.data
                if (!response.getBoolean("ok")) {
                    fail(IOException(response.getString("error") ?: "Tag Editor operation failed."))
                } else if (completed.compareAndSet(false, true)) {
                    cleanup(connection)
                    continuation.resume(response)
                }
            }
        })

        connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                if (completed.get()) return
                isBound = true
                val remoteBinder = service
                if (remoteBinder == null) {
                    fail(IOException("Tag Editor worker could not start."))
                    return
                }
                try {
                    Messenger(remoteBinder).send(Message.obtain(null, operation).apply {
                        this.data = Bundle(data).apply { putInt("operation", operation) }
                        replyTo = replyMessenger
                    })
                } catch (error: RemoteException) {
                    fail(error)
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                fail(IOException("Tag Editor worker stopped unexpectedly. The audio file was not committed."))
            }

            override fun onBindingDied(name: ComponentName?) {
                fail(IOException("Tag Editor worker became unavailable."))
            }

            override fun onNullBinding(name: ComponentName?) {
                fail(IOException("Tag Editor worker returned no connection."))
            }
        }

        val didBind = runCatching {
            appContext.bindService(
                Intent(appContext, LocalTagEditorWorkerService::class.java),
                connection,
                Context.BIND_AUTO_CREATE
            )
        }.getOrElse { error ->
            fail(error)
            false
        }
        isBound = didBind
        if (!didBind) fail(IOException("Tag Editor worker could not be bound."))

        continuation.invokeOnCancellation {
            if (completed.compareAndSet(false, true)) cleanup(connection)
        }
    }
}
