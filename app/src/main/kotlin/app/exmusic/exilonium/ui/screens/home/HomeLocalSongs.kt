package app.exmusic.exilonium.ui.screens.home

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import app.exmusic.exilonium.ui.components.themed.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.core.ui.utils.isAtLeastAndroid13
import app.exmusic.core.ui.utils.isCompositionLaunched
import app.exmusic.exilonium.Database
import app.exmusic.exilonium.R
import app.exmusic.exilonium.models.Song
import app.exmusic.exilonium.preferences.OrderPreferences
import app.exmusic.exilonium.service.LOCAL_KEY_PREFIX
import app.exmusic.exilonium.transaction
import app.exmusic.exilonium.ui.components.themed.SecondaryTextButton
import app.exmusic.exilonium.ui.screens.Route
import app.exmusic.exilonium.utils.AudioMediaCursor
import app.exmusic.exilonium.utils.hasPermission
import app.exmusic.exilonium.utils.medium
import app.exmusic.exilonium.utils.performTickHaptic
import app.exmusic.exilonium.utils.rememberHapticFeedback
import app.exmusic.exilonium.utils.toast
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val permission = if (isAtLeastAndroid13) Manifest.permission.READ_MEDIA_AUDIO
else Manifest.permission.READ_EXTERNAL_STORAGE

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Route
@Composable
fun HomeLocalSongs(onSearchClick: () -> Unit) = with(OrderPreferences) {
    val context = LocalContext.current
    val (colorPalette, typography) = LocalAppearance.current
    val scope = rememberCoroutineScope()
    val haptic = rememberHapticFeedback()
    val refreshThreshold = with(LocalDensity.current) { 72.dp.toPx() }

    var hasPermission by remember(isCompositionLaunched()) {
        mutableStateOf(context.applicationContext.hasPermission(permission))
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { hasPermission = it }
    )

    var scannedIds by remember { mutableStateOf<Set<String>?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullToRefreshState()

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            context.musicFilesAsFlow().collect { scanned ->
                if (scanned != null) {
                    val ids = scanned.mapTo(HashSet(scanned.size)) { it.id }
                    if (ids != scannedIds) scannedIds = ids
                }
            }
        }
    }

    val songProvider = remember(localSongSortBy, localSongSortOrder, scannedIds) {
        val presentIds = scannedIds
        {
            Database.songs(
                sortBy = localSongSortBy,
                sortOrder = localSongSortOrder,
                isLocal = true
            ).map { songs ->
                songs.filter { song ->
                    song.durationText != "0:00" && (presentIds == null || song.id in presentIds)
                }
            }
        }
    }

    val refreshLocalSongs: () -> Unit = {
        if (!refreshing) {
            haptic.performTickHaptic()
            refreshing = true
            scope.launch {
                val refreshStartedAt = SystemClock.elapsedRealtime()
                try {
                    val scanned = runCatching {
                        withContext(Dispatchers.IO) { queryLocalMusicFiles(context) }
                    }.getOrElse { error ->
                        Log.e("HomeLocalSongs", "Unable to refresh local music", error)
                        context.toast(R.string.error_message)
                        null
                    }
                    if (scanned != null) {
                        withContext(Dispatchers.IO) {
                            transaction {
                                Database.insertSongs(scanned)
                                scanned.forEach { song ->
                                    Database.updateThumbnailUrlIfChanged(song.id, song.thumbnailUrl)
                                }
                            }
                        }
                        scannedIds = scanned.mapTo(HashSet(scanned.size), Song::id)
                    }
                } finally {
                    withContext(NonCancellable) {
                        val elapsed = SystemClock.elapsedRealtime() - refreshStartedAt
                        if (elapsed < 500L) delay(500L - elapsed)
                    }
                    refreshing = false
                }
            }
        }
    }

    if (hasPermission) {
        PullToRefreshBox(
            state = pullRefreshState,
            isRefreshing = refreshing,
            onRefresh = refreshLocalSongs,
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullRefreshState,
                    isRefreshing = refreshing,
                    containerColor = colorPalette.background2,
                    color = colorPalette.accent,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            },
            modifier = Modifier.fillMaxSize()
        ) {
            HomeSongs(
                onSearchClick = onSearchClick,
                songProvider = songProvider,
                sortBy = localSongSortBy,
                setSortBy = { localSongSortBy = it },
                sortOrder = localSongSortOrder,
                setSortOrder = { localSongSortOrder = it },
                title = stringResource(R.string.local)
            )
        }
    } else {
        LaunchedEffect(Unit) { launcher.launch(permission) }

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BasicText(
                text = stringResource(R.string.media_permission_declined),
                modifier = Modifier.fillMaxWidth(0.75f),
                style = typography.m.medium
            )
            Spacer(modifier = Modifier.height(12.dp))
            SecondaryTextButton(
                text = stringResource(R.string.open_settings),
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                    )
                }
            )
        }
    }
}

private fun queryLocalMusicFiles(context: Context): List<Song>? = AudioMediaCursor.query(context.contentResolver) {
    buildList {
        while (next()) {
            if (!isMusic || duration == 0) continue
            add(
                Song(
                    id = "$LOCAL_KEY_PREFIX$id",
                    title = name,
                    artistsText = artist,
                    durationText = duration.milliseconds.toComponents { minutes, seconds, _ ->
                        "$minutes:${seconds.toString().padStart(2, '0')}"
                    },
                    thumbnailUrl = albumUri.toString()
                )
            )
        }
    }
}

private val mediaScope = CoroutineScope(Dispatchers.IO + CoroutineName("MediaStore worker"))
fun Context.musicFilesAsFlow(): StateFlow<List<Song>?> = flow {
    var version: String? = null

    while (currentCoroutineContext().isActive) {
        val newVersion = runCatching { MediaStore.getVersion(applicationContext) }
            .onFailure { Log.w("HomeLocalSongs", "Unable to read the MediaStore version", it) }
            .getOrNull()

        if (newVersion != null && version != newVersion) {
            val scanned = runCatching { queryLocalMusicFiles(this@musicFilesAsFlow) }
                .onFailure { Log.w("HomeLocalSongs", "Unable to scan local music files", it) }
                .getOrNull()
            if (scanned != null) {
                version = newVersion
                emit(scanned)
            }
        }
        delay(5.seconds)
    }
}.distinctUntilChanged()
    .onEach { songs ->
        transaction {
            Database.insertSongs(songs)
            songs.forEach { song ->
                Database.updateThumbnailUrlIfChanged(song.id, song.thumbnailUrl)
            }
        }
    }
    .stateIn(mediaScope, SharingStarted.WhileSubscribed(5_000), null)
