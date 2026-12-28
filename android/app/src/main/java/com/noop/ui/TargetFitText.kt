package com.noop.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.isSpecified

/**
 * Fork-only (Target): text that is never cut off with "…". It stays on one line and shrinks in small steps
 * until it fits; at [minScale] it wraps instead. Used wherever Today's narrow tiles and header used to
 * shorten a word ("Health Conn…", "Racquetb…", "Monday, 28 Dec…").
 */
@Composable
fun TargetFitText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, minScale: Float = 0.72f) {
    var scale by remember(text, style) { mutableStateOf(1f) }
    var wrap by remember(text, style) { mutableStateOf(false) }
    Text(
        text = text,
        color = color,
        style = style.copy(
            fontSize = style.fontSize * scale,
            letterSpacing = if (style.letterSpacing.isSpecified) style.letterSpacing * scale else style.letterSpacing,
        ),
        maxLines = if (wrap) Int.MAX_VALUE else 1,
        softWrap = wrap,
        overflow = TextOverflow.Clip,
        modifier = modifier,
        onTextLayout = { r ->
            if (!wrap && r.didOverflowWidth) {
                if (scale > minScale) scale = maxOf(minScale, scale - 0.05f) else wrap = true
            }
        },
    )
}
