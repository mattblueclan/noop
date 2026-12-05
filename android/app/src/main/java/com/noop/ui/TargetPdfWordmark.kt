package com.noop.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface

/**
 * Fork-only (Target): the TARGET wordmark for android.graphics surfaces such as the PDF trends report,
 * matching [TargetWordmark] in Compose: "T", the archer's arrowhead in place of the "A", then "RGET".
 * [y] is the text baseline and [letterSpacing] is in em, as Paint takes it.
 */
fun drawTargetWordmark(canvas: Canvas, x: Float, y: Float, size: Float, tf: Typeface, color: Int, letterSpacing: Float = 0f) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = tf; textSize = size; this.color = color; this.letterSpacing = letterSpacing
    }
    canvas.drawText("T", x, y, paint)
    var cx = x + paint.measureText("T")
    // Cap height from the font itself, so the arrowhead lines up with the letters beside it.
    val bounds = android.graphics.Rect().also { paint.getTextBounds("T", 0, 1, it) }
    val cap = bounds.height().toFloat()
    val w = cap * 0.92f
    val gap = size * 0.03f
    val s = cap / 70f
    val left = cx + gap
    val path = Path().apply {
        moveTo(left + 35f * s, y - cap)
        lineTo(left + 68f * s, y)
        lineTo(left + 35f * s, y - cap + 52f * s)
        lineTo(left + 2f * s, y)
        close()
    }
    canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL })
    cx = left + w + gap + size * letterSpacing
    canvas.drawText("RGET", cx, y, paint)
}
