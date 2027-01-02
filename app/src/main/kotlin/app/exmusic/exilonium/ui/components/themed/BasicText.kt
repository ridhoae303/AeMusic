package app.exmusic.exilonium.ui.components.themed

import androidx.compose.foundation.text.BasicText as FoundationBasicText
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow

/**
 * App-wide BasicText wrapper.
 *
 * Foundation BasicText defaults to TextStyle.Default, which does not inherit
 * MaterialTheme typography. This wrapper always supplies the currently selected
 * eXMusic font family while preserving each call site's size, weight, color,
 * alignment, line height and other style attributes.
 */
@Composable
fun BasicText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1
) {
    val selectedFontFamily = MaterialTheme.typography.bodyLarge.fontFamily
    // Foundation BasicText does not inherit Material's content color automatically. Apply it
    // only when the caller has not chosen a specific color, so text remains legible on themed
    // surfaces, chips, drawers, and other controls in both light and dark appearances.
    val effectiveStyle = style.copy(
        fontFamily = selectedFontFamily,
        color = if (style.color == Color.Unspecified) LocalContentColor.current else style.color
    )

    FoundationBasicText(
        text = text,
        modifier = modifier,
        style = effectiveStyle,
        onTextLayout = onTextLayout,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines
    )
}
