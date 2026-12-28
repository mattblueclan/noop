package com.noop.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.data.LiftMuscle
import com.noop.data.LiftSetEntity
import com.noop.data.TargetExerciseStore
import com.noop.data.TargetExercises
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Fork-only (Target): the "Pulse scan" muscle art (chosen 2026-12-28 from branding/muscle-concepts.html). A body drawn
 * as a scan in light: worked muscles glow, helping muscles are a quieter blue. It is drawn from vector outlines
 * (res/raw/target_body.txt, adapted from react-native-body-highlighter, MIT; branding/body-outline-LICENSE.txt), so
 * any mix of muscles can be lit and it stays sharp at every size. Each picture is painted once, off the main
 * thread, into a small bitmap cache, so lists scroll smoothly.
 */
object TargetMuscleArt {

    /** The muscles a picture lights up. */
    data class Lit(val main: Set<LiftMuscle> = emptySet(), val helping: Set<LiftMuscle> = emptySet()) {
        val isEmpty: Boolean get() = main.isEmpty() && helping.isEmpty()
    }

    /** Which part of the body a picture shows: the front or back view, and a frame in the drawing's units. */
    data class View(val back: Boolean, val left: Float, val top: Float, val width: Float, val height: Float)

    val FRONT = View(false, 0f, 90f, 724f, 1300f)
    val BACK = View(true, 724f, 90f, 724f, 1300f)
    private val TORSO = View(false, 154f, 215f, 420f, 350f)

    fun viewOf(m: LiftMuscle?): View = when (m) {
        null -> TORSO
        LiftMuscle.chest -> View(false, 184f, 235f, 360f, 300f)
        LiftMuscle.frontDelts, LiftMuscle.sideDelts -> TORSO
        LiftMuscle.rearDelts -> View(true, 878f, 215f, 420f, 350f)
        LiftMuscle.lats, LiftMuscle.upperBack, LiftMuscle.traps -> View(true, 880f, 262f, 416f, 347f)
        LiftMuscle.lowerBack -> View(true, 908f, 420f, 360f, 300f)
        LiftMuscle.neck -> View(false, 242f, 150f, 240f, 200f)
        LiftMuscle.biceps -> View(false, 84f, 322f, 276f, 230f)
        LiftMuscle.triceps -> View(true, 808f, 322f, 276f, 230f)
        LiftMuscle.forearms -> View(false, 40f, 440f, 290f, 242f)
        LiftMuscle.quads, LiftMuscle.adductors -> View(false, 142f, 640f, 444f, 370f)
        LiftMuscle.glutes, LiftMuscle.abductors -> View(true, 908f, 555f, 360f, 300f)
        LiftMuscle.hamstrings -> View(true, 878f, 710f, 420f, 350f)
        LiftMuscle.calves -> View(true, 878f, 940f, 420f, 350f)
        LiftMuscle.abs, LiftMuscle.obliques -> View(false, 191f, 425f, 342f, 285f)
    }

    fun litFor(g: TargetExercises.Group): Lit = when (g) {
        TargetExercises.Group.chest -> Lit(setOf(LiftMuscle.chest))
        TargetExercises.Group.back -> Lit(setOf(LiftMuscle.lats, LiftMuscle.upperBack), setOf(LiftMuscle.traps, LiftMuscle.lowerBack))
        TargetExercises.Group.shoulders -> Lit(setOf(LiftMuscle.frontDelts, LiftMuscle.sideDelts))
        TargetExercises.Group.arms -> Lit(setOf(LiftMuscle.biceps, LiftMuscle.triceps), setOf(LiftMuscle.forearms))
        TargetExercises.Group.legs -> Lit(setOf(LiftMuscle.quads), setOf(LiftMuscle.adductors))
        TargetExercises.Group.core -> Lit(setOf(LiftMuscle.abs), setOf(LiftMuscle.obliques))
    }

    fun viewFor(g: TargetExercises.Group): View = viewOf(litFor(g).main.first())

    /** A likely main muscle from an exercise's name. Only for the picture of an exercise with no muscles saved. */
    fun guess(name: String): LiftMuscle? {
        val n = name.lowercase()
        fun has(vararg w: String) = w.any { it in n }
        return when {
            has("leg press", "squat", "lunge", "leg extension", "step-up", "step up") -> LiftMuscle.quads
            has("leg curl", "hamstring", "deadlift", "good morning") -> LiftMuscle.hamstrings
            has("calf", "calves") -> LiftMuscle.calves
            has("glute", "hip thrust", "kickback") && !has("tricep") -> LiftMuscle.glutes
            has("abduct") -> LiftMuscle.abductors
            has("adduct") -> LiftMuscle.adductors
            has("tricep", "pushdown", "skull", "dip") -> LiftMuscle.triceps
            has("rear delt", "reverse fly", "face pull") -> LiftMuscle.rearDelts
            has("lateral raise", "side raise") -> LiftMuscle.sideDelts
            has("shoulder", "overhead press", "military", "arnold", "front raise") -> LiftMuscle.frontDelts
            has("shrug") -> LiftMuscle.traps
            has("pulldown", "pull-up", "pull up", "pullup", "chin-up", "chin up", "pullover") -> LiftMuscle.lats
            has("back extension", "hyperextension") -> LiftMuscle.lowerBack
            has("row") -> LiftMuscle.upperBack
            has("wrist", "forearm") -> LiftMuscle.forearms
            has("curl", "bicep") && !has("crunch") -> LiftMuscle.biceps
            has("chest", "bench", "push-up", "push up", "pushup", "pec", "fly") -> LiftMuscle.chest
            has("oblique", "twist", "side bend") -> LiftMuscle.obliques
            has("crunch", "sit-up", "sit up", "plank", "leg raise", "ab ") -> LiftMuscle.abs
            else -> null
        }
    }

    /** The muscles an exercise lights up: its saved ones, else [guess]. */
    fun litOf(name: String, main: LiftMuscle?, helping: List<LiftMuscle>): Lit {
        val m = main ?: guess(name)
        return Lit(setOfNotNull(m), helping.toSet() - setOfNotNull(m))
    }

    /** Several exercises together (a routine, a session): a muscle that is main anywhere is main. */
    fun merge(all: List<Lit>): Lit {
        val main = all.flatMap { it.main }.toSet()
        return Lit(main, all.flatMap { it.helping }.toSet() - main)
    }

    /** The view for several exercises: around the muscle group most of them train (the first one on a tie). */
    fun viewForAll(all: List<Lit>): View {
        val mains = all.flatMap { it.main }
        val top = mains.groupingBy { TargetExercises.groupOf(it) }.eachCount().entries.maxByOrNull { it.value }?.key ?: return TORSO
        return viewOf(mains.first { TargetExercises.groupOf(it) == top })
    }

    // MARK: - Drawing

    private class Part(val back: Boolean, val kind: String, val path: Path) {
        val muscle: LiftMuscle? = LiftMuscle.entries.firstOrNull { it.name == kind }

        /** Muscle-fibre lines, following the shape's long side (the chest and glutes fan inward instead). */
        val fibres: Path by lazy { fibresOf(this) }
    }

    @Volatile private var parts: List<Part>? = null

    private fun parts(context: Context): List<Part> = parts ?: synchronized(this) {
        parts ?: context.resources.openRawResource(R.raw.target_body).bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() }.map { l ->
                val (side, kind, d) = l.split('|', limit = 3)
                Part(side == "b", kind, androidx.core.graphics.PathParser.createPathFromPathData(d)!!)
            }.toList()
        }.also { parts = it }
    }

    private fun fibresOf(p: Part): Path {
        val m = PathMeasure(p.path, false)
        val n = 90
        val at = FloatArray(2)
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        for (i in 0 until n) { m.getPosTan(m.length * i / n, at, null); xs[i] = at[0]; ys[i] = at[1] }
        val cx = xs.average().toFloat()
        val cy = ys.average().toFloat()
        var xx = 0f; var yy = 0f; var xy = 0f
        for (i in 0 until n) { val a = xs[i] - cx; val b = ys[i] - cy; xx += a * a; yy += b * b; xy += a * b }
        val inward = when (p.muscle) { LiftMuscle.chest -> 18f; LiftMuscle.glutes -> -38f; else -> null }
        val leftHalf = cx < if (p.back) 1086f else 362f
        val deg = if (inward != null) (if (leftHalf) inward else -inward)
        else Math.toDegrees(0.5 * atan2(2.0 * xy, (xx - yy).toDouble())).toFloat()
        val c = cos(Math.toRadians(deg.toDouble())).toFloat()
        val s = sin(Math.toRadians(deg.toDouble())).toFloat()
        var long = 0f; var wide = 0f
        for (i in 0 until n) {
            val a = xs[i] - cx; val b = ys[i] - cy
            long = max(long, abs(a * c + b * s)); wide = max(wide, abs(-a * s + b * c))
        }
        val out = Path()
        for (k in 0..ceil(wide * 2 / FIBRE_GAP).toInt()) {
            val y = -wide + k * FIBRE_GAP
            out.moveTo(-long - 4, y * 0.62f)
            out.quadTo(0f, y * 1.22f, long + 4, y * 0.62f)
        }
        out.transform(Matrix().apply { setRotate(deg); postTranslate(cx, cy) })
        return out
    }

    private const val FIBRE_GAP = 7f

    /** Scan colours, from the brand blues. In light the body is pale and worked muscles go deep blue. */
    private class Ink(light: Boolean) {
        val body = if (light) intArrayOf(0xFFDDECF7.toInt(), 0xFFC6DDEE.toInt()) else intArrayOf(0xFF17395A.toInt(), 0xFF0E2238.toInt())
        val edge = if (light) 0xFF5E9CC8.toInt() else 0xFF6FB9EA.toInt()
        val edgeGlow = if (light) 0x553495D8 else 0x8C3495D8.toInt()
        val rest = if (light) 0xB3EAF4FB.toInt() else 0x8C1B4568.toInt()
        val restLine = if (light) 0xFF8DB9D8.toInt() else 0xFF4D93C4.toInt()
        val restFibre = if (light) 0x333B7FAF else 0x2B6FB9EA
        val hot = if (light) intArrayOf(0xFF3FA6EA.toInt(), 0xFF155E93.toInt()) else intArrayOf(0xFF9FE0FF.toInt(), 0xFF1F86CF.toInt())
        val hotLine = if (light) 0xFF0E4A78.toInt() else 0xFFEAFAFF.toInt()
        val hotGlow = if (light) 0x803495D8.toInt() else 0xE64FC0FF.toInt()
        val help = if (light) 0xFF9CCBEA.toInt() else 0xFF2C78AB.toInt()
        val helpLine = if (light) 0xFF3C86B9.toInt() else 0xFF8FD3FF.toInt()
        val helpGlow = if (light) 0x003495D8 else 0x592A7FB8
        val hotFibre = 0x8CFFFFFF.toInt()
        val helpFibre = 0x4DE6F6FF
    }

    fun plate(light: Boolean): Color = if (light) TargetBrand.lightBlue else TargetBrand.scanNight
    fun mainColor(light: Boolean): Color = if (light) TargetBrand.deepBlue else TargetBrand.scanMain
    fun helpColor(light: Boolean): Color = if (light) TargetBrand.scanHelpLight else TargetBrand.scanHelp

    private data class Key(val lit: Lit, val view: View, val w: Int, val h: Int, val light: Boolean)

    private val cache = object : LruCache<Key, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: Bitmap) = value.byteCount
    }

    fun cached(lit: Lit, view: View, w: Int, h: Int, light: Boolean): Bitmap? = cache.get(Key(lit, view, w, h, light))

    fun render(context: Context, lit: Lit, view: View, w: Int, h: Int, light: Boolean): Bitmap {
        cached(lit, view, w, h, light)?.let { return it }
        val ink = Ink(light)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val scale = max(w / view.width, h / view.height)
        canvas.scale(scale, scale)
        canvas.translate(-view.left - (view.width - w / scale) / 2, -view.top - (view.height - h / scale) / 2)
        val shown = RectF(0f, 0f, 0f, 0f)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
        // Lines keep at least most of a pixel, or a small picture would lose its drawing.
        fun stroke(width: Float) = max(width, 0.8f / scale)
        fun blur(units: Float) = BlurMaskFilter(max(units * scale, 0.5f), BlurMaskFilter.Blur.NORMAL)
        fun vertical(p: Path, colors: IntArray): Shader {
            p.computeBounds(shown, true)
            return LinearGradient(0f, shown.top, 0f, shown.bottom + 0.1f, colors, null, Shader.TileMode.CLAMP)
        }

        val side = parts(context).filter { it.back == view.back }
        side.filter { it.kind == "outline" }.forEach { o ->
            line.color = ink.edgeGlow; line.strokeWidth = 7f; line.maskFilter = blur(4f)
            canvas.drawPath(o.path, line)
            line.maskFilter = null
            fill.shader = vertical(o.path, ink.body); canvas.drawPath(o.path, fill); fill.shader = null
            line.color = ink.edge; line.strokeWidth = stroke(2.6f); canvas.drawPath(o.path, line)
        }
        fun fibres(p: Part, color: Int, width: Float) {
            val saved = canvas.save()
            canvas.clipPath(p.path)
            line.color = color; line.strokeWidth = width
            canvas.drawPath(p.fibres, line)
            canvas.restoreToCount(saved)
        }
        side.filter { it.kind != "outline" }.sortedBy { levelOf(it, lit) }.forEach { p ->
            when {
                p.kind == "head" || p.kind == "hair" -> {
                    fill.color = if (p.kind == "hair") ink.rest else ink.body[0]
                    canvas.drawPath(p.path, fill)
                    line.color = ink.edge; line.strokeWidth = stroke(2.2f); canvas.drawPath(p.path, line)
                }
                p.muscle == null -> { line.color = ink.restFibre or 0x55000000; line.strokeWidth = stroke(1.3f); canvas.drawPath(p.path, line) }
                else -> when (levelOf(p, lit)) {
                    0 -> {
                        fill.color = ink.rest; canvas.drawPath(p.path, fill)
                        fibres(p, ink.restFibre, 0.8f)
                        line.color = ink.restLine; line.strokeWidth = stroke(1.5f); canvas.drawPath(p.path, line)
                    }
                    else -> {
                        val hot = levelOf(p, lit) == 2
                        fill.color = if (hot) ink.hotGlow else ink.helpGlow
                        fill.maskFilter = blur(13f); canvas.drawPath(p.path, fill); fill.maskFilter = null
                        if (hot) fill.shader = vertical(p.path, ink.hot) else fill.color = ink.help
                        fill.alpha = 255; canvas.drawPath(p.path, fill); fill.shader = null
                        fibres(p, if (hot) ink.hotFibre else ink.helpFibre, 1.1f)
                        line.color = if (hot) ink.hotLine else ink.helpLine; line.strokeWidth = stroke(2f); canvas.drawPath(p.path, line)
                    }
                }
            }
        }
        cache.put(Key(lit, view, w, h, light), bmp)
        return bmp
    }

    /** 2 = main, 1 = helping, 0 = neither. The drawing has one shoulder shape per view, so side delts light both. */
    private fun levelOf(p: Part, lit: Lit): Int {
        val m = p.muscle ?: return 0
        val names = if (m == LiftMuscle.frontDelts || m == LiftMuscle.rearDelts) setOf(m, LiftMuscle.sideDelts) else setOf(m)
        return if (names.any { it in lit.main }) 2 else if (names.any { it in lit.helping }) 1 else 0
    }
}

/** One picture, filling [modifier]'s size. Empty for a moment on first use while it is painted. */
@Composable
fun TargetMusclePicture(lit: TargetMuscleArt.Lit, view: TargetMuscleArt.View, modifier: Modifier = Modifier, description: String? = null) {
    val context = LocalContext.current.applicationContext
    val light = Palette.isLight
    BoxWithConstraints(modifier.background(TargetMuscleArt.plate(light))) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        if (w <= 0 || h <= 0 || !constraints.hasBoundedWidth || !constraints.hasBoundedHeight) return@BoxWithConstraints
        val bmp by produceState(TargetMuscleArt.cached(lit, view, w, h, light), lit, view, w, h, light) {
            value = withContext(Dispatchers.Default) { runCatching { TargetMuscleArt.render(context, lit, view, w, h, light) }
                .onFailure { android.util.Log.w("TargetMuscleArt", "picture failed", it) }.getOrNull() }
        }
        bmp?.let { Image(it.asImageBitmap(), contentDescription = description, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize()) }
    }
}

/** A small rounded picture beside an exercise or routine. */
@Composable
fun TargetMuscleThumb(lit: TargetMuscleArt.Lit, view: TargetMuscleArt.View, width: Dp = 60.dp, height: Dp = 50.dp) {
    TargetMusclePicture(lit, view, Modifier.size(width, height).clip(RoundedCornerShape(Metrics.cornerSm)))
}

/** Every exercise's muscles by lower-case name, reloaded when [key] changes. */
@Composable
fun rememberExerciseMuscles(deviceId: String, key: Any?): Map<String, TargetExercises.Item> {
    val context = LocalContext.current
    val items by produceState(emptyMap<String, TargetExercises.Item>(), deviceId, key) {
        value = runCatching { TargetExerciseStore(context).items(deviceId) }.getOrDefault(emptyList()).associateBy { it.name.lowercase() }
    }
    return items
}

fun Map<String, TargetExercises.Item>.lit(exercise: String): TargetMuscleArt.Lit {
    val item = this[exercise.lowercase()]
    return TargetMuscleArt.litOf(exercise, item?.primary, item?.secondary.orEmpty())
}

@Composable
fun TargetExerciseThumb(exercise: String, muscles: Map<String, TargetExercises.Item>, width: Dp = 60.dp, height: Dp = 50.dp) {
    val lit = muscles.lit(exercise)
    TargetMuscleThumb(lit, TargetMuscleArt.viewOf(lit.main.firstOrNull()), width, height)
}

/** A routine's picture: every muscle its exercises train, framed on the group most of them share. */
@Composable
fun TargetRoutineThumb(exercises: List<String>, muscles: Map<String, TargetExercises.Item>, width: Dp = 60.dp, height: Dp = 50.dp) {
    val all = exercises.map { muscles.lit(it) }
    TargetMuscleThumb(TargetMuscleArt.merge(all), TargetMuscleArt.viewForAll(all), width, height)
}

/** The six muscle groups as pictures, three to a row; a tap filters the exercise list. */
@Composable
fun TargetMuscleGrid(items: List<TargetExercises.Item>, onPick: (TargetExercises.Group) -> Unit) {
    Column(Modifier.padding(vertical = Metrics.space8), verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
        TargetExercises.Group.entries.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Metrics.space8)) {
                row.forEach { g ->
                    val n = items.count { it.group == g }
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(Metrics.cornerSm)).background(Palette.surfaceRaised)
                            .clickable(onClickLabel = "Show ${g.label} exercises") { onPick(g) },
                    ) {
                        TargetMusclePicture(TargetMuscleArt.litFor(g), TargetMuscleArt.viewFor(g), Modifier.fillMaxWidth().aspectRatio(1.2f))
                        Column(Modifier.padding(horizontal = Metrics.space8, vertical = Metrics.space6)) {
                            TargetFitText(g.label, NoopType.subhead, Palette.textPrimary)
                            TargetFitText("$n exercises", NoopType.caption, Palette.textSecondary)
                        }
                    }
                }
            }
        }
    }
}

/** Front and back of the body with a session's muscles lit. */
@Composable
fun TargetBodyMap(lit: TargetMuscleArt.Lit) {
    val light = Palette.isLight
    Column(verticalArrangement = Arrangement.spacedBy(Metrics.space8)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Metrics.cornerSm)).background(TargetMuscleArt.plate(light)).padding(vertical = Metrics.space8),
            horizontalArrangement = Arrangement.Center,
        ) {
            val names = lit.main.joinToString { TargetExercises.muscleLabel(it) }
            TargetMusclePicture(lit, TargetMuscleArt.FRONT, Modifier.weight(1f).aspectRatio(724f / 1300f), "Front of the body. Main muscles: $names")
            TargetMusclePicture(lit, TargetMuscleArt.BACK, Modifier.weight(1f).aspectRatio(724f / 1300f), "Back of the body")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Dot(TargetMuscleArt.mainColor(light), "Main")
            Spacer(Modifier.width(Metrics.space16))
            Dot(TargetMuscleArt.helpColor(light), "Helping")
        }
    }
}

@Composable
private fun Dot(color: Color, label: String) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(color))
    Spacer(Modifier.width(Metrics.space6))
    Text(label, style = NoopType.footnote, color = Palette.textSecondary)
}

/** What a session's logged sets worked (warm-ups and empty sets aside). */
fun litOfSets(sets: List<LiftSetEntity>, muscles: Map<String, TargetExercises.Item>): TargetMuscleArt.Lit =
    TargetMuscleArt.merge(sets.filter { !it.isWarmup && (it.reps ?: 0) > 0 }.map { it.exercise }.distinct().map { muscles.lit(it) })
