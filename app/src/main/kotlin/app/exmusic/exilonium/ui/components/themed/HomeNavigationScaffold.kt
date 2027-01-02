package app.exmusic.exilonium.ui.components.themed

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.exilonium.LocalPlayerAwareWindowInsets
import app.exmusic.exilonium.R
import app.exmusic.exilonium.preferences.UIStatePreferences
import app.exmusic.exilonium.profile.LocalProfileStore
import app.exmusic.exilonium.ui.components.screenBackground
import app.exmusic.exilonium.utils.color
import app.exmusic.exilonium.utils.semiBold
import java.io.File
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/**
 * Persistent application navigation shell.
 * Compact windows use a modal hamburger drawer; expanded windows use a horizontal navigation row.
 * The hosted route content changes independently, so navigation stays mounted across screen transitions.
 */
@Composable
fun HomeNavigationScaffold(
    tabIndex: Int,
    onTabChange: (Int) -> Unit,
    tabColumnContent: TabsBuilder.() -> Unit,
    onSettingsClick: () -> Unit,
    onProfileClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val (palette, typography) = LocalAppearance.current
    val tabs = TabsBuilder.rememberTabs(tabColumnContent)
    val context = LocalContext.current
    val windowInsets = LocalPlayerAwareWindowInsets.current
    val safeInsets = windowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        .asPaddingValues()
    val contentInsets = windowInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    val hiddenTabs by UIStatePreferences.mutableTabStateOf("home")
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val layoutDirection = LocalLayoutDirection.current
    val maxDrawerWidthPx = with(LocalDensity.current) { DrawerDefaults.MaximumDrawerWidth.toPx() }
    val isExpanded = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 840
    LaunchedEffect(context) {
        LocalProfileStore.load(context)
    }

    // Keep the route host mounted when the same shell changes between compact and expanded layouts.
    val movableNavigationContent = remember(content) {
        movableContentOf(content)
    }

    val horizontalNavState = rememberLazyListState()
    val visibleTabIndices = remember(tabs, hiddenTabs) {
        tabs.indices.filter { it == 0 || tabs[it].key !in hiddenTabs }
    }

    LaunchedEffect(isExpanded, tabIndex, visibleTabIndices, horizontalNavState) {
        if (isExpanded) {
            val selectedPosition = visibleTabIndices.indexOf(tabIndex)
            if (selectedPosition >= 0) horizontalNavState.animateScrollToItem(selectedPosition)
        }
    }

    if (isExpanded) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(palette.screenBackground)
                .padding(safeInsets)
        ) {
            // Keep the tab strip scrollable on wide screens.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                LazyRow(
                    state = horizontalNavState,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    itemsIndexed(visibleTabIndices, key = { _, index -> tabs[index].key }) { _, index ->
                        val tab = tabs[index]
                        FilterChip(
                            selected = index == tabIndex,
                            onClick = { onTabChange(index) },
                            label = { BasicText(tab.title(), style = typography.s.semiBold.color(palette.text)) },
                            leadingIcon = {
                                androidx.compose.foundation.Image(
                                    painter = painterResource(tab.icon),
                                    contentDescription = null,
                                    colorFilter = ColorFilter.tint(
                                        if (index == tabIndex) palette.accent else when (index % 3) {
                                            0 -> palette.blue
                                            1 -> palette.red
                                            else -> palette.textSecondary
                                        }
                                    ),
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            shape = RoundedCornerShape(14.dp)
                        )
                    }
                }
                HeaderIconButton(
                    onClick = onSettingsClick,
                    icon = R.drawable.settings,
                    color = palette.text,
                    modifier = Modifier.size(40.dp)
                )
                NavigationProfileButton(onClick = onProfileClick)
            }
            androidx.compose.runtime.CompositionLocalProvider(
                LocalPlayerAwareWindowInsets provides contentInsets
            ) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    movableNavigationContent()
                }
            }
        }
    } else {
        ModalNavigationDrawer(
            drawerState = drawerState,
            // Handle outside taps while swipe gestures are disabled.
            modifier = modifier.pointerInput(drawerState, layoutDirection, maxDrawerWidthPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial
                    )
                    val sheetWidth = maxDrawerWidthPx.coerceAtMost(size.width.toFloat())
                    val rawOffset = drawerState.currentOffset
                    val offset = if (rawOffset.isNaN()) -sheetWidth else rawOffset.coerceIn(-sheetWidth, 0f)
                    val outside = when (layoutDirection) {
                        LayoutDirection.Ltr -> down.position.x > sheetWidth + offset
                        LayoutDirection.Rtl -> down.position.x < size.width - sheetWidth - offset
                    }
                    val drawerIsModal =
                        drawerState.currentValue == DrawerValue.Open ||
                            drawerState.targetValue == DrawerValue.Open
                    if (outside && drawerIsModal) down.consume()
                    var moved = false
                    var tracking = true
                    while (tracking) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null) {
                            tracking = false
                        } else {
                            if (outside && drawerIsModal) change.consume()
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            if (dx * dx + dy * dy > viewConfiguration.touchSlop * viewConfiguration.touchSlop) {
                                moved = true
                            }
                            tracking = change.pressed
                        }
                    }
                    if (!moved && outside && drawerIsModal && drawerState.targetValue == DrawerValue.Open) {
                        scope.launch { drawerState.close() }
                    }
                }
            },
            gesturesEnabled = false,
            drawerContent = {
                ModalDrawerSheet(
                    windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
                    drawerContainerColor = palette.background1,
                    drawerShape = RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(top = safeInsets.calculateTopPadding(), bottom = 14.dp)
                            .padding(horizontal = 12.dp)
                    ) {
                        NavigationBrandHeader(
                            onClick = {
                                onProfileClick()
                                scope.launch { drawerState.close() }
                            }
                        )
                        HorizontalDivider(
                            color = palette.textDisabled.copy(alpha = 0.18f),
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                        NavigationDrawerItem(
                            label = {
                                BasicText(
                                    stringResource(R.string.settings_menu),
                                    style = typography.s.semiBold.color(palette.text)
                                )
                            },
                            selected = false,
                            onClick = {
                                onSettingsClick()
                                scope.launch { drawerState.close() }
                            },
                            icon = {
                                androidx.compose.foundation.Image(
                                    painter = painterResource(R.drawable.settings),
                                    contentDescription = null,
                                    colorFilter = ColorFilter.tint(palette.accent),
                                    modifier = Modifier.size(21.dp)
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(15.dp)
                        )
                        HorizontalDivider(
                            color = palette.textDisabled.copy(alpha = 0.18f),
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            itemsIndexed(tabs, key = { _, tab -> tab.key }) { index, tab ->
                                if (index == 0 || tab.key !in hiddenTabs) {
                                    NavigationDrawerItem(
                                        label = { BasicText(tab.title(), style = typography.s.semiBold.color(palette.text)) },
                                        selected = index == tabIndex,
                                        onClick = {
                                            onTabChange(index)
                                            scope.launch { drawerState.close() }
                                        },
                                        icon = {
                                            androidx.compose.foundation.Image(
                                                painter = painterResource(tab.icon),
                                                contentDescription = null,
                                                colorFilter = ColorFilter.tint(
                                                    if (index == tabIndex) palette.accent else when (index % 3) {
                                                        0 -> palette.blue
                                                        1 -> palette.red
                                                        else -> palette.textSecondary
                                                    }
                                                ),
                                                modifier = Modifier.size(21.dp)
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(15.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.screenBackground)
                    .padding(safeInsets)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(72.dp)
                        .padding(start = 14.dp, end = 14.dp, top = 8.dp)
                ) {
                    AnimatedHamburgerButton(
                        expanded = drawerState.targetValue == DrawerValue.Open,
                        onClick = {
                            scope.launch {
                                if (drawerState.targetValue == DrawerValue.Open) drawerState.close()
                                else drawerState.open()
                            }
                        }
                    )
                    Spacer(Modifier.width(13.dp))
                    BasicText("eXMusic", style = typography.l.semiBold, maxLines = 1)
                    Spacer(Modifier.weight(1f))
                }
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalPlayerAwareWindowInsets provides contentInsets
                ) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        movableNavigationContent()
                    }
                }
            }
        }
    }
}

@Composable
private fun NavigationBrandHeader(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val (palette, typography) = LocalAppearance.current
    val profile = LocalProfileStore.currentProfile
    val avatar = profile.avatarPath.takeIf { it.isNotBlank() }?.let(::File)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(palette.accent.copy(alpha = 0.16f))
        ) {
            if (avatar?.exists() == true) {
                AsyncImage(
                    model = avatar,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                BasicText(
                    text = profile.displayName.firstOrNull()?.uppercase() ?: "eX",
                    style = typography.m.semiBold.color(palette.accent)
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(
                text = profile.displayName.ifBlank { stringResource(R.string.profile) },
                style = typography.m.semiBold,
                maxLines = 1
            )
            BasicText(
                text = profile.username.takeIf { it.isNotBlank() }?.let { "@$it" }
                    ?: stringResource(R.string.local_profile_label),
                style = typography.xs.color(palette.textSecondary),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun NavigationProfileButton(onClick: () -> Unit) {
    val (palette, typography) = LocalAppearance.current
    val profile = LocalProfileStore.currentProfile
    val profileDescription = stringResource(R.string.profile)
    val avatar = profile.avatarPath.takeIf { it.isNotBlank() }?.let(::File)
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(46.dp)
            .semantics { contentDescription = profileDescription }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(palette.accent.copy(alpha = 0.16f))
        ) {
            if (avatar?.exists() == true) {
                AsyncImage(
                    model = avatar,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                BasicText(
                    text = profile.displayName.firstOrNull()?.uppercase() ?: "eX",
                    style = typography.s.semiBold.color(palette.accent)
                )
            }
        }
    }
}

@Composable
private fun AnimatedHamburgerButton(
    expanded: Boolean,
    onClick: () -> Unit
) {
    val (palette) = LocalAppearance.current
    val description = stringResource(if (expanded) R.string.close_navigation else R.string.open_navigation)
    val progress by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = tween(durationMillis = 190),
        label = "hamburger_to_close"
    )
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(palette.background1)
            .semantics { contentDescription = description }
    ) {
        Canvas(modifier = Modifier.size(21.dp)) {
            val stroke = 2.dp.toPx()
            val startX = size.width * 0.12f
            val endX = size.width * 0.88f
            val centerX = (startX + endX) / 2f
            val centerY = size.height / 2f
            val gap = size.height * 0.27f

            val radians = Math.toRadians(90.0 * progress)
            val sinRotation = kotlin.math.sin(radians).toFloat()
            val cosRotation = kotlin.math.cos(radians).toFloat()
            val halfLength = (endX - startX) / 2f
            listOf(-gap, 0f, gap).forEach { verticalOffset ->
                // Rotate the three bars into vertical strokes when the drawer opens.
                val barCenter = Offset(
                    centerX - verticalOffset * sinRotation,
                    centerY + verticalOffset * cosRotation
                )
                val dx = halfLength * cosRotation
                val dy = halfLength * sinRotation
                drawLine(
                    color = palette.text,
                    start = Offset(barCenter.x - dx, barCenter.y - dy),
                    end = Offset(barCenter.x + dx, barCenter.y + dy),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
