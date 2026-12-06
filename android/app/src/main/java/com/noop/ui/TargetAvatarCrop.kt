package com.noop.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** Off switch for the move-and-scale step (false = upstream's pick-and-save straight away). */
const val TARGET_AVATAR_CROP = true

/**
 * Fork (Target): adjust a picked profile photo before it is saved. The photo fills a circle; drag moves
 * it in any direction and pinch zooms (1× to 5×, about the pinch point). "Use photo" crops the square
 * behind the circle and hands it to upstream's [ProfileAvatarStore] through a temporary file, so the
 * stored avatar (256 px JPEG, `avatar.jpg`) is exactly what upstream would store; no upstream code
 * changes beyond the picker opening this dialog (`// fork` lines in SettingsScreen.kt).
 *
 * The geometry is pure ([clampOffset], [crop]) and unit-tested in TargetForkTest.
 */
object TargetAvatarCrop {

    const val MAX_ZOOM = 5f

    /** Longest edge the photo is decoded to for adjusting: sharp after a 5× zoom into a 256 px avatar. */
    private const val EDIT_DIMEN = 2048

    /** Side of the square handed to the avatar store (it downsizes to its own 256 px). */
    private const val OUT_DIMEN = 512

    /** The source square (bitmap pixels) behind the circle. */
    data class Crop(val left: Float, val top: Float, val size: Float)

    /**
     * Keep the photo covering the circle: at [zoom] (1 = the photo's short side just fills a [viewport]
     * square), an offset of the photo's centre from the viewport's centre may not exceed the overhang.
     */
    fun clampOffset(w: Int, h: Int, viewport: Float, zoom: Float, dx: Float, dy: Float): Pair<Float, Float> {
        val k = viewport / minOf(w, h) * zoom
        val maxX = ((w * k - viewport) / 2f).coerceAtLeast(0f)
        val maxY = ((h * k - viewport) / 2f).coerceAtLeast(0f)
        return dx.coerceIn(-maxX, maxX) to dy.coerceIn(-maxY, maxY)
    }

    /** The source square shown in the viewport for a given zoom and (clamped) offset. */
    fun crop(w: Int, h: Int, viewport: Float, zoom: Float, dx: Float, dy: Float): Crop {
        val k = viewport / minOf(w, h) * zoom
        val size = viewport / k
        val left = (w / 2f - (dx + viewport / 2f) / k).coerceIn(0f, (w - size).coerceAtLeast(0f))
        val top = (h / 2f - (dy + viewport / 2f) / k).coerceIn(0f, (h - size).coerceAtLeast(0f))
        return Crop(left, top, size)
    }

    /** Decode [uri] upright (EXIF applied) with its longest edge at most [EDIT_DIMEN]; null if unreadable. */
    fun decodeForEditing(ctx: Context, uri: Uri): Bitmap? = runCatching {
        val resolver = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= EDIT_DIMEN) sample *= 2
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        val ops = ProfileAvatarStore.exifOps(orientation)
        if (ops.isEmpty()) return decoded
        val matrix = Matrix()
        for (op in ops) when (op) {
            is ProfileAvatarStore.ExifOp.Rotate -> matrix.postRotate(op.degrees)
            is ProfileAvatarStore.ExifOp.Scale -> matrix.postScale(op.sx, op.sy)
        }
        val out = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (out !== decoded) decoded.recycle()
        out
    }.getOrNull()

    /** Cut [c] out of [src] and save it as the avatar through upstream's store. True on success. */
    fun save(ctx: Context, src: Bitmap, c: Crop): Boolean = runCatching {
        val left = c.left.roundToInt().coerceIn(0, src.width - 1)
        val top = c.top.roundToInt().coerceIn(0, src.height - 1)
        val side = c.size.roundToInt().coerceAtMost(minOf(src.width - left, src.height - top)).coerceAtLeast(1)
        val square = Bitmap.createBitmap(src, left, top, side, side)
        val out = if (side > OUT_DIMEN) Bitmap.createScaledBitmap(square, OUT_DIMEN, OUT_DIMEN, true) else square
        val tmp = File(ctx.cacheDir, "target-avatar-crop.jpg")
        tmp.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val ok = ProfileAvatarStore.setAvatarFromUri(ctx, Uri.fromFile(tmp))
        tmp.delete()
        ok
    }.getOrDefault(false)
}

/**
 * Full-screen "Move and scale" step between the photo picker and saving. [onDone] gets true when the
 * avatar was saved, false when the photo couldn't be read or saved; [onCancel] leaves the old avatar.
 */
@Composable
fun TargetAvatarCropDialog(uri: Uri, onDone: (Boolean) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(uri) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var zoom by remember(uri) { mutableFloatStateOf(1f) }
    var dx by remember(uri) { mutableFloatStateOf(0f) }
    var dy by remember(uri) { mutableFloatStateOf(0f) }
    var viewportPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(uri) {
        val b = withContext(Dispatchers.IO) { TargetAvatarCrop.decodeForEditing(context, uri) }
        if (b == null) failed = true else bitmap = b
    }
    LaunchedEffect(failed) { if (failed) onDone(false) }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(Palette.surfaceBase).statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Move and scale", style = NoopType.headline, color = Palette.textPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                "Drag to move the photo. Pinch to zoom.",
                style = NoopType.footnote, color = Palette.textSecondary, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.weight(1f))
            val b = bitmap
            Box(Modifier.size(300.dp).clipToBounds(), contentAlignment = Alignment.Center) {
                if (b == null) {
                    CircularProgressIndicator(color = Palette.accent)
                } else {
                    val image = remember(b) { b.asImageBitmap() }
                    Canvas(
                        Modifier.fillMaxSize().pointerInput(b) {
                            detectTransformGestures { centroid, pan, zoomChange, _ ->
                                val v = size.width.toFloat()
                                val newZoom = (zoom * zoomChange).coerceIn(1f, TargetAvatarCrop.MAX_ZOOM)
                                val applied = newZoom / zoom
                                // Zoom about the pinch point: keep the pixel under the fingers still.
                                val cx = centroid.x - v / 2f
                                val cy = centroid.y - v / 2f
                                val nx = (dx - cx) * applied + cx + pan.x
                                val ny = (dy - cy) * applied + cy + pan.y
                                val (clx, cly) = TargetAvatarCrop.clampOffset(b.width, b.height, v, newZoom, nx, ny)
                                zoom = newZoom; dx = clx; dy = cly
                            }
                        },
                    ) {
                        val v = size.width
                        viewportPx = v
                        val k = v / minOf(b.width, b.height) * zoom
                        val w = b.width * k
                        val h = b.height * k
                        drawImage(
                            image,
                            dstOffset = IntOffset((v / 2f + dx - w / 2f).roundToInt(), (v / 2f + dy - h / 2f).roundToInt()),
                            dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                        )
                        val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset.Zero, size)) }
                        clipPath(circle, clipOp = ClipOp.Difference) {
                            drawRect(Palette.surfaceBase.copy(alpha = 0.72f))
                        }
                        drawCircle(Palette.textPrimary.copy(alpha = 0.85f), radius = v / 2f - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onCancel, enabled = !saving) {
                    Text("Cancel", style = NoopType.body, color = Palette.textPrimary)
                }
                TextButton(onClick = { zoom = 1f; dx = 0f; dy = 0f }, enabled = b != null && !saving) {
                    Text("Reset", style = NoopType.body, color = Palette.textSecondary)
                }
                Button(
                    onClick = {
                        val src = bitmap ?: return@Button
                        if (viewportPx <= 0f) return@Button
                        saving = true
                        val c = TargetAvatarCrop.crop(src.width, src.height, viewportPx, zoom, dx, dy)
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { TargetAvatarCrop.save(context, src, c) }
                            saving = false
                            onDone(ok)
                        }
                    },
                    enabled = b != null && !saving,
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.accent),
                ) {
                    Text("Use photo", style = NoopType.body, color = Palette.surfaceBase)
                }
            }
        }
    }
}
