package app.exmusic.exilonium.ui.components.themed

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.core.ui.utils.roundedShape
import app.exmusic.exilonium.utils.performConfirmHaptic
import app.exmusic.exilonium.utils.rememberHapticFeedback

@Composable
fun PrimaryButton(
    onClick: () -> Unit,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val (colorPalette) = LocalAppearance.current
    val haptic = rememberHapticFeedback()

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(52.dp)
            .clip(18.dp.roundedShape)
            .background(colorPalette.background2)
            .clickable(enabled = enabled) {
                haptic.performConfirmHaptic()
                onClick()
            }
    ) {
        Image(
            painter = painterResource(icon),
            contentDescription = null,
            colorFilter = ColorFilter.tint(
                if (enabled) colorPalette.text else colorPalette.textDisabled
            ),
            modifier = Modifier.size(20.dp)
        )
    }
}
