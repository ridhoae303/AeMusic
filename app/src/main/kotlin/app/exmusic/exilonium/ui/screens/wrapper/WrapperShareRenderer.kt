package app.exmusic.exilonium.ui.screens.wrapper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import app.exmusic.exilonium.models.WrapperActivityStat
import app.exmusic.exilonium.models.WrapperAlbumStat
import app.exmusic.exilonium.models.WrapperCreatorStat
import app.exmusic.exilonium.models.WrapperMediaStat
import app.exmusic.exilonium.wrapper.WrapperSnapshot
import app.exmusic.exilonium.models.WrapperSummary
import app.exmusic.exilonium.profile.LocalProfile
import app.exmusic.exilonium.R
import coil3.imageLoader
import coil3.request.allowHardware
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException

private enum class WrapperSharePage { OVERVIEW, SONGS, ALBUMS, VIDEOS }

internal suspend fun createWrapperShareImages(
    context: Context,
    profile: LocalProfile,
    appIdentity: WrapperAppIdentity,
    snapshot: WrapperSnapshot,
    mode: WrapperMode,
    period: WrapperPeriod,
    style: WrapperStyle,
    font: WrapperFont,
    layout: WrapperLayout
): List<File> {
    val pages = buildList {
        add(WrapperSharePage.OVERVIEW)
        if (mode != WrapperMode.VIDEOS) {
            add(WrapperSharePage.SONGS)
            add(WrapperSharePage.ALBUMS)
        }
        if (mode != WrapperMode.SONGS) add(WrapperSharePage.VIDEOS)
    }
    val exportDirectory = File(context.cacheDir, "wrapper_exports").apply { mkdirs() }
    val cutoff = System.currentTimeMillis() - 7L * 24L * 60L * 60L * 1000L
    exportDirectory.listFiles()
        ?.filter { it.isFile && it.lastModified() < cutoff }
        ?.forEach(File::delete)
    val exportId = System.currentTimeMillis()
    val artwork = linkedMapOf<String, Bitmap>()
    val artworkUrls = buildList {
        addAll(snapshot.topSongs.mapNotNull { it.thumbnailUrl })
        addAll(snapshot.topVideos.mapNotNull { it.thumbnailUrl })
        addAll(snapshot.topAlbums.mapNotNull { it.thumbnailUrl })
        addAll(
            listOfNotNull(
                snapshot.firstPlayedMedia?.thumbnailUrl,
                snapshot.firstPlayedSong?.thumbnailUrl,
                snapshot.firstPlayedVideo?.thumbnailUrl
            )
        )
    }.distinct().take(18)
    val generatedFiles = mutableListOf<File>()
    var completed = false
    try {
        for (url in artworkUrls) {
            try {
                val request = ImageRequest.Builder(context.applicationContext)
                    .data(url)
                    .size(180)
                    .allowHardware(false)
                    .build()
                val result = context.applicationContext.imageLoader.execute(request) as? SuccessResult
                result?.image?.toBitmap(180, 180)?.let { bitmap -> artwork[url] = bitmap }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
        }
        pages.forEachIndexed { index, page ->
            generatedFiles += createWrapperSharePage(
                context = context,
                profile = profile,
                appIdentity = appIdentity,
                snapshot = snapshot,
                mode = mode,
                period = period,
                style = style,
                font = font,
                layout = layout,
                artwork = artwork,
                page = page,
                pageNumber = index + 1,
                pageCount = pages.size,
                exportId = exportId
            )
        }
        completed = true
        return generatedFiles.toList()
    } finally {
        if (!completed) generatedFiles.forEach(File::delete)
        artwork.values.forEach { bitmap ->
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }
}


private data class WrapperOverviewData(
    val summary: WrapperSummary,
    val firstPlayed: WrapperMediaStat?,
    val activeMonth: WrapperActivityStat?,
    val firstLabel: Int,
    val topItem: WrapperMediaStat?
)

private fun selectWrapperOverview(
    snapshot: WrapperSnapshot,
    mode: WrapperMode
): WrapperOverviewData = when (mode) {
    WrapperMode.SONGS -> WrapperOverviewData(
        summary = snapshot.songs,
        firstPlayed = snapshot.firstPlayedSong,
        activeMonth = snapshot.songsMostActiveMonth,
        firstLabel = R.string.wrapper_first_song,
        topItem = snapshot.topSongs.firstOrNull()
    )
    WrapperMode.VIDEOS -> WrapperOverviewData(
        summary = snapshot.videos,
        firstPlayed = snapshot.firstPlayedVideo,
        activeMonth = snapshot.videosMostActiveMonth,
        firstLabel = R.string.wrapper_first_video,
        topItem = snapshot.topVideos.firstOrNull()
    )
    WrapperMode.MIXED -> WrapperOverviewData(
        summary = snapshot.overall,
        firstPlayed = snapshot.firstPlayedMedia,
        activeMonth = snapshot.mostActiveMonth,
        firstLabel = R.string.wrapper_first_played,
        topItem = (snapshot.topSongs + snapshot.topVideos).maxByOrNull { it.playCount }
    )
}

private class WrapperCardCanvas(
    val context: Context,
    val profile: LocalProfile,
    val snapshot: WrapperSnapshot,
    val mode: WrapperMode,
    val style: WrapperStyle,
    val artwork: Map<String, Bitmap>,
    val canvas: Canvas,
    val paint: Paint,
    val foreground: Int,
    val muted: Int,
    val accent: Int,
    val normalTypeface: Typeface,
    val boldTypeface: Typeface
) {
    fun roundedBox(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        color: Int,
        radius: Float = 30f
    ) {
        paint.color = color
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(RectF(left, top, right, bottom), radius, radius, paint)
    }

    fun lineText(
        value: String,
        x: Float,
        baseline: Float,
        size: Float,
        color: Int = foreground,
        face: Typeface = normalTypeface,
        maxWidth: Float = 900f
    ) {
        paint.color = color
        paint.textSize = size
        paint.typeface = face
        paint.style = Paint.Style.FILL
        val rawText = value.replace('\n', ' ').trim()
        if (rawText.isEmpty()) return
        val textPaint = TextPaint(paint).apply {
            textLocales = context.resources.configuration.locales
        }
        val fitted = TextUtils.ellipsize(
            rawText,
            textPaint,
            maxWidth.coerceAtLeast(1f),
            TextUtils.TruncateAt.END
        ).toString()
        // StaticLayout applies Android's bidi shaping rules. Canvas.drawText uses a basic
        // single-run path that can place Arabic glyphs in the wrong visual order in exported cards.
        val textLayout = StaticLayout.Builder.obtain(
            fitted,
            0,
            fitted.length,
            textPaint,
            maxWidth.toInt().coerceAtLeast(1)
        )
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(
                if (context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                    TextDirectionHeuristics.FIRSTSTRONG_RTL
                } else {
                    TextDirectionHeuristics.FIRSTSTRONG_LTR
                }
            )
            .setMaxLines(1)
            .setIncludePad(false)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            .build()
        canvas.save()
        try {
            canvas.translate(x, baseline - textLayout.getLineBaseline(0).toFloat())
            textLayout.draw(canvas)
        } finally {
            canvas.restore()
        }
    }

    fun drawAvatar(path: String, left: Float, top: Float, size: Float) {
        val avatar = path.takeIf(String::isNotBlank)?.let { filePath ->
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(filePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    null
                } else {
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 512) {
                        sample *= 2
                    }
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    BitmapFactory.decodeFile(filePath, options)
                }
            }.getOrNull()
        }
        if (avatar == null) {
            paint.color = accent
            canvas.drawCircle(left + size / 2f, top + size / 2f, size / 2f, paint)
            lineText(
                profile.displayName.take(1).uppercase().ifBlank { "A" },
                left + size * 0.32f,
                top + size * 0.68f,
                size * 0.44f,
                style.start.toArgb(),
                boldTypeface,
                size * 0.5f
            )
            return
        }
        try {
            val clip = Path().apply {
                addCircle(left + size / 2f, top + size / 2f, size / 2f, Path.Direction.CW)
            }
            val side = minOf(avatar.width, avatar.height)
            val srcLeft = (avatar.width - side) / 2
            val srcTop = (avatar.height - side) / 2
            canvas.save()
            try {
                canvas.clipPath(clip)
                paint.color = android.graphics.Color.WHITE
                paint.alpha = 255
                canvas.drawBitmap(
                    avatar,
                    android.graphics.Rect(srcLeft, srcTop, srcLeft + side, srcTop + side),
                    RectF(left, top, left + size, top + size),
                    paint
                )
            } finally {
                canvas.restore()
            }
        } finally {
            avatar.recycle()
        }
    }

    fun drawArtwork(url: String?, left: Float, top: Float, size: Float, fallbackIndex: Int) {
        val bitmap = url?.let(artwork::get)
        val bounds = RectF(left, top, left + size, top + size)
        if (bitmap == null || bitmap.isRecycled) {
            roundedBox(left, top, left + size, top + size, accent, 18f)
            lineText(
                fallbackIndex.toString().padStart(2, '0'),
                left + size * 0.24f,
                top + size * 0.66f,
                size * 0.36f,
                style.start.toArgb(),
                boldTypeface,
                size * 0.55f
            )
            return
        }
        val clip = Path().apply { addRoundRect(bounds, 18f, 18f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        paint.color = android.graphics.Color.WHITE
        paint.alpha = 255
        val sourceSide = minOf(bitmap.width, bitmap.height)
        val sourceLeft = (bitmap.width - sourceSide) / 2
        val sourceTop = (bitmap.height - sourceSide) / 2
        canvas.drawBitmap(
            bitmap,
            android.graphics.Rect(
                sourceLeft,
                sourceTop,
                sourceLeft + sourceSide,
                sourceTop + sourceSide
            ),
            bounds,
            paint
        )
        canvas.restore()
    }

    fun drawMediaRows(title: String, subtitle: String, items: List<WrapperMediaStat>, top: Float) {
        lineText(title.uppercase(Locale.getDefault()), 75f, top, 34f, accent, boldTypeface, 900f)
        lineText(subtitle, 75f, top + 38f, 22f, muted, normalTypeface, 900f)
        var y = top + 65f
        items.take(5).forEachIndexed { index, item ->
            roundedBox(70f, y, 1010f, y + 112f, style.foreground.copy(alpha = 0.095f).toArgb(), 22f)
            drawArtwork(item.thumbnailUrl, 91f, y + 15f, 82f, index + 1)
            lineText(item.title, 195f, y + 46f, 29f, foreground, boldTypeface, 610f)
            val creator = item.creator.orEmpty()
                .ifBlank { context.getString(R.string.wrapper_unknown_creator) }
            lineText(creator, 195f, y + 82f, 21f, muted, normalTypeface, 610f)
            val plays = "${formatCount(item.playCount)} ${context.getString(R.string.wrapper_plays_short)}"
            lineText(plays, 825f, y + 64f, 23f, accent, boldTypeface, 160f)
            y += 126f
        }
        if (items.isEmpty()) {
            lineText(context.getString(R.string.wrapper_empty_top), 80f, y + 18f, 23f, muted, normalTypeface, 900f)
        }
    }

    fun drawCreatorRows(title: String, items: List<WrapperCreatorStat>, top: Float) {
        lineText(title.uppercase(Locale.getDefault()), 75f, top, 33f, accent, boldTypeface, 900f)
        var y = top + 28f
        items.take(5).forEachIndexed { index, item ->
            roundedBox(70f, y, 1010f, y + 74f, style.foreground.copy(alpha = 0.085f).toArgb(), 18f)
            lineText((index + 1).toString().padStart(2, '0'), 94f, y + 48f, 25f, accent, boldTypeface, 60f)
            lineText(item.name, 180f, y + 47f, 26f, foreground, boldTypeface, 560f)
            val plays = "${formatCount(item.playCount)} ${context.getString(R.string.wrapper_plays_short)}"
            lineText(plays, 790f, y + 47f, 22f, muted, normalTypeface, 190f)
            y += 84f
        }
        if (items.isEmpty()) {
            lineText(context.getString(R.string.wrapper_empty_top), 80f, y + 18f, 23f, muted, normalTypeface, 900f)
        }
    }

    fun drawAlbumRows(top: Float) {
        lineText(
            context.getString(R.string.wrapper_rank_by_plays),
            75f,
            top + 24f,
            22f,
            muted,
            normalTypeface,
            900f
        )
        var y = top + 52f
        snapshot.topAlbums.take(5).forEachIndexed { index, item ->
            roundedBox(70f, y, 1010f, y + 112f, style.foreground.copy(alpha = 0.095f).toArgb(), 22f)
            drawArtwork(item.thumbnailUrl, 91f, y + 15f, 82f, index + 1)
            lineText(item.title, 195f, y + 48f, 29f, foreground, boldTypeface, 605f)
            lineText(item.creator.orEmpty(), 195f, y + 83f, 21f, muted, normalTypeface, 605f)
            val plays = "${formatCount(item.playCount)} ${context.getString(R.string.wrapper_plays_short)}"
            lineText(plays, 825f, y + 64f, 23f, accent, boldTypeface, 160f)
            y += 126f
        }
        if (snapshot.topAlbums.isEmpty()) {
            lineText(context.getString(R.string.wrapper_empty_top), 80f, y + 18f, 23f, muted, normalTypeface, 900f)
        }
    }

    fun drawOverviewPage() {
        val overview = selectWrapperOverview(snapshot, mode)
        lineText(context.getString(R.string.wrapper_your_year), 75f, 510f, 82f, foreground, boldTypeface)
        lineText(context.getString(R.string.wrapper_in_sound), 75f, 600f, 82f, accent, boldTypeface)
        val metrics = listOf(
            context.getString(R.string.wrapper_total_time) to formatPlayTime(overview.summary.totalPlayTimeMs),
            context.getString(R.string.wrapper_total_plays) to formatCount(overview.summary.totalPlays),
            context.getString(R.string.wrapper_active_days) to formatCount(overview.summary.activeDays)
        )
        metrics.forEachIndexed { index, (label, value) ->
            val left = 70f + index * 315f
            roundedBox(left, 690f, left + 290f, 930f, style.foreground.copy(alpha = 0.12f).toArgb(), 28f)
            lineText(value, left + 20f, 790f, 43f, accent, boldTypeface, 250f)
            lineText(label, left + 20f, 850f, 25f, muted, normalTypeface, 250f)
        }
        roundedBox(70f, 1020f, 1010f, 1440f, style.foreground.copy(alpha = 0.105f).toArgb(), 32f)
        val firstLabel = context.getString(overview.firstLabel).uppercase(Locale.getDefault())
        lineText(firstLabel, 105f, 1095f, 27f, accent, boldTypeface)
        drawArtwork(overview.firstPlayed?.thumbnailUrl, 105f, 1120f, 180f, 1)
        lineText(
            overview.firstPlayed?.title ?: context.getString(R.string.wrapper_empty_top),
            315f,
            1175f,
            37f,
            foreground,
            boldTypeface,
            650f
        )
        lineText(overview.firstPlayed?.creator.orEmpty(), 315f, 1225f, 24f, muted, normalTypeface, 650f)
        val activeTitle = context.getString(R.string.wrapper_most_active_month)
            .uppercase(Locale.getDefault())
        lineText(activeTitle, 105f, 1320f, 25f, accent, boldTypeface)
        val activeLabel = overview.activeMonth?.let { formatMonth(it.period) }
            ?: context.getString(R.string.wrapper_empty_top)
        lineText(activeLabel, 105f, 1380f, 31f, foreground, boldTypeface)
        roundedBox(70f, 1500f, 1010f, 1785f, style.foreground.copy(alpha = 0.09f).toArgb(), 28f)
        val mostPlayedTitle = context.getString(R.string.wrapper_most_played_label)
            .uppercase(Locale.getDefault())
        lineText(mostPlayedTitle, 105f, 1580f, 25f, accent, boldTypeface)
        drawArtwork(overview.topItem?.thumbnailUrl, 105f, 1610f, 135f, 2)
        lineText(
            overview.topItem?.title ?: context.getString(R.string.wrapper_empty_top),
            270f,
            1665f,
            38f,
            foreground,
            boldTypeface,
            690f
        )
        val topPlays = overview.topItem?.let {
            "${formatCount(it.playCount)} ${context.getString(R.string.wrapper_plays_short)}"
        }.orEmpty()
        lineText(topPlays, 270f, 1720f, 25f, muted, normalTypeface, 690f)
    }

    fun drawSongsPage() {
        lineText(context.getString(R.string.wrapper_top_songs), 75f, 510f, 72f, foreground, boldTypeface)
        val subtitle = context.getString(R.string.wrapper_tracks_page_subtitle)
            .uppercase(Locale.getDefault())
        lineText(subtitle, 75f, 565f, 24f, accent, boldTypeface)
        drawMediaRows("", context.getString(R.string.wrapper_rank_by_plays), snapshot.topSongs, 640f)
        drawCreatorRows(context.getString(R.string.wrapper_top_artists), snapshot.topArtists, 1335f)
    }

    fun drawAlbumsPage() {
        lineText(context.getString(R.string.wrapper_top_albums), 75f, 510f, 72f, foreground, boldTypeface)
        val subtitle = context.getString(R.string.wrapper_albums_page_subtitle)
            .uppercase(Locale.getDefault())
        lineText(subtitle, 75f, 565f, 24f, accent, boldTypeface)
        drawAlbumRows(650f)
        val first = snapshot.firstPlayedSong
        roundedBox(70f, 1450f, 1010f, 1740f, style.foreground.copy(alpha = 0.10f).toArgb(), 28f)
        val firstLabel = context.getString(R.string.wrapper_first_song)
            .uppercase(Locale.getDefault())
        lineText(firstLabel, 245f, 1530f, 25f, accent, boldTypeface)
        drawArtwork(first?.thumbnailUrl, 105f, 1550f, 110f, 3)
        lineText(
            first?.title ?: context.getString(R.string.wrapper_empty_top),
            245f,
            1605f,
            38f,
            foreground,
            boldTypeface,
            730f
        )
        lineText(first?.creator.orEmpty(), 245f, 1665f, 23f, muted, normalTypeface, 730f)
    }

    fun drawVideosPage() {
        lineText(context.getString(R.string.wrapper_top_videos), 75f, 510f, 72f, foreground, boldTypeface)
        val subtitle = context.getString(R.string.wrapper_videos_page_subtitle)
            .uppercase(Locale.getDefault())
        lineText(subtitle, 75f, 565f, 24f, accent, boldTypeface)
        drawMediaRows("", context.getString(R.string.wrapper_rank_by_plays), snapshot.topVideos, 640f)
        drawCreatorRows(context.getString(R.string.wrapper_top_channels), snapshot.topChannels, 1335f)
    }
}

private fun WrapperCardCanvas.drawHeader(appIdentity: WrapperAppIdentity, pageNumber: Int, pageCount: Int) {
    val iconBounds = RectF(70f, 72f, 150f, 152f)
    val appIcon: Drawable? = appIdentity.icon?.constantState?.newDrawable()?.mutate()
        ?: appIdentity.icon
    if (appIcon != null) {
        val iconClip = Path().apply {
            addRoundRect(iconBounds, 20f, 20f, Path.Direction.CW)
        }
        canvas.save()
        try {
            canvas.clipPath(iconClip)
            appIcon.setBounds(70, 72, 150, 152)
            appIcon.draw(canvas)
        } finally {
            canvas.restore()
        }
    } else {
        roundedBox(70f, 72f, 150f, 152f, accent, 20f)
    }
    lineText(
        appIdentity.name,
        175f,
        124f,
        39f,
        foreground,
        boldTypeface,
        if (context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) 610f else 670f
    )
    val pageCountLabel = "${pageNumber.toString().padStart(2, '0')} / ${pageCount.toString().padStart(2, '0')}"
    lineText(pageCountLabel, 830f, 124f, 28f, muted, normalTypeface, 180f)
}

private fun WrapperCardCanvas.drawProfileDetails(period: WrapperPeriod) {
    val periodLabel = when (period) {
        WrapperPeriod.ALL_TIME -> context.getString(R.string.wrapper_range_all)
        WrapperPeriod.LAST_30_DAYS -> context.getString(R.string.wrapper_range_30)
        WrapperPeriod.LAST_90_DAYS -> context.getString(R.string.wrapper_range_90)
        WrapperPeriod.THIS_YEAR -> context.getString(R.string.wrapper_range_year)
    }
    val modeLabel = when (mode) {
        WrapperMode.SONGS -> context.getString(R.string.wrapper_mode_songs)
        WrapperMode.VIDEOS -> context.getString(R.string.wrapper_mode_videos)
        WrapperMode.MIXED -> context.getString(R.string.wrapper_mode_mixed)
    }
    roundedBox(70f, 185f, 1010f, 365f, style.foreground.copy(alpha = 0.10f).toArgb(), 32f)
    drawAvatar(profile.avatarPath, 100f, 215f, 112f)
    lineText(
        profile.displayName,
        245f,
        272f,
        47f,
        foreground,
        boldTypeface,
        if (context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) 450f else 690f
    )
    lineText(
        "@${profile.username}",
        245f,
        326f,
        31f,
        muted,
        normalTypeface,
        if (context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) 450f else 690f
    )
    lineText(periodLabel.uppercase(Locale.getDefault()), 735f, 256f, 24f, accent, boldTypeface, 235f)
    lineText(modeLabel.uppercase(Locale.getDefault()), 735f, 305f, 22f, foreground, boldTypeface, 235f)
}

private fun WrapperCardCanvas.drawPage(page: WrapperSharePage) {
    when (page) {
        WrapperSharePage.OVERVIEW -> drawOverviewPage()
        WrapperSharePage.SONGS -> drawSongsPage()
        WrapperSharePage.ALBUMS -> drawAlbumsPage()
        WrapperSharePage.VIDEOS -> drawVideosPage()
    }
}

private fun WrapperCardCanvas.drawFooter(appName: String) {
    lineText(
        context.getString(R.string.wrapper_made_with, appName),
        75f,
        1865f,
        22f,
        muted,
        normalTypeface
    )
}

private fun createWrapperSharePage(
    context: Context,
    profile: LocalProfile,
    appIdentity: WrapperAppIdentity,
    snapshot: WrapperSnapshot,
    mode: WrapperMode,
    period: WrapperPeriod,
    style: WrapperStyle,
    font: WrapperFont,
    layout: WrapperLayout,
    artwork: Map<String, Bitmap>,
    page: WrapperSharePage,
    pageNumber: Int,
    pageCount: Int,
    exportId: Long
): File {
    val width = 1080
    val height = 1920
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    var exportFile: File? = null
    var completed = false
    try {
        val canvas = Canvas(bitmap)
        val textTypeface = ResourcesCompat.getFont(context, font.resourceId) ?: Typeface.DEFAULT
        val boldTypeface = Typeface.create(textTypeface, Typeface.BOLD)
        val normalTypeface = Typeface.create(textTypeface, Typeface.NORMAL)
        val foreground = style.foreground.toArgb()
        val muted = style.foreground.copy(alpha = 0.76f).toArgb()
        val accent = style.accent.toArgb()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        drawWrapperShareBackground(canvas, paint, style, width, height)
        val drawing = WrapperCardCanvas(
            context = context,
            profile = profile,
            snapshot = snapshot,
            mode = mode,
            style = style,
            artwork = artwork,
            canvas = canvas,
            paint = paint,
            foreground = foreground,
            muted = muted,
            accent = accent,
            normalTypeface = normalTypeface,
            boldTypeface = boldTypeface
        )
        drawing.drawHeader(appIdentity, pageNumber, pageCount)
        drawing.drawProfileDetails(period)
        drawing.drawPage(page)
        drawing.drawFooter(appIdentity.name)

        val file = File(
            context.cacheDir,
            "wrapper_exports/aemusic-wrapper-$exportId-${page.name.lowercase(Locale.ROOT)}.png"
        )
        exportFile = file
        FileOutputStream(file).use { output ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw IOException("Could not encode Wrapper image.")
            }
        }
        completed = true
        return file
    } finally {
        if (!completed) exportFile?.delete()
        if (!bitmap.isRecycled) bitmap.recycle()
    }
}

private fun drawWrapperShareBackground(
    canvas: Canvas,
    paint: Paint,
    style: WrapperStyle,
    width: Int,
    height: Int
) {
    paint.shader = LinearGradient(
        0f,
        0f,
        width.toFloat(),
        height.toFloat(),
        style.start.toArgb(),
        style.end.toArgb(),
        Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    paint.shader = null
    paint.color = style.accent.copy(alpha = 0.08f).toArgb()
    canvas.drawCircle(1000f, 180f, 390f, paint)
    canvas.drawCircle(40f, 1650f, 300f, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 3f
    paint.color = style.accent.copy(alpha = 0.28f).toArgb()
    canvas.drawCircle(950f, 340f, 270f, paint)
    paint.style = Paint.Style.FILL
}
