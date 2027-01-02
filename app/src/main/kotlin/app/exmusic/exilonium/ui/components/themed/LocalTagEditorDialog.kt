@file:Suppress("TooManyFunctions")

package app.exmusic.exilonium.ui.components.themed

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.Context
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.Log
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import app.exmusic.exilonium.Database
import app.exmusic.exilonium.R
import app.exmusic.exilonium.models.Lyrics
import app.exmusic.exilonium.utils.SynchronizedLyricsParser
import app.exmusic.exilonium.utils.hasPermission
import app.exmusic.exilonium.utils.toast
import coil3.compose.AsyncImage
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference


private const val TAG = "LocalTagEditor"

@Composable
fun LocalTagEditorDialog(
    mediaItem: MediaItem,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val audioUri = remember(mediaItem) { mediaItem.localConfiguration?.uri }
    var title by remember(mediaItem) {
        mutableStateOf(mediaItem.mediaMetadata.title?.toString().orEmpty().withoutAudioExtension())
    }
    var artist by remember(mediaItem) { mutableStateOf(mediaItem.mediaMetadata.artist?.toString().orEmpty()) }
    var album by remember(mediaItem) { mutableStateOf(mediaItem.mediaMetadata.albumTitle?.toString().orEmpty()) }
    var albumArtist by remember(mediaItem) { mutableStateOf(mediaItem.mediaMetadata.albumArtist?.toString().orEmpty()) }
    var composer by remember(mediaItem) { mutableStateOf("") }
    var year by remember(mediaItem) { mutableStateOf("") }
    var track by remember(mediaItem) { mutableStateOf("") }
    var genre by remember(mediaItem) { mutableStateOf("") }
    var comment by remember(mediaItem) { mutableStateOf("") }
    var disc by remember(mediaItem) { mutableStateOf("") }
    var bpm by remember(mediaItem) { mutableStateOf("") }
    var lyrics by remember(mediaItem) { mutableStateOf("") }
    var originalEmbeddedLyrics by remember(mediaItem) { mutableStateOf("") }
    var publisher by remember(mediaItem) { mutableStateOf("") }
    var copyright by remember(mediaItem) { mutableStateOf("") }
    var isrc by remember(mediaItem) { mutableStateOf("") }
    var selectedCoverPath by remember(mediaItem) { mutableStateOf<String?>(null) }
    var coverMime by remember(mediaItem) { mutableStateOf("image/jpeg") }
    var coverCachePath by remember(mediaItem) { mutableStateOf<String?>(null) }
    var isLoadingTags by remember(mediaItem) { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var pendingSave by rememberSaveable { mutableStateOf(false) }
    
    val retrySaveAction = remember { AtomicReference<suspend () -> Unit>({}) }

    LaunchedEffect(audioUri, mediaItem.mediaId) {
        val uri = audioUri ?: return@LaunchedEffect
        if (!mediaItem.mediaId.startsWith("local:")) return@LaunchedEffect
        isLoadingTags = true
        val artworkUri = mediaItem.mediaMetadata.artworkUri
        val workerRequest = Bundle().apply {
            putParcelable("uri", uri)
            putString("mediaId", mediaItem.mediaId)
            putParcelable("artworkUri", artworkUri)
        }
        val coverResult = runCatching {
            requestLocalTagEditorWorker(
                context = context,
                operation = TagEditorWorkerContract.READ_COVER,
                data = Bundle(workerRequest)
            )
        }
        coverCachePath = coverResult.getOrNull()?.getString("coverCachePath")
            ?: coverCachePath
        val loadResult = runCatching {
            requestLocalTagEditorWorker(
                context = context,
                operation = TagEditorWorkerContract.READ,
                data = Bundle(workerRequest)
            )
        }
        val loaded = loadResult.getOrNull()
        loadResult.exceptionOrNull()?.let { context.toast(context.getString(R.string.tags_read_failed)) }
        loaded?.let { data ->
            fun value(key: String): String = data.getString(key).orEmpty()
            title = value("title").ifBlank { title }
            artist = value("artist").ifBlank { artist }
            album = value("album").ifBlank { album }
            albumArtist = value("albumArtist").ifBlank { albumArtist }
            composer = value("composer")
            year = value("year")
            track = value("track")
            genre = value("genre")
            comment = value("comment")
            disc = value("disc")
            bpm = value("bpm")
            lyrics = value("lyrics")
            originalEmbeddedLyrics = lyrics
            publisher = value("publisher")
            copyright = value("copyright")
            isrc = value("isrc")
            coverCachePath = data.getString("coverCachePath") ?: coverCachePath
        }
        isLoadingTags = false
    }

    val writePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val shouldRetry = pendingSave && result.resultCode == Activity.RESULT_OK
        pendingSave = false
        if (shouldRetry) scope.launch {
            runCatching { retrySaveAction.get().invoke() }
                .onFailure { context.toast(context.getString(R.string.tags_save_failed)) }
        }
        else if (result.resultCode != Activity.RESULT_OK) {
            context.toast(context.getString(R.string.tags_write_permission_denied))
        }
    }

    val legacyWritePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val shouldRetry = pendingSave && granted
        pendingSave = false
        if (shouldRetry) scope.launch {
            runCatching { retrySaveAction.get().invoke() }
                .onFailure { context.toast(context.getString(R.string.tags_save_failed)) }
        }
        else if (!granted) {
            context.toast(context.getString(R.string.tags_write_permission_denied))
        }
    }

    suspend fun saveChanges(permissionGranted: Boolean = false) {
        val uri = audioUri
        if (uri == null || !mediaItem.mediaId.startsWith("local:")) {
            context.toast(context.getString(R.string.tags_save_failed))
            return
        }

        val isMediaStoreUri = uri.scheme == "content" && uri.authority == "media"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && isMediaStoreUri && !permissionGranted) {
            pendingSave = true
            runCatching {
                val request = MediaStore.createWriteRequest(context.contentResolver, listOf(uri))
                writePermissionLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
            }.onFailure {
                pendingSave = false
                context.toast(context.getString(R.string.tags_save_failed))
            }
            return
        }

        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && !permissionGranted) {
            val accessError = runCatching {
                context.contentResolver.openFileDescriptor(uri, "rw")?.use { }
                    ?: error("The selected audio file cannot be opened for writing.")
            }.exceptionOrNull()
            if (accessError != null) {
                val recoverableSender = getRecoverableWriteIntentSender(accessError)
                if (recoverableSender != null) {
                    pendingSave = true
                    runCatching {
                        writePermissionLauncher.launch(IntentSenderRequest.Builder(recoverableSender).build())
                    }.onFailure {
                        pendingSave = false
                        context.toast(context.getString(R.string.tags_write_permission_denied))
                    }
                } else {
                    val message = if (accessError is SecurityException) {
                        R.string.tags_write_permission_denied
                    } else {
                        R.string.tags_save_failed
                    }
                    context.toast(context.getString(message))
                }
                return
            }
        }

        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            !permissionGranted &&
            !context.hasPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        ) {
            pendingSave = true
            legacyWritePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }

        isSaving = true
        val writeRequest = Bundle().apply {
            putParcelable("uri", uri)
            putString("title", title.trim())
            putString("artist", artist.trim())
            putString("album", album.trim())
            putString("albumArtist", albumArtist.trim())
            putString("composer", composer.trim())
            putString("year", year.trim())
            putString("track", track.trim())
            putString("genre", genre.trim())
            putString("comment", comment.trim())
            putString("disc", disc.trim())
            putString("bpm", bpm.trim())
            putString("lyrics", lyrics.trim())
            putString("publisher", publisher.trim())
            putString("copyright", copyright.trim())
            putString("isrc", isrc.trim())
            putString("coverPath", selectedCoverPath)
            putString("coverMime", coverMime)
        }
        val result = try {
            runCatching {
                requestLocalTagEditorWorker(
                    context = context,
                    operation = TagEditorWorkerContract.WRITE,
                    data = writeRequest
                )
            }
        } finally {
            isSaving = false
        }
        val saveError = result.exceptionOrNull()
        if (saveError == null) {
            withContext(Dispatchers.IO) {
                runCatching {
                    Database.insert(mediaItem)
                    Database.updateLocalSongMetadata(mediaItem.mediaId, title.trim(), artist.trim())
                    coverCachePath?.let { path ->
                        Database.updateThumbnailUrl(mediaItem.mediaId, Uri.fromFile(File(path)).toString())
                    }
                    val rawLyrics = lyrics.trim()
                    if (rawLyrics.isNotBlank() || rawLyrics != originalEmbeddedLyrics.trim()) {
                        val parsedLyrics = SynchronizedLyricsParser.parse(rawLyrics)
                        val hasLrcTimestamps = parsedLyrics.sentences?.isNotEmpty() == true
                        Database.upsert(
                            Lyrics(
                                songId = mediaItem.mediaId,
                                fixed = when {
                                    rawLyrics.isBlank() -> null
                                    hasLrcTimestamps -> SynchronizedLyricsParser.extractPlainText(rawLyrics)
                                    else -> rawLyrics
                                },
                                synced = rawLyrics.takeIf { hasLrcTimestamps },
                                startTime = parsedLyrics.offset.takeIf { hasLrcTimestamps && it != 0L }
                            )
                        )
                    }
                }
            }
            context.toast(context.getString(R.string.tags_saved))
            onDismiss()
        } else {
            Log.e(TAG, "Unable to save local audio tag changes for $uri", saveError)
            val recoverableSender = getRecoverableWriteIntentSender(saveError)
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && recoverableSender != null) {
                pendingSave = true
                runCatching {
                    writePermissionLauncher.launch(IntentSenderRequest.Builder(recoverableSender).build())
                }.onFailure {
                    pendingSave = false
                    context.toast(context.getString(R.string.tags_write_permission_denied))
                }
            } else {
                val message = if (saveError is SecurityException) {
                    R.string.tags_write_permission_denied
                } else {
                    R.string.tags_save_failed
                }
                context.toast(context.getString(message))
            }
        }
    }

    retrySaveAction.set { saveChanges(permissionGranted = true) }

    val lrcPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { selectedUri ->
        if (selectedUri != null) scope.launch {
            val importedLyrics = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(selectedUri)?.use { input ->
                        input.readLimitedBytes(1_000_000)
                            .toString(Charsets.UTF_8)
                            .removePrefix("\uFEFF")
                            .takeIf { it.isNotBlank() }
                    }
                }.getOrNull()
            }
            if (importedLyrics != null) {
                lyrics = importedLyrics
                context.toast(context.getString(R.string.tag_lrc_loaded))
            } else {
                context.toast(context.getString(R.string.tags_save_failed))
            }
        }
    }

    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { selectedUri ->
        if (selectedUri != null) scope.launch {
            val savedCover = withContext(Dispatchers.IO) {
                runCatching {
                    val sourceMime = context.contentResolver.getType(selectedUri).orEmpty().ifBlank { "image/jpeg" }
                    val rawBytes = requireNotNull(context.contentResolver.openInputStream(selectedUri)).use { input ->
                        input.readLimitedBytes(20 * 1024 * 1024).also { require(it.isNotEmpty()) }
                    }
                    val (finalMime, finalBytes) = compressCoverImageBytes(rawBytes, sourceMime)
                    val extension = when (finalMime.lowercase()) {
                        "image/gif" -> "gif"
                        "image/png" -> "png"
                        "image/webp" -> "webp"
                        else -> "jpg"
                    }
                    val folder = File(context.filesDir, "embedded-covers").apply { mkdirs() }
                    val file = File(folder, "cover_${System.currentTimeMillis()}.$extension")
                    FileOutputStream(file).use { it.write(finalBytes) }
                    finalMime to file.absolutePath
                }
            }
            savedCover.onSuccess { (mime, path) ->
                selectedCoverPath = path
                coverMime = mime
                coverCachePath = path
            }.onFailure {
                context.toast(context.getString(R.string.tags_save_failed))
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isSaving && !pendingSave) onDismiss() },
        title = { Text(stringResource(R.string.tag_editor)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isLoadingTags) CircularProgressIndicator()
                val cachedCoverFile = coverCachePath?.let(::File)?.takeIf(File::isFile)
                when {
                    cachedCoverFile != null -> AsyncImage(
                        model = cachedCoverFile,
                        contentDescription = stringResource(R.string.choose_cover),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 140.dp)
                    )
                    mediaItem.mediaMetadata.artworkUri != null -> AsyncImage(
                        model = mediaItem.mediaMetadata.artworkUri,
                        contentDescription = stringResource(R.string.choose_cover),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 140.dp)
                    )
                }
                Button(onClick = { coverPicker.launch("image/*") }, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave) {
                    Text(stringResource(R.string.choose_cover))
                }
                Text(
                    text = stringResource(if (selectedCoverPath == null) R.string.tag_cover_embedded_note else R.string.tag_cover_ready_to_embed),
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(title, { title = it }, label = { Text(stringResource(R.string.tag_title)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave)
                OutlinedTextField(artist, { artist = it }, label = { Text(stringResource(R.string.tag_artist)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave)
                OutlinedTextField(album, { album = it }, label = { Text(stringResource(R.string.tag_album)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave)
                OutlinedTextField(albumArtist, { albumArtist = it }, label = { Text(stringResource(R.string.tag_album_artist)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave)
                OutlinedTextField(composer, { composer = it }, label = { Text(stringResource(R.string.tag_composer)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave)
                OutlinedTextField(year, { year = it.filter(Char::isDigit).take(4) }, label = { Text(stringResource(R.string.tag_year)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave)
                OutlinedTextField(track, { track = it.filter(Char::isDigit).take(3) }, label = { Text(stringResource(R.string.tag_track)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave)
                OutlinedTextField(disc, { disc = it.filter(Char::isDigit).take(3) }, label = { Text(stringResource(R.string.tag_disc)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave)
                OutlinedTextField(genre, { genre = it }, label = { Text(stringResource(R.string.tag_genre)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave)
                OutlinedTextField(bpm, { bpm = it.filter(Char::isDigit).take(3) }, label = { Text(stringResource(R.string.tag_bpm)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave)
                OutlinedTextField(comment, { comment = it }, label = { Text(stringResource(R.string.tag_comment)) }, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave, minLines = 2)
                OutlinedTextField(publisher, { publisher = it }, label = { Text(stringResource(R.string.tag_publisher)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave)
                OutlinedTextField(copyright, { copyright = it }, label = { Text(stringResource(R.string.tag_copyright)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave)
                OutlinedTextField(isrc, { isrc = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(12) }, label = { Text(stringResource(R.string.tag_isrc)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !isSaving && !pendingSave)
                OutlinedTextField(
                    lyrics,
                    { lyrics = it },
                    label = { Text(stringResource(R.string.tag_lyrics)) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSaving && !pendingSave,
                    minLines = 3
                )
                Button(
                    onClick = { lrcPicker.launch(arrayOf("text/*", "application/octet-stream")) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSaving && !pendingSave
                ) {
                    Text(stringResource(R.string.tag_load_lrc))
                }
            }
        },
        confirmButton = {
            Button(enabled = !isSaving && !isLoadingTags && !pendingSave && title.isNotBlank(), onClick = { scope.launch { saveChanges() } }) {
                Text(stringResource(if (isSaving) R.string.saving else R.string.save_tags))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving && !pendingSave) { Text(stringResource(R.string.cancel)) }
        }
    )
}

internal const val MAX_TAG_COVER_BYTES = 20 * 1024 * 1024

internal fun readLocalAudioTags(context: Context, uri: Uri): Bundle {
    val stagedFile = stageAudioFile(context, uri)
    try {
        val metadata = withTagLibFileDescriptor(
            stagedFile,
            writable = false,
            nativeClosesDescriptor = true
        ) { fd -> TagLib.getMetadata(fd, readPictures = false) }
            ?: error("Audio metadata could not be read.")

        fun value(vararg keys: String): String = keys.firstNotNullOfOrNull { key ->
            metadata.propertyMap[key]?.firstOrNull()?.takeIf { it.isNotBlank() }
        }.orEmpty()

        return Bundle().apply {
            putString("title", value("TITLE"))
            putString("artist", value("ARTIST"))
            putString("album", value("ALBUM"))
            putString("albumArtist", value("ALBUMARTIST", "ALBUM ARTIST"))
            putString("composer", value("COMPOSER"))
            putString("year", value("DATE", "YEAR").take(4))
            putString("track", value("TRACKNUMBER", "TRACK").substringBefore('/').filter(Char::isDigit).take(3))
            putString("genre", value("GENRE"))
            putString("comment", value("COMMENT", "DESCRIPTION"))
            putString("disc", value("DISCNUMBER", "DISC").substringBefore('/').filter(Char::isDigit).take(3))
            putString("bpm", value("BPM").filter(Char::isDigit).take(3))
            putString("lyrics", value("LYRICS", "UNSYNCEDLYRICS"))
            putString("publisher", value("PUBLISHER"))
            putString("copyright", value("COPYRIGHT"))
            putString("isrc", value("ISRC"))
        }
    } finally {
        stagedFile.delete()
    }
}

internal fun writeAudioTags(
    context: Context,
    uri: Uri,
    title: String,
    artist: String,
    album: String,
    albumArtist: String,
    composer: String,
    year: String,
    track: String,
    genre: String,
    comment: String,
    disc: String,
    bpm: String,
    lyrics: String,
    publisher: String,
    copyright: String,
    isrc: String,
    coverPath: String?,
    coverMime: String
) {
    val originalFile = stageAudioFile(context, uri)
    try {
        val suffix = originalFile.extension.takeIf { it.isNotBlank() }?.let { ".$it" } ?: ".audio"
        val workingFile = File.createTempFile("tag-editor-working-", suffix, context.cacheDir)
        try {
            originalFile.copyTo(workingFile, overwrite = true)
            val metadata = withTagLibFileDescriptor(workingFile, writable = false, nativeClosesDescriptor = true) { fd ->
                TagLib.getMetadata(fd, readPictures = false)
            } ?: error("This audio format could not be read by TagLib.")
            val properties = HashMap(metadata.propertyMap)
            fun setTag(name: String, value: String) {
                if (value.isBlank()) properties.remove(name) else properties[name] = arrayOf(value)
            }
            setTag("TITLE", title)
            setTag("ARTIST", artist)
            setTag("ALBUM", album)
            setTag("ALBUMARTIST", albumArtist)
            setTag("COMPOSER", composer)
            setTag("DATE", year)
            setTag("TRACKNUMBER", track)
            setTag("DISCNUMBER", disc)
            setTag("GENRE", genre)
            setTag("COMMENT", comment)
            setTag("BPM", bpm)
            setTag("LYRICS", lyrics)
            setTag("PUBLISHER", publisher)
            setTag("COPYRIGHT", copyright)
            setTag("ISRC", isrc)

            check(withTagLibFileDescriptor(workingFile, writable = true, nativeClosesDescriptor = true) { fd ->
                TagLib.savePropertyMap(fd, properties)
            }) { "Audio tags could not be written." }

            coverPath?.let { path ->
                val data = File(path).inputStream().use { input ->
                    input.readLimitedBytes(MAX_TAG_COVER_BYTES)
                }
                require(data.isNotEmpty())
                check(withTagLibFileDescriptor(workingFile, writable = true, nativeClosesDescriptor = true) { fd ->
                    TagLib.savePictures(fd, arrayOf(Picture(data, "Front cover", "Front Cover", coverMime)))
                }) { "Embedded cover art could not be written." }
            }

            val verified = withTagLibFileDescriptor(workingFile, writable = false, nativeClosesDescriptor = true) { fd ->
                TagLib.getMetadata(fd, readPictures = false)
            } ?: error("The updated audio file could not be verified.")
            val verifiedTitle = verified.propertyMap["TITLE"]?.firstOrNull()?.trim().orEmpty()
            if (title.isNotBlank() && !verifiedTitle.equals(title.trim(), ignoreCase = true)) {
                Log.w(TAG, "Saved title mismatch after normalization: expected='$title', actual='$verifiedTitle'")
            }
            writeStagedAudioFile(context, uri, workingFile, originalFile)
            runCatching {
                refreshMediaStoreAudioMetadata(
                    context = context,
                    uri = uri,
                    title = title,
                    artist = artist,
                    album = album,
                    albumArtist = albumArtist,
                    composer = composer,
                    year = year,
                    track = track,
                    genre = genre
                )
            }.onFailure { error ->
                Log.w(TAG, "Audio tags were saved but MediaStore indexing could not be refreshed", error)
            }
        } finally {
            workingFile.delete()
        }
    } finally {
        originalFile.delete()
    }
}

internal fun stageAudioFile(context: Context, uri: Uri): File {
    val displayName = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
    val extension = displayName
        ?.substringAfterLast('.', "")
        ?.takeIf { it.matches(Regex("[A-Za-z0-9]{1,8}")) }
        ?.lowercase()
    val suffix = extension?.let { ".$it" } ?: ".audio"
    val stagedFile = File.createTempFile("tag-editor-", suffix, context.cacheDir)
    var completed = false
    try {
        val input = context.contentResolver.openInputStream(uri)
            ?: error("The selected audio file could not be opened.")
        input.use { source ->
            FileOutputStream(stagedFile).use { destination ->
                source.copyTo(destination, 64 * 1024)
                destination.fd.sync()
            }
        }
        check(stagedFile.isFile && stagedFile.length() > 0L)
        completed = true
        return stagedFile
    } finally {
        if (!completed) stagedFile.delete()
    }
}

internal fun <T> withTagLibFileDescriptor(
    file: File,
    writable: Boolean,
    nativeClosesDescriptor: Boolean,
    block: (Int) -> T
): T {
    check(file.isFile && file.length() > 0L)
    val mode = if (writable) {
        ParcelFileDescriptor.MODE_READ_WRITE
    } else {
        ParcelFileDescriptor.MODE_READ_ONLY
    }
    ParcelFileDescriptor.open(file, mode).use { descriptor ->
        val fd = descriptor.dup().detachFd()
        var nativeCallStarted = false
        try {
            check(Os.readlink("/proc/self/fd/$fd").isNotBlank())
            nativeCallStarted = true
            return block(fd)
        } finally {
            if (!nativeClosesDescriptor || !nativeCallStarted) {
                runCatching { ParcelFileDescriptor.adoptFd(fd).close() }
            }
        }
    }
}

@Suppress("TooGenericExceptionCaught")
private fun writeStagedAudioFile(context: Context, uri: Uri, workingFile: File, backupFile: File) {
    try {
        replaceContentUriFile(context, uri, workingFile)
    } catch (error: Exception) {
        restoreAudioBackup(context, uri, backupFile, error)
        throw error
    }
}

private fun sha256(input: InputStream): ByteArray {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (count > 0) digest.update(buffer, 0, count)
    }
    return digest.digest()
}

private fun replaceContentUriFile(context: Context, uri: Uri, sourceFile: File) {
    val expectedDigest = sourceFile.inputStream().use(::sha256)
    val resolver = context.contentResolver
    val failures = mutableListOf<Throwable>()
    val writeStrategies = listOf(
        ::writeWithOutputStream,
        ::writeWithTruncatingDescriptor,
        ::writeWithReadWriteDescriptor
    )

    for (writeStrategy in writeStrategies) {
        val failure = runCatching {
            writeStrategy(resolver, uri, sourceFile)
            verifyContentUriDigest(context, uri, expectedDigest)
        }.exceptionOrNull()
        if (failure == null) return
        failures += failure
    }

    val finalFailure = failures.lastOrNull()
        ?: IOException("The selected audio provider did not accept the file update.")
    failures.dropLast(1).forEach(finalFailure::addSuppressed)
    throw IOException("The selected audio provider refused to replace the local audio file.", finalFailure)
}

private fun verifyContentUriDigest(context: Context, uri: Uri, expectedDigest: ByteArray) {
    val actualDigest = requireNotNull(context.contentResolver.openInputStream(uri)) {
        "The updated audio file could not be reopened for verification."
    }.use(::sha256)
    check(MessageDigest.isEqual(expectedDigest, actualDigest)) {
        "The updated audio file did not match the saved data."
    }
}

private fun writeWithOutputStream(resolver: android.content.ContentResolver, uri: Uri, sourceFile: File) {
    val destination = resolver.openOutputStream(uri, "wt")
        ?: throw IOException("The selected audio provider did not return a writable stream.")
    destination.use { output ->
        sourceFile.inputStream().use { source -> source.copyTo(output, 64 * 1024) }
        output.flush()
    }
}

private fun writeWithTruncatingDescriptor(
    resolver: android.content.ContentResolver,
    uri: Uri,
    sourceFile: File
) {
    val descriptor = resolver.openFileDescriptor(uri, "rwt")
        ?: throw IOException("The selected audio provider did not return a writable descriptor.")
    android.os.ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { destination ->
        sourceFile.inputStream().use { source -> source.copyTo(destination, 64 * 1024) }
        destination.flush()
        destination.fd.sync()
    }
}

private fun writeWithReadWriteDescriptor(
    resolver: android.content.ContentResolver,
    uri: Uri,
    sourceFile: File
) {
    val descriptor = resolver.openFileDescriptor(uri, "rw")
        ?: throw IOException("The selected audio provider did not return a read/write descriptor.")
    descriptor.use { writable ->
        Os.ftruncate(writable.fileDescriptor, 0L)
        Os.lseek(writable.fileDescriptor, 0L, OsConstants.SEEK_SET)
        FileOutputStream(writable.fileDescriptor).use { destination ->
            sourceFile.inputStream().use { source -> source.copyTo(destination, 64 * 1024) }
            destination.flush()
            destination.fd.sync()
        }
    }
}

private fun restoreAudioBackup(context: Context, uri: Uri, backupFile: File, cause: Exception) {
    runCatching {
        replaceContentUriFile(context, uri, backupFile)
    }.exceptionOrNull()?.let(cause::addSuppressed)
}

private fun refreshMediaStoreAudioMetadata(
    context: Context,
    uri: Uri,
    title: String,
    artist: String,
    album: String,
    albumArtist: String,
    composer: String,
    year: String,
    track: String,
    genre: String
) {
    if (uri.authority != "media") return
    val values = ContentValues().apply {
        put("title", title)
        put("artist", artist)
        put("album", album)
        put("album_artist", albumArtist)
        put("composer", composer)
        year.toIntOrNull()?.let { put("year", it) }
        track.toIntOrNull()?.let { put("track", it) }
        put("genre", genre)
    }
    runCatching { context.contentResolver.update(uri, values, null, null) }
    runCatching { context.contentResolver.notifyChange(uri, null) }
}

private fun String.withoutAudioExtension(): String = replace(
    Regex("\\.(mp3|mp2|m4a|m4p|m4b|aac|flac|wav|ogg|opus|wma|aif|aiff|alac|amr|ape|dsf|dff|dsdiff|wv|mka)$", RegexOption.IGNORE_CASE),
    ""
)


private fun getRecoverableWriteIntentSender(error: Throwable): android.content.IntentSender? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    return Api29RecoverableWrite.getIntentSender(error)
}

@androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
private object Api29RecoverableWrite {
    fun getIntentSender(error: Throwable): android.content.IntentSender? =
        generateSequence(error) { it.cause }
            .filterIsInstance<RecoverableSecurityException>()
            .firstOrNull()
            ?.userAction
            ?.actionIntent
            ?.intentSender
}


/** Reads a bounded number of bytes so a malformed or oversized import cannot exhaust memory. */
internal fun InputStream.readLimitedBytes(maxBytes: Int): ByteArray {
    require(maxBytes > 0)
    val output = ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
    val buffer = ByteArray(8 * 1024)
    var total = 0
    while (true) {
        val read = read(buffer, 0, minOf(buffer.size, maxBytes + 1 - total))
        if (read < 0) break
        total += read
        require(total <= maxBytes) { "The selected file is too large." }
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}

private const val MAX_COVER_DIMENSION_PX = 1024
private const val MAX_COVER_BYTES = 512 * 1024

private fun computeCoverSampleSize(width: Int, height: Int): Int {
    var sampleSize = 1
    while (width / sampleSize > MAX_COVER_DIMENSION_PX * 2 ||
        height / sampleSize > MAX_COVER_DIMENSION_PX * 2
    ) {
        sampleSize *= 2
    }
    return sampleSize
}

private fun scaleCoverBitmap(decoded: android.graphics.Bitmap): android.graphics.Bitmap {
    val maxSide = maxOf(decoded.width, decoded.height)
    if (maxSide <= MAX_COVER_DIMENSION_PX) return decoded
    val ratio = MAX_COVER_DIMENSION_PX.toFloat() / maxSide
    val targetW = (decoded.width * ratio).toInt().coerceAtLeast(1)
    val targetH = (decoded.height * ratio).toInt().coerceAtLeast(1)
    return android.graphics.Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
        if (it !== decoded) decoded.recycle()
    }
}

private fun encodeCoverJpeg(bitmap: android.graphics.Bitmap): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    var quality = 85
    bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, output)
    while (output.size() > MAX_COVER_BYTES && quality > 45) {
        output.reset()
        quality -= 10
        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, output)
    }
    return output.toByteArray()
}

private fun compressCoverImageBytes(rawBytes: ByteArray, sourceMime: String): Pair<String, ByteArray> {
    if (sourceMime.equals("image/gif", ignoreCase = true) && rawBytes.size <= MAX_COVER_BYTES) {
        return sourceMime to rawBytes
    }
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
    val tooLarge = bounds.outWidth > MAX_COVER_DIMENSION_PX ||
        bounds.outHeight > MAX_COVER_DIMENSION_PX ||
        rawBytes.size > MAX_COVER_BYTES
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || !tooLarge) return sourceMime to rawBytes

    val decodeOptions = android.graphics.BitmapFactory.Options().apply {
        inSampleSize = computeCoverSampleSize(bounds.outWidth, bounds.outHeight)
    }
    val decoded = android.graphics.BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
        ?: return sourceMime to rawBytes
    val scaled = scaleCoverBitmap(decoded)
    return try {
        "image/jpeg" to encodeCoverJpeg(scaled)
    } finally {
        scaled.recycle()
    }
}
