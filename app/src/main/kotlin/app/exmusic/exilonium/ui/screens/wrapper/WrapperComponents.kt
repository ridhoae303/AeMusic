package app.exmusic.exilonium.ui.screens.wrapper

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.exilonium.models.WrapperActivityStat
import app.exmusic.exilonium.models.WrapperAlbumStat
import app.exmusic.exilonium.models.WrapperCreatorStat
import app.exmusic.exilonium.models.WrapperMediaStat
import app.exmusic.exilonium.wrapper.WrapperSnapshot
import app.exmusic.exilonium.models.WrapperSummary
import app.exmusic.exilonium.profile.LocalProfile
import app.exmusic.exilonium.R
import coil3.compose.AsyncImage
import java.io.File
import java.util.Locale
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

@Composable
internal fun WrapperAccessCard(signedIn: Boolean, onOpenProfile: () -> Unit) {
    val (colorPalette) = LocalAppearance.current
    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = colorPalette.background2),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(
                    if (signedIn) {
                        R.string.wrapper_complete_profile_title
                    } else {
                        R.string.wrapper_sign_in_title
                    }
                ),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = colorPalette.text
            )
            Text(
                stringResource(if (signedIn) R.string.wrapper_complete_profile_body else R.string.wrapper_sign_in_body),
                style = MaterialTheme.typography.bodyMedium,
                color = colorPalette.textSecondary
            )
            Button(onClick = onOpenProfile, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.wrapper_open_profile))
            }
        }
    }
}

@Composable
internal fun WrapperModeSelector(mode: WrapperMode, onSelect: (WrapperMode) -> Unit) {
    val (colorPalette) = LocalAppearance.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.wrapper_mode_label), fontWeight = FontWeight.SemiBold, color = colorPalette.text)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            FilterChip(
                mode == WrapperMode.SONGS,
                { onSelect(WrapperMode.SONGS) },
                label = { Text(stringResource(R.string.wrapper_mode_songs)) }
            )
            FilterChip(
                mode == WrapperMode.VIDEOS,
                { onSelect(WrapperMode.VIDEOS) },
                label = { Text(stringResource(R.string.wrapper_mode_videos)) }
            )
            FilterChip(
                mode == WrapperMode.MIXED,
                { onSelect(WrapperMode.MIXED) },
                label = { Text(stringResource(R.string.wrapper_mode_mixed)) }
            )
        }
    }
}

@Composable
internal fun WrapperPeriodSelector(period: WrapperPeriod, onSelect: (WrapperPeriod) -> Unit) {
    val (colorPalette) = LocalAppearance.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.wrapper_range_label), fontWeight = FontWeight.SemiBold, color = colorPalette.text)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            FilterChip(
                period == WrapperPeriod.ALL_TIME,
                { onSelect(WrapperPeriod.ALL_TIME) },
                label = { Text(stringResource(R.string.wrapper_range_all)) }
            )
            FilterChip(
                period == WrapperPeriod.LAST_30_DAYS,
                { onSelect(WrapperPeriod.LAST_30_DAYS) },
                label = { Text(stringResource(R.string.wrapper_range_30)) }
            )
            FilterChip(
                period == WrapperPeriod.LAST_90_DAYS,
                { onSelect(WrapperPeriod.LAST_90_DAYS) },
                label = { Text(stringResource(R.string.wrapper_range_90)) }
            )
            FilterChip(
                period == WrapperPeriod.THIS_YEAR,
                { onSelect(WrapperPeriod.THIS_YEAR) },
                label = { Text(stringResource(R.string.wrapper_range_year)) }
            )
        }
    }
}

@Composable
internal fun WrapperDesigner(
    profile: LocalProfile,
    appIdentity: WrapperAppIdentity,
    mode: WrapperMode,
    period: WrapperPeriod,
    snapshot: WrapperSnapshot,
    style: WrapperStyle,
    font: WrapperFont,
    layout: WrapperLayout,
    isSharing: Boolean,
    onShare: () -> Unit,
    onDownload: () -> Unit,
    onStyleChange: (WrapperStyle) -> Unit,
    onFontChange: (WrapperFont) -> Unit,
    onLayoutChange: (WrapperLayout) -> Unit,
    onShuffle: () -> Unit
) {
    val (colorPalette) = LocalAppearance.current
    val summary = when (mode) {
        WrapperMode.SONGS -> snapshot.songs
        WrapperMode.VIDEOS -> snapshot.videos
        WrapperMode.MIXED -> snapshot.overall
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.wrapper_design_title), fontWeight = FontWeight.Bold, color = colorPalette.text)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                WrapperStyle.entries.forEach { option ->
                    FilterChip(
                        selected = option == style,
                        onClick = { onStyleChange(option) },
                        label = { Text(option.label) },
                        leadingIcon = {
                            Box(
                                Modifier.size(15.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(option.start, option.end)))
                            )
                        }
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.wrapper_font_title), fontWeight = FontWeight.Bold, color = colorPalette.text)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                WrapperFont.entries.forEach { option ->
                    FilterChip(
                        option == font,
                        { onFontChange(option) },
                        label = { Text(option.label, fontFamily = option.family) }
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.wrapper_layout_title), fontWeight = FontWeight.Bold, color = colorPalette.text)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                WrapperLayout.entries.forEach { option ->
                    FilterChip(option == layout, { onLayoutChange(option) }, label = { Text(stringResource(option.labelRes)) })
                }
            }
        }
        Button(
            onClick = onShuffle,
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.wrapper_shuffle_design)) }

        WrapperHeroCard(profile, appIdentity, summary, mode, period, style, font, layout)

        val firstPlayed = when (mode) {
            WrapperMode.SONGS -> snapshot.firstPlayedSong
            WrapperMode.VIDEOS -> snapshot.firstPlayedVideo
            WrapperMode.MIXED -> snapshot.firstPlayedMedia
        }
        val mostActiveMonth = when (mode) {
            WrapperMode.SONGS -> snapshot.songsMostActiveMonth
            WrapperMode.VIDEOS -> snapshot.videosMostActiveMonth
            WrapperMode.MIXED -> snapshot.mostActiveMonth
        }
        WrapperHighlightsSection(firstPlayed, mostActiveMonth, mode, style, font)

        if (mode != WrapperMode.VIDEOS) {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                WrapperMediaSection(
                    stringResource(R.string.wrapper_top_songs),
                    stringResource(R.string.wrapper_rank_by_plays),
                    snapshot.topSongs.toImmutableList(),
                    style,
                    font,
                    modifier = Modifier.fillMaxWidth()
                )
                WrapperCreatorSection(
                    stringResource(R.string.wrapper_top_artists),
                    snapshot.topArtists.toImmutableList(),
                    style,
                    font,
                    modifier = Modifier.fillMaxWidth()
                )
                WrapperAlbumSection(
                    stringResource(R.string.wrapper_top_albums),
                    snapshot.topAlbums.toImmutableList(),
                    style,
                    font,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        if (mode != WrapperMode.SONGS) {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                WrapperMediaSection(
                    stringResource(R.string.wrapper_top_videos),
                    stringResource(R.string.wrapper_rank_by_plays),
                    snapshot.topVideos.toImmutableList(),
                    style,
                    font,
                    modifier = Modifier.fillMaxWidth()
                )
                WrapperCreatorSection(
                    stringResource(R.string.wrapper_top_channels),
                    snapshot.topChannels.toImmutableList(),
                    style,
                    font,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Text(
            stringResource(R.string.wrapper_genre_note),
            style = MaterialTheme.typography.bodySmall,
            color = LocalAppearance.current.colorPalette.textSecondary
        )
        Text(
            stringResource(R.string.wrapper_legacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = LocalAppearance.current.colorPalette.textSecondary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onDownload,
                enabled = !isSharing,
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.wrapper_download_png), fontWeight = FontWeight.Bold) }
            Button(
                onClick = onShare,
                enabled = !isSharing,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    stringResource(if (isSharing) R.string.wrapper_sharing else R.string.wrapper_share_card),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun WrapperHeroCard(
    profile: LocalProfile,
    appIdentity: WrapperAppIdentity,
    summary: WrapperSummary,
    mode: WrapperMode,
    period: WrapperPeriod,
    style: WrapperStyle,
    font: WrapperFont,
    layout: WrapperLayout
) {
    val avatarFile = remember(profile.avatarPath) { profile.avatarPath.takeIf(String::isNotBlank)?.let(::File) }
    val periodLabel = when (period) {
        WrapperPeriod.ALL_TIME -> stringResource(R.string.wrapper_range_all).uppercase()
        WrapperPeriod.LAST_30_DAYS -> stringResource(R.string.wrapper_range_30).uppercase()
        WrapperPeriod.LAST_90_DAYS -> stringResource(R.string.wrapper_range_90).uppercase()
        WrapperPeriod.THIS_YEAR -> stringResource(R.string.wrapper_range_year).uppercase()
    }
    val modeLabel = when (mode) {
        WrapperMode.SONGS -> stringResource(R.string.wrapper_mode_songs)
        WrapperMode.VIDEOS -> stringResource(R.string.wrapper_mode_videos)
        WrapperMode.MIXED -> stringResource(R.string.wrapper_mode_mixed)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(when (layout) {
                WrapperLayout.MINIMAL, WrapperLayout.MAGAZINE -> RoundedCornerShape(10.dp)
                WrapperLayout.RETRO -> RoundedCornerShape(4.dp)
                else -> RoundedCornerShape(30.dp)
            })
            .background(Brush.linearGradient(listOf(style.start, style.end)))
            .padding(if (layout == WrapperLayout.MINIMAL) 18.dp else 22.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(17.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (appIdentity.icon != null) {
                    AsyncImage(
                        model = appIdentity.icon,
                        contentDescription = null,
                        modifier = Modifier.size(27.dp).clip(RoundedCornerShape(10.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(Modifier.size(27.dp).clip(RoundedCornerShape(10.dp)).background(style.accent))
                }
                Spacer(Modifier.width(9.dp))
                Text(
                    appIdentity.name,
                    color = style.foreground,
                    fontFamily = font.family,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(Modifier.weight(1f))
                Text(
                    periodLabel,
                    color = style.foreground.copy(alpha = 0.78f),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                stringResource(layout.labelRes).uppercase(Locale.getDefault()),
                color = style.accent,
                fontFamily = font.family,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelSmall
            )
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                Text(
                    stringResource(R.string.wrapper_your_year),
                    color = style.foreground,
                    fontFamily = font.family,
                    fontWeight = FontWeight.Black,
                    fontSize = 39.sp,
                    lineHeight = 42.sp
                )
                Text(
                    stringResource(R.string.wrapper_in_sound),
                    color = style.accent,
                    fontFamily = font.family,
                    fontWeight = FontWeight.Black,
                    fontSize = 39.sp,
                    lineHeight = 42.sp
                )
                Text(
                    modeLabel.uppercase(),
                    color = style.foreground.copy(alpha = 0.82f),
                    fontFamily = font.family,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (avatarFile?.isFile == true) {
                    AsyncImage(
                        model = avatarFile,
                        contentDescription = stringResource(R.string.profile_photo),
                        modifier = Modifier.size(54.dp).clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        Modifier.size(54.dp).clip(CircleShape).background(style.accent),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            profile.displayName.take(1).uppercase(),
                            color = style.start,
                            fontFamily = font.family,
                            fontWeight = FontWeight.Black,
                            fontSize = 22.sp
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        profile.displayName,
                        color = style.foreground,
                        fontFamily = font.family,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "@${profile.username}",
                        color = style.foreground.copy(alpha = 0.76f),
                        fontFamily = font.family,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                WrapperHeroMetric(
                    label = stringResource(R.string.wrapper_total_time),
                    value = formatPlayTime(summary.totalPlayTimeMs),
                    style = style,
                    font = font,
                    modifier = Modifier.weight(1f)
                )
                WrapperHeroMetric(
                    label = stringResource(R.string.wrapper_total_plays),
                    value = formatCount(summary.totalPlays),
                    style = style,
                    font = font,
                    modifier = Modifier.weight(1f)
                )
                WrapperHeroMetric(
                    label = stringResource(R.string.wrapper_active_days),
                    value = formatCount(summary.activeDays),
                    style = style,
                    font = font,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                stringResource(R.string.wrapper_made_with, appIdentity.name),
                color = style.foreground.copy(alpha = 0.68f),
                fontFamily = font.family,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun WrapperHeroMetric(
    label: String,
    value: String,
    style: WrapperStyle,
    font: WrapperFont,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(15.dp))
            .background(style.foreground.copy(alpha = 0.11f))
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            value,
            color = style.accent,
            fontFamily = font.family,
            fontWeight = FontWeight.Bold,
            fontSize = 19.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            label,
            color = style.foreground.copy(alpha = 0.78f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2
        )
    }
}

@Composable
private fun WrapperHighlightsSection(
    firstPlayed: WrapperMediaStat?,
    mostActiveMonth: WrapperActivityStat?,
    mode: WrapperMode,
    style: WrapperStyle,
    font: WrapperFont
) {
    if (firstPlayed == null && mostActiveMonth == null) return
    WrapperSectionCard(
        stringResource(R.string.wrapper_activity_highlights),
        stringResource(R.string.wrapper_rank_by_plays),
        style,
        font
    ) {
        firstPlayed?.let { item ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!item.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = null,
                        modifier = Modifier.size(58.dp).clip(RoundedCornerShape(13.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(Modifier.size(58.dp).clip(RoundedCornerShape(13.dp)).background(style.end))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        stringResource(
                            when (mode) {
                                WrapperMode.SONGS -> R.string.wrapper_first_song
                                WrapperMode.VIDEOS -> R.string.wrapper_first_video
                                WrapperMode.MIXED -> R.string.wrapper_first_played
                            }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = style.accent.copy(alpha = 0.9f)
                    )
                    Text(
                        item.title,
                        fontFamily = font.family,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        item.creator.orEmpty(),
                        fontFamily = font.family,
                        style = MaterialTheme.typography.bodySmall,
                        color = style.foreground.copy(alpha = 0.76f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        mostActiveMonth?.let { month ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    stringResource(R.string.wrapper_most_active_month),
                    style = MaterialTheme.typography.labelSmall,
                    color = style.accent.copy(alpha = 0.9f)
                )
                Text(
                    formatMonth(month.period),
                    fontFamily = font.family,
                    fontWeight = FontWeight.Black,
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    "${formatCount(month.playCount)} ${stringResource(R.string.wrapper_plays_short)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = style.foreground.copy(alpha = 0.76f)
                )
            }
        }
    }
}

@Composable
private fun WrapperMediaSection(
    title: String,
    subtitle: String,
    items: ImmutableList<WrapperMediaStat>,
    style: WrapperStyle,
    font: WrapperFont,
    modifier: Modifier = Modifier
) {
    WrapperSectionCard(title, subtitle, style, font, modifier) {
        if (items.isEmpty()) {
            Text(
                stringResource(R.string.wrapper_empty_top),
                fontFamily = font.family,
                color = style.foreground.copy(alpha = 0.76f)
            )
        } else {
            items.forEachIndexed { index, item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        (index + 1).toString().padStart(2, '0'),
                        color = style.accent,
                        fontFamily = font.family,
                        fontWeight = FontWeight.Black,
                        fontSize = 21.sp
                    )
                    if (!item.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = item.thumbnailUrl,
                            contentDescription = null,
                            modifier = Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)).background(style.end))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            item.title,
                            fontFamily = font.family,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = style.foreground
                        )
                        Text(
                            item.creator.orEmpty().ifBlank { stringResource(R.string.wrapper_unknown_creator) },
                            fontFamily = font.family,
                            style = MaterialTheme.typography.bodySmall,
                            color = style.foreground.copy(alpha = 0.76f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(formatCount(item.playCount), fontFamily = font.family, fontWeight = FontWeight.Bold, color = style.foreground)
                        Text(
                            stringResource(R.string.wrapper_plays_short),
                            style = MaterialTheme.typography.labelSmall,
                            color = style.foreground.copy(alpha = 0.76f)
                        )
                    }
                }
                if (index < items.lastIndex) Spacer(Modifier.height(3.dp))
            }
        }
    }
}

@Composable
private fun WrapperCreatorSection(
    title: String,
    items: ImmutableList<WrapperCreatorStat>,
    style: WrapperStyle,
    font: WrapperFont,
    modifier: Modifier = Modifier
) {
    WrapperSectionCard(title, stringResource(R.string.wrapper_rank_by_plays), style, font, modifier) {
        if (items.isEmpty()) {
            Text(
                stringResource(R.string.wrapper_empty_top),
                fontFamily = font.family,
                color = style.foreground.copy(alpha = 0.76f)
            )
        } else {
            items.forEachIndexed { index, item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        (index + 1).toString().padStart(2, '0'),
                        color = style.accent,
                        fontFamily = font.family,
                        fontWeight = FontWeight.Black,
                        fontSize = 21.sp
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.name,
                            fontFamily = font.family,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = style.foreground
                        )
                        Text(
                            formatPlayTime(item.playTimeMs),
                            fontFamily = font.family,
                            color = style.foreground.copy(alpha = 0.76f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        "${formatCount(item.playCount)} ${stringResource(R.string.wrapper_plays_short)}",
                        fontFamily = font.family,
                        fontWeight = FontWeight.Bold,
                        color = style.foreground
                    )
                }
            }
        }
    }
}

@Composable
private fun WrapperAlbumSection(
    title: String,
    items: ImmutableList<WrapperAlbumStat>,
    style: WrapperStyle,
    font: WrapperFont,
    modifier: Modifier = Modifier
) {
    WrapperSectionCard(title, stringResource(R.string.wrapper_rank_by_plays), style, font, modifier) {
        if (items.isEmpty()) {
            Text(
                stringResource(R.string.wrapper_empty_top),
                fontFamily = font.family,
                color = style.foreground.copy(alpha = 0.76f)
            )
        } else {
            items.forEachIndexed { index, item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        (index + 1).toString().padStart(2, '0'),
                        color = style.accent,
                        fontFamily = font.family,
                        fontWeight = FontWeight.Black,
                        fontSize = 21.sp
                    )
                    if (!item.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = item.thumbnailUrl,
                            contentDescription = null,
                            modifier = Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)).background(style.end))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.title,
                            fontFamily = font.family,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = style.foreground
                        )
                        Text(
                            item.creator.orEmpty(),
                            fontFamily = font.family,
                            style = MaterialTheme.typography.bodySmall,
                            color = style.foreground.copy(alpha = 0.76f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        "${formatCount(item.playCount)} ${stringResource(R.string.wrapper_plays_short)}",
                        fontFamily = font.family,
                        fontWeight = FontWeight.Bold,
                        color = style.foreground
                    )
                }
            }
        }
    }
}

@Composable
private fun WrapperSectionCard(
    title: String,
    subtitle: String,
    style: WrapperStyle,
    font: WrapperFont,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = style.foreground),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .background(Brush.linearGradient(listOf(style.start, style.end)))
                .padding(17.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    title,
                    fontFamily = font.family,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleLarge,
                    color = style.foreground
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = style.accent.copy(alpha = 0.96f)
                )
            }
            content()
        }
    }
}

