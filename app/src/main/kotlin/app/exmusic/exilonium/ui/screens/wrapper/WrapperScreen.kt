package app.exmusic.exilonium.ui.screens.wrapper

import android.content.ClipData
import android.content.Context
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.media.MediaScannerConnection
import android.widget.Toast
import android.content.Intent
import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.exilonium.BuildConfig
import app.exmusic.exilonium.wrapper.WrapperSnapshot
import app.exmusic.exilonium.profile.LocalProfileStore
import app.exmusic.exilonium.R
import app.exmusic.exilonium.wrapper.WrapperProfileKey
import app.exmusic.exilonium.wrapper.WrapperRepository
import java.io.File
import java.io.FileInputStream
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class WrapperMode { SONGS, VIDEOS, MIXED }
internal enum class WrapperPeriod { ALL_TIME, LAST_30_DAYS, LAST_90_DAYS, THIS_YEAR }
internal enum class WrapperLayout(val labelRes: Int) {
    POSTER(R.string.wrapper_layout_poster),
    MAGAZINE(R.string.wrapper_layout_magazine),
    GRID(R.string.wrapper_layout_grid),
    MINIMAL(R.string.wrapper_layout_minimal),
    RETRO(R.string.wrapper_layout_retro),
    ORBIT(R.string.wrapper_layout_orbit)
}

internal enum class WrapperStyle(
    val label: String,
    val start: Color,
    val end: Color,
    val accent: Color,
    val foreground: Color
) {
    AURORA("Aurora", Color(0xFF182B49), Color(0xFF6156A7), Color(0xFFB9F5E8), Color.White),
    NEON("Neon Pulse", Color(0xFF11131F), Color(0xFF5D1E72), Color(0xFFFD5BC7), Color.White),
    SUNSET("Sunset", Color(0xFF55264C), Color(0xFFE47756), Color(0xFFFFD28A), Color.White),
    EDITORIAL("Editorial", Color(0xFFF1EBDD), Color(0xFFD4D0C5), Color(0xFFAC493E), Color(0xFF222222)),
    MIDNIGHT("Midnight", Color(0xFF070B19), Color(0xFF202B46), Color(0xFF72B9FF), Color.White),
    CANDY("Candy", Color(0xFF6B3B76), Color(0xFFFF91B8), Color(0xFFFFE4A8), Color.White),
    BLUEPRINT("Blueprint", Color(0xFF073B5B), Color(0xFF146B87), Color(0xFFB8F2E6), Color.White),
    RETRO("Retro Tape", Color(0xFF39291F), Color(0xFF97734B), Color(0xFFFFD98C), Color(0xFFFFF5E7)),
    MONOCHROME("Monochrome", Color(0xFF121212), Color(0xFF454545), Color(0xFFE4E4E4), Color.White),
    DREAMSCAPE("Dreamscape", Color(0xFF3D427B), Color(0xFFB09BD4), Color(0xFFFFE0F2), Color.White),
    CITRUS("Citrus Pop", Color(0xFF26422B), Color(0xFF8BAA46), Color(0xFFE8FF9B), Color.White),
    CHROME("Chrome", Color(0xFF343D50), Color(0xFF8C9BAE), Color(0xFFFFFFFF), Color.White)
}

internal enum class WrapperFont(val label: String, val family: FontFamily, val resourceId: Int) {
    INTER(
        "Inter Display",
        FontFamily(Font(R.font.wrapper_inter_display, FontWeight.Medium)),
        R.font.wrapper_inter_display
    ),
    LATO("Lato", FontFamily(Font(R.font.wrapper_lato, FontWeight.Medium)), R.font.wrapper_lato),
    COMFORTAA("Comfortaa", FontFamily(Font(R.font.wrapper_comfortaa, FontWeight.Light)), R.font.wrapper_comfortaa),
    GARAMOND(
        "EB Garamond",
        FontFamily(Font(R.font.wrapper_eb_garamond, FontWeight.Normal)),
        R.font.wrapper_eb_garamond
    ),
    MONO("Mono", FontFamily(Font(R.font.wrapper_dejavu_mono, FontWeight.Normal)), R.font.wrapper_dejavu_mono),
    CONDENSED(
        "Condensed",
        FontFamily(Font(R.font.wrapper_noto_condensed, FontWeight.SemiBold)),
        R.font.wrapper_noto_condensed
    )
}

private data class WrapperDateRange(val startMs: Long, val endMs: Long)
internal data class WrapperAppIdentity(val name: String, val icon: Drawable?)

@Composable
fun WrapperScreen(
    onOpenProfile: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val (colorPalette) = LocalAppearance.current
    val appName = remember(context) {
        context.applicationInfo.loadLabel(context.packageManager).toString()
    }
    val scope = rememberCoroutineScope()
    LaunchedEffect(context) { LocalProfileStore.load(context) }

    val profile = LocalProfileStore.currentProfile
    val profileKey = remember(profile.authProvider, profile.providerSubject) {
        WrapperProfileKey.from(profile)
    }
    val signedIn = profileKey != null
    val hasRequiredProfile = profile.displayName.isNotBlank() && profile.username.isNotBlank()
    val appIdentity = remember(context) { loadAppIdentity(context) }
    val designPreferences = remember(context) {
        context.getSharedPreferences("wrapper_card_design", Context.MODE_PRIVATE)
    }

    var modeName by rememberSaveable { mutableStateOf(WrapperMode.MIXED.name) }
    var periodName by rememberSaveable { mutableStateOf(WrapperPeriod.ALL_TIME.name) }
    var styleName by rememberSaveable {
        mutableStateOf(
            designPreferences.getString("style", null)
                ?.takeIf { saved -> WrapperStyle.entries.any { it.name == saved } }
                ?: WrapperStyle.entries.random().name
        )
    }
    var fontName by rememberSaveable {
        mutableStateOf(
            designPreferences.getString("font", null)
                ?.takeIf { saved -> WrapperFont.entries.any { it.name == saved } }
                ?: WrapperFont.entries.random().name
        )
    }
    var layoutName by rememberSaveable {
        mutableStateOf(
            designPreferences.getString("layout", null)
                ?.takeIf { saved -> WrapperLayout.entries.any { it.name == saved } }
                ?: WrapperLayout.entries.random().name
        )
    }
    LaunchedEffect(styleName, fontName, layoutName) {
        designPreferences.edit()
            .putString("style", styleName)
            .putString("font", fontName)
            .putString("layout", layoutName)
            .apply()
    }
    var snapshot by remember { mutableStateOf<WrapperSnapshot?>(null) }
    var generationJob by remember { mutableStateOf<Job?>(null) }
    var sharingJob by remember { mutableStateOf<Job?>(null) }
    var generationToken by remember { mutableLongStateOf(0L) }
    var sharingToken by remember { mutableLongStateOf(0L) }
    var isLoading by remember { mutableStateOf(false) }
    var isSharing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var shareError by remember { mutableStateOf<String?>(null) }

    // Cancel stale work and clear the previous snapshot when the account or period changes.
    LaunchedEffect(profileKey, periodName) {
        generationToken += 1L
        sharingToken += 1L
        generationJob?.cancel()
        generationJob = null
        sharingJob?.cancel()
        sharingJob = null
        snapshot = null
        isLoading = false
        isSharing = false
        errorMessage = null
        shareError = null
    }

    val mode = WrapperMode.valueOf(modeName)
    val period = WrapperPeriod.valueOf(periodName)
    val style = WrapperStyle.valueOf(styleName)
    val font = WrapperFont.valueOf(fontName)
    val layout = WrapperLayout.valueOf(layoutName)

    fun generateWrapper() {
        val requestedProfileKey = profileKey ?: return
        val range = dateRangeFor(period)
        generationJob?.cancel()
        val requestToken = generationToken + 1L
        generationToken = requestToken
        generationJob = scope.launch {
            isLoading = true
            errorMessage = null
            snapshot = null
            try {
                val generated = withContext(Dispatchers.IO) {
                    WrapperRepository.load(range.startMs, range.endMs, requestedProfileKey)
                }
                if (profileKey == requestedProfileKey) snapshot = generated
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: java.io.IOException) {
                if (profileKey == requestedProfileKey) {
                    errorMessage = error.message ?: context.getString(R.string.wrapper_load_failed)
                }
            } catch (error: IllegalStateException) {
                if (profileKey == requestedProfileKey) {
                    errorMessage = error.message ?: context.getString(R.string.wrapper_load_failed)
                }
            } catch (error: IllegalArgumentException) {
                if (profileKey == requestedProfileKey) {
                    errorMessage = error.message ?: context.getString(R.string.wrapper_load_failed)
                }
            } catch (error: android.database.sqlite.SQLiteException) {
                if (profileKey == requestedProfileKey) {
                    errorMessage = error.message ?: context.getString(R.string.wrapper_load_failed)
                }
            } finally {
                if (generationToken == requestToken) isLoading = false
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                appName,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = colorPalette.text
            )
            Text(
                stringResource(R.string.wrapper_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = colorPalette.textSecondary
            )
        }

        if (!signedIn || !hasRequiredProfile) {
            WrapperAccessCard(signedIn = signedIn, onOpenProfile = onOpenProfile)
        } else {
            WrapperModeSelector(mode) { selected ->
                modeName = selected.name
            }
            WrapperPeriodSelector(period) { selected ->
                periodName = selected.name
                snapshot = null
            }
            Button(onClick = ::generateWrapper, enabled = !isLoading, modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(if (isLoading) R.string.wrapper_generating else R.string.wrapper_generate),
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                stringResource(R.string.wrapper_on_demand_note),
                style = MaterialTheme.typography.bodySmall,
                color = colorPalette.textSecondary
            )
            errorMessage?.let { Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            ) }
            shareError?.let { Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            ) }

            snapshot?.let { data ->
                WrapperDesigner(
                    profile = profile,
                    appIdentity = appIdentity,
                    mode = mode,
                    period = period,
                    snapshot = data,
                    style = style,
                    font = font,
                    layout = layout,
                    isSharing = isSharing,
                    onShare = {
                        sharingJob?.cancel()
                        val requestToken = sharingToken + 1L
                        sharingToken = requestToken
                        sharingJob = scope.launch {
                            isSharing = true
                            shareError = null
                            try {
                                val imageFiles = withContext(Dispatchers.IO) {
                                    createWrapperShareImages(
                                        context = context,
                                        profile = profile,
                                        appIdentity = appIdentity,
                                        snapshot = data,
                                        mode = mode,
                                        period = period,
                                        style = style,
                                        font = font,
                                        layout = layout
                                    )
                                }
                                require(imageFiles.isNotEmpty()) { "No Wrapper cards were generated." }
                                val imageUris = ArrayList(imageFiles.map { imageFile ->
                                    FileProvider.getUriForFile(
                                        context,
                                        "${BuildConfig.APPLICATION_ID}.fileprovider",
                                        imageFile
                                    )
                                })
                                val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                    type = "image/png"
                                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, imageUris)
                                    clipData = ClipData.newUri(
                                        context.contentResolver,
                                        appName,
                                        imageUris.first()
                                    ).apply {
                                        imageUris.drop(1).forEach { addItem(ClipData.Item(it)) }
                                    }
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(
                                    Intent.createChooser(
                                        shareIntent,
                                        context.getString(R.string.wrapper_share_chooser)
                                    )
                                )
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: java.io.IOException) {
                                if (sharingToken == requestToken) {
                                    shareError = error.message ?: context.getString(R.string.wrapper_share_failed)
                                }
                            } catch (error: IllegalStateException) {
                                if (sharingToken == requestToken) {
                                    shareError = error.message ?: context.getString(R.string.wrapper_share_failed)
                                }
                            } catch (error: IllegalArgumentException) {
                                if (sharingToken == requestToken) {
                                    shareError = error.message ?: context.getString(R.string.wrapper_share_failed)
                                }
                            } catch (error: SecurityException) {
                                if (sharingToken == requestToken) {
                                    shareError = error.message ?: context.getString(R.string.wrapper_share_failed)
                                }
                            } catch (error: android.content.ActivityNotFoundException) {
                                if (sharingToken == requestToken) {
                                    shareError = error.message ?: context.getString(R.string.wrapper_share_failed)
                                }
                            } catch (error: android.content.res.Resources.NotFoundException) {
                                if (sharingToken == requestToken) {
                                    shareError = error.message ?: context.getString(R.string.wrapper_share_failed)
                                }
                            } finally {
                                if (sharingToken == requestToken) isSharing = false
                            }
                        }
                    },
                    onDownload = {
                        sharingJob?.cancel()
                        val requestToken = sharingToken + 1L
                        sharingToken = requestToken
                        sharingJob = scope.launch {
                            isSharing = true
                            shareError = null
                            try {
                                val imageFiles = withContext(Dispatchers.IO) {
                                    createWrapperShareImages(
                                        context = context,
                                        profile = profile,
                                        appIdentity = appIdentity,
                                        snapshot = data,
                                        mode = mode,
                                        period = period,
                                        style = style,
                                        font = font,
                                        layout = layout
                                    )
                                }
                                require(imageFiles.isNotEmpty()) { "No Wrapper cards were generated." }
                                val savedCount = withContext(Dispatchers.IO) {
                                    saveWrapperPngsToDownloads(context, imageFiles)
                                }
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.wrapper_downloaded_png, savedCount),
                                    Toast.LENGTH_LONG
                                ).show()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: java.io.IOException) {
                                if (sharingToken == requestToken) {
                                    shareError = error.message ?: context.getString(R.string.wrapper_share_failed)
                                }
                            } catch (error: SecurityException) {
                                if (sharingToken == requestToken) {
                                    shareError = error.message ?: context.getString(R.string.wrapper_share_failed)
                                }
                            } catch (error: IllegalStateException) {
                                if (sharingToken == requestToken) {
                                    shareError = error.message ?: context.getString(R.string.wrapper_share_failed)
                                }
                            } catch (error: IllegalArgumentException) {
                                if (sharingToken == requestToken) {
                                    shareError = error.message ?: context.getString(R.string.wrapper_share_failed)
                                }
                            } catch (error: android.content.res.Resources.NotFoundException) {
                                if (sharingToken == requestToken) {
                                    shareError = error.message ?: context.getString(R.string.wrapper_share_failed)
                                }
                            } finally {
                                if (sharingToken == requestToken) isSharing = false
                            }
                        }
                    },
                    onStyleChange = { styleName = it.name },
                    onFontChange = { fontName = it.name },
                    onLayoutChange = { layoutName = it.name },
                    onShuffle = {
                        styleName = WrapperStyle.entries.filterNot { it == style }.random().name
                        fontName = WrapperFont.entries.filterNot { it == font }.random().name
                        layoutName = WrapperLayout.entries.filterNot { it == layout }.random().name
                    }
                )
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}


private fun saveWrapperPngsToDownloads(context: Context, files: List<File>): Int {
    val resolver = context.contentResolver
    val time = System.currentTimeMillis()
    var saved = 0
    files.forEachIndexed { index, source ->
        require(source.isFile && source.length() > 0L) { "A generated Wrapper PNG is missing." }
        val displayName = "eXMusic-Wrapper-$time-${index + 1}.png"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/eXMusic/Wrapper")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create the Wrapper download file.")
            var publishedSuccessfully = false
            try {
                resolver.openOutputStream(uri, "w")?.use { output ->
                    FileInputStream(source).use { input -> input.copyTo(output, 64 * 1024) }
                } ?: error("Could not write the Wrapper PNG.")
                val published = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                check(resolver.update(uri, published, null, null) == 1) {
                    "Could not publish the Wrapper PNG to Downloads."
                }
                publishedSuccessfully = true
            } finally {
                if (!publishedSuccessfully) {
                    runCatching { resolver.delete(uri, null, null) }
                }
            }
        } else {
            check(
                androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            ) { "Storage permission is required on Android 9 and older to save PNG files." }
            @Suppress("DEPRECATION")
            val directory = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "eXMusic/Wrapper"
            )
            check(directory.exists() || directory.mkdirs()) { "Could not create the Wrapper download folder." }
            val destination = File(directory, displayName)
            FileInputStream(source).use { input ->
                destination.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
            }
            MediaScannerConnection.scanFile(context, arrayOf(destination.absolutePath), arrayOf("image/png"), null)
        }
        saved++
    }
    return saved
}

private fun dateRangeFor(period: WrapperPeriod): WrapperDateRange {
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()
    val today = LocalDate.now(zone)
    val start = when (period) {
        WrapperPeriod.ALL_TIME -> 0L
        WrapperPeriod.LAST_30_DAYS -> today.minusDays(29).atStartOfDay(zone).toInstant().toEpochMilli()
        WrapperPeriod.LAST_90_DAYS -> today.minusDays(89).atStartOfDay(zone).toInstant().toEpochMilli()
        WrapperPeriod.THIS_YEAR -> Year.now(zone).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }
    return WrapperDateRange(start, now + 1L)
}

private fun loadAppIdentity(context: Context): WrapperAppIdentity = runCatching {
    val appInfo = context.packageManager.getApplicationInfo(context.packageName, 0)
    WrapperAppIdentity(
        context.packageManager.getApplicationLabel(appInfo).toString(),
        context.packageManager.getApplicationIcon(appInfo)
    )
}.getOrElse {
    WrapperAppIdentity(
        context.packageName,
        runCatching { context.packageManager.getApplicationIcon(context.packageName) }.getOrNull()
    )
}

internal fun formatPlayTime(milliseconds: Long): String {
    val totalMinutes = milliseconds.coerceAtLeast(0L) / 60_000L
    val days = totalMinutes / (24L * 60L)
    val hours = (totalMinutes % (24L * 60L)) / 60L
    val minutes = totalMinutes % 60L
    return when {
        days > 0L -> "${days}d ${hours}h"
        hours > 0L -> "${hours}h ${minutes}m"
        else -> "${minutes}m"
    }
}

internal fun formatMonth(value: String): String = runCatching {
    YearMonth.parse(value).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
}.getOrDefault(value)

internal fun formatCount(value: Long): String = NumberFormat.getIntegerInstance().format(value.coerceAtLeast(0L))
