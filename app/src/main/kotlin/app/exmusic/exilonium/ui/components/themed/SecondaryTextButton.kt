package app.exmusic.exilonium.ui.components.themed

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.core.ui.utils.roundedShape
import app.exmusic.exilonium.utils.center
import app.exmusic.exilonium.utils.color
import app.exmusic.exilonium.utils.medium
import app.exmusic.exilonium.utils.performTickHaptic
import app.exmusic.exilonium.utils.rememberHapticFeedback

@Composable
fun SecondaryTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    alternative: Boolean = false
) {
    val (colorPalette, typography) = LocalAppearance.current
    val haptic = rememberHapticFeedback()

    BasicText(
        text = text,
        style = typography.xxs.medium.center.color(
            if (enabled) colorPalette.accent else colorPalette.textDisabled
        ),
        maxLines = 1,
        modifier = modifier
            .clip(14.dp.roundedShape)
            .background(if (alternative) colorPalette.background0 else colorPalette.background2)
            .clickable(enabled = enabled) {
                haptic.performTickHaptic()
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 10.dp)
    )
}
