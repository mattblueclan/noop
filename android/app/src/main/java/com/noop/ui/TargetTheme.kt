package com.noop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.noop.R
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.asin

// MARK: - Fork-only (mattblueclan): the "Target" brand theme
//
// The app's look is driven by two PaletteTokens sets. Upstream's sets are renamed NoopDarkTokens /
// NoopLightTokens in PaletteTokens.kt (the only upstream edit), and the names the rest of the app reads,
// DarkTokens / LightTokens, are defined HERE as copies with the Blue Clan family palette laid over the
// brand-carrying tokens: canvas, cards, text, accent, the old gold/titanium chrome ramps and the backdrop.
//
// Data colours keep their meaning: recovery stays red to green, so a score still reads at a glance. The
// Effort and Rest worlds move onto the brand blues. Any token upstream adds later is inherited untouched,
// so upstream merges never break this file.
//
// Palette source: Blue Clan Care and EOS.Blue brand guides.
//   Blue Clan blue #3495D8, Care Navy #0E2238, Deep Blue #1F74B0, Slate #5B6B7C, Light Blue #EAF4FB,
//   EOS.Blue #2695E3, EOS charcoal #10171B.

object TargetBrand {
    val blue = Color(0xFF3495D8)
    val navy = Color(0xFF0E2238)
    val deepBlue = Color(0xFF1F74B0)
    val slate = Color(0xFF5B6B7C)
    val lightBlue = Color(0xFFEAF4FB)
    val eosBlue = Color(0xFF2695E3)
    val charcoal = Color(0xFF10171B)

    // Pulse scan muscle art (TargetMuscleArt.kt): its dark plate and the two key colours.
    val scanNight = Color(0xFF0A1828)
    val scanMain = Color(0xFF7FD0FF)
    val scanHelp = Color(0xFF2C78AB)
    val scanHelpLight = Color(0xFF9CCBEA)

    /** Montserrat, the Blue Clan family's typeface (SIL Open Font License 1.1; see
     *  branding/fonts/Montserrat-OFL.txt). Static weights in res/font; NoopType.sans points here. */
    val montserrat = FontFamily(
        Font(R.font.montserrat_regular, FontWeight.Normal),
        Font(R.font.montserrat_medium, FontWeight.Medium),
        Font(R.font.montserrat_semibold, FontWeight.SemiBold),
        Font(R.font.montserrat_bold, FontWeight.Bold),
    )
}

val DarkTokens: PaletteTokens = NoopDarkTokens.copy(
    // Navy canvas, deepening toward the edges; cards one step lighter.
    surfaceBase = Color(0xFF0B1A2B), surfaceRaised = Color(0xFF17304B), surfaceOverlay = Color(0xFF132941),
    surfaceInset = Color(0xFF102438), hairline = Color(0xFF1F3A59), hairlineStrong = Color(0xFF2C4D72),
    textPrimary = Color(0xFFF4F7FA), textSecondary = Color(0xFFC5D2E0), textTertiary = Color(0xFF8397AD),
    glowAmbient = Color(0xFF0F2A45),
    accent = TargetBrand.blue, accentHover = Color(0xFF5AAEE6), accentMuted = Color(0xFF13324F),
    focusRing = TargetBrand.blue,
    // Strain ramp (workout durations, strain tiles) on the brand blues instead of amber.
    strain000 = Color(0xFF1F5F94), strain033 = Color(0xFF2A7BC0), strain066 = TargetBrand.blue,
    strain100 = Color(0xFF7DBDEB),
    // Effort on the brand blues; Rest on deep blue / light blue.
    effortColor = TargetBrand.eosBlue, effortDeep = TargetBrand.deepBlue, effortBright = Color(0xFF7DBDEB),
    effortGlow = TargetBrand.eosBlue,
    restColor = Color(0xFF8FB3D6), restDeep = TargetBrand.deepBlue, restBright = Color(0xFF7DBDEB),
    restGlow = TargetBrand.blue,
    sleepLight = TargetBrand.blue, sleepDeep = TargetBrand.deepBlue, sleepREM = Color(0xFF7DBDEB),
    zone1 = TargetBrand.blue, metricPurple = TargetBrand.blue, stressDeep = TargetBrand.blue,
    scenicCenter = Color(0xFF15304D), scenicEdge = Color(0xFF0B1A2B), scenicStar = Color(0xFFC5D2E0),
    cardFillTop = Color(0xFF17304B), cardFillBottom = Color(0xFF0E2238),
    // The old gold chrome ramp becomes the brand blue ramp.
    gold = TargetBrand.blue, goldLight = Color(0xFF7DBDEB), goldDeep = TargetBrand.deepBlue,
    goldDeepText = Color(0xFFFFFFFF),
    titaniumTop = Color(0xFFF4F7FA), titaniumMid = Color(0xFFC5D2E0), titaniumLow = Color(0xFF8397AD),
    titaniumDeep = TargetBrand.slate,
    heroFill = Color(0xCC0A1626), heroBorder = Color(0x1FFFFFFF),
)

val LightTokens: PaletteTokens = NoopLightTokens.copy(
    // Light Blue canvas, white cards, navy text.
    surfaceBase = TargetBrand.lightBlue, surfaceRaised = Color(0xFFFFFFFF), surfaceOverlay = Color(0xFFFFFFFF),
    surfaceInset = Color(0xFFDCEAF5), hairline = Color(0xFFCFDDEA), hairlineStrong = Color(0xFFB5C8DA),
    textPrimary = TargetBrand.navy, textSecondary = TargetBrand.slate, textTertiary = Color(0xFF8796A6),
    glowAmbient = Color(0xFFD6E9F7),
    // Deep Blue is the guide's accessible link/button colour on white.
    accent = TargetBrand.deepBlue, accentHover = TargetBrand.blue, accentMuted = Color(0xFFDCEBF7),
    focusRing = TargetBrand.deepBlue,
    // Upstream's light theme paints recovery in gold; Target keeps red-to-green in both themes.
    recovery000 = Color(0xFFCB3A2F), recovery030 = Color(0xFFD87328), recovery055 = Color(0xFFCFA528),
    recovery078 = Color(0xFF74A53A), recovery100 = Color(0xFF2E9E4F),
    statusPositive = Color(0xFF2E9E4F),
    strain000 = Color(0xFF175A8A), strain033 = TargetBrand.deepBlue, strain066 = TargetBrand.blue,
    strain100 = Color(0xFF5AAEE6),
    chargeColor = Color(0xFF2E9E4F), chargeDeep = Color(0xFF207A3C), chargeBright = Color(0xFF5FBE6E),
    chargeGlow = Color(0xFF2E9E4F),
    effortColor = TargetBrand.deepBlue, effortDeep = Color(0xFF175A8A), effortBright = TargetBrand.blue,
    effortGlow = TargetBrand.deepBlue,
    restColor = TargetBrand.blue, restDeep = TargetBrand.navy, restBright = Color(0xFF5AAEE6),
    restGlow = TargetBrand.blue,
    sleepLight = TargetBrand.blue, sleepDeep = TargetBrand.deepBlue, sleepREM = Color(0xFF5AAEE6),
    zone1 = TargetBrand.blue, metricPurple = TargetBrand.deepBlue, stressDeep = TargetBrand.blue,
    scenicCenter = Color(0xFFF5FAFE), scenicEdge = Color(0xFFE3EFF8), scenicStar = Color(0xFFC9DCEC),
    cardFillTop = Color(0xFFFFFFFF), cardFillBottom = Color(0xFFF7FBFE),
    gold = TargetBrand.deepBlue, goldLight = TargetBrand.blue, goldDeep = TargetBrand.navy,
    goldDeepText = Color(0xFFFFFFFF),
    titaniumTop = Color(0xFFE3EDF6), titaniumMid = Color(0xFFC3D3E2), titaniumLow = Color(0xFF9AAEC1),
    titaniumDeep = TargetBrand.slate,
    tipCore = TargetBrand.navy,
)

/**
 * Montserrat is about 10-15% wider than the platform sans the layouts were tuned for, which clipped
 * labels ("RECOVE...", the Today date) and wrapped values. Rather than retune hundreds of call sites,
 * scale all sp text by [TYPE_SCALE] here. The user's own accessibility font scale is multiplied, not
 * replaced. NoopTheme wraps its content in this (one edited line in Theme.kt).
 */
const val TYPE_SCALE = 0.92f

@Composable
fun TargetTypeScale(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * TYPE_SCALE), content = content)
}

/**
 * The time-of-day sky behind each screen's header, re-keyed to the Blue Clan blues: deep navy at night,
 * Blue Clan / Deep Blue by day, with no purple dawns or orange dusks. Same hours and star amounts as
 * upstream's keyframes (now noopLiquidSkyKeys in LiquidSky.kt). The warm horizon wash is off (warm = 0),
 * so no orange band appears.
 */
val liquidSkyKeys: List<LiquidSkyStop> get() = if (Palette.isLight) targetSkyLight else targetSkyDark

/**
 * Light theme: the dark-theme sky faded most of the way to the pale canvas, top included, with no stars,
 * so every screen's title, subtitle and section labels (the theme's dark ink) read on it. The time-of-day
 * tint survives as a hint of blue. Today's header follows the theme too ([targetHeaderInk], TargetLight.kt).
 */
private val targetSkyLight: List<LiquidSkyStop> by lazy {
    fun mix(a: Color, b: Color, t: Float) = Color(
        a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f,
    )
    targetSkyDark.map {
        it.copy(
            top = mix(it.top, TargetBrand.lightBlue, 0.86f),
            mid = mix(it.mid, TargetBrand.lightBlue, 0.92f),
            hor = mix(it.hor, TargetBrand.lightBlue, 0.95f),
            stars = 0.0,
        )
    }
}

private val targetSkyDark: List<LiquidSkyStop> = run {
    fun c(hex: Long) = Color(0xFF000000 or hex)
    listOf(
        LiquidSkyStop(h = 0.0, top = c(0x05101C), mid = c(0x0A1A2C), hor = c(0x102A44), stars = 1.0, warm = 0.0),
        LiquidSkyStop(h = 5.0, top = c(0x07142A), mid = c(0x0E2238), hor = c(0x1A3A5C), stars = 0.6, warm = 0.0),
        LiquidSkyStop(h = 6.5, top = c(0x0E2238), mid = c(0x1A3F66), hor = c(0x2F6A9E), stars = 0.25, warm = 0.0),
        LiquidSkyStop(h = 8.5, top = c(0x16467A), mid = c(0x2A6FAA), hor = c(0x5AA0D6), stars = 0.0, warm = 0.0),
        LiquidSkyStop(h = 11.0, top = c(0x1F74B0), mid = c(0x3495D8), hor = c(0x9FCBEC), stars = 0.0, warm = 0.0),
        LiquidSkyStop(h = 14.0, top = c(0x2380C2), mid = c(0x4AA3E0), hor = c(0xB6D9F2), stars = 0.0, warm = 0.0),
        LiquidSkyStop(h = 17.5, top = c(0x17497C), mid = c(0x2A6FA8), hor = c(0x6AA6D6), stars = 0.0, warm = 0.0),
        LiquidSkyStop(h = 19.5, top = c(0x0E2238), mid = c(0x17375A), hor = c(0x28507A), stars = 0.45, warm = 0.0),
        LiquidSkyStop(h = 22.0, top = c(0x07111F), mid = c(0x0C1C30), hor = c(0x14304E), stars = 1.0, warm = 0.0),
        LiquidSkyStop(h = 24.0, top = c(0x05101C), mid = c(0x0A1A2C), hor = c(0x102A44), stars = 1.0, warm = 0.0),
    )
}

/**
 * The Target mark (launcher icon concept B2, "Crosshair Pulse") drawn in-app: an outer ring cut at the
 * four crosshair points, the Blue Clan blue ring, and a heartbeat running along the horizontal crosshair.
 * Same geometry as Tools/fork/make-icon.mjs, scaled from its 108-unit grid (the mark spans 24..84).
 * Ring and line use the theme's primary text colour so the mark reads on light and dark.
 */
@Composable
fun TargetMark(
    size: Dp = 22.dp,
    ringColor: Color = Palette.textPrimary,
    blue: Color = TargetBrand.blue,
    /** 0..1: how far into a heartbeat the live mark is (0 = at rest). Spikes the pulse taller and bolder. */
    beat: Float = 0f,
) {
    Canvas(modifier = Modifier.size(size)) {
        val u = this.size.minDimension / 60f            // 60 grid units across (24..84)
        fun p(x: Float, y: Float) = Offset((x - 24f) * u, (y - 24f) * u)
        val c = p(54f, 54f)
        fun ring(r: Float, w: Float, color: Color, gaps: List<Pair<Float, Float>>) {
            // gaps: (centre angle, half-width) in degrees; draw the arcs between them.
            val sorted = gaps.sortedBy { it.first }
            for (i in sorted.indices) {
                val start = sorted[i].first + sorted[i].second
                val nextGap = sorted[(i + 1) % sorted.size]
                var end = nextGap.first - nextGap.second
                if (end <= start) end += 360f
                drawArc(
                    color = color, startAngle = start, sweepAngle = end - start, useCenter = false,
                    topLeft = Offset(c.x - r * u, c.y - r * u), size = Size(2 * r * u, 2 * r * u),
                    style = Stroke(width = w * u, cap = StrokeCap.Butt),
                )
            }
        }
        fun halfAngle(halfWidth: Float, r: Float) = Math.toDegrees(asin((halfWidth / r).toDouble())).toFloat()
        val side = halfAngle(4f, 27f); val tick = halfAngle(1.4f, 27f)
        ring(27f, 6f, ringColor, listOf(0f to side, 90f to tick, 180f to side, 270f to tick))
        val inner = halfAngle(4f, 17f)
        ring(17f, 6.5f, blue, listOf(0f to inner, 180f to inner))
        val pulse = Path().apply {
            val pts = listOf(24f to 54f, 42f to 54f, 45.5f to 47f, 50.5f to 62f, 55.5f to 43f, 60f to 59f, 63f to 54f, 84f to 54f)
            val amp = 1f + 0.35f * beat
            pts.forEachIndexed { i, (x, y) ->
                val o = p(x, 54f + (y - 54f) * amp)
                if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y)
            }
        }
        drawPath(pulse, ringColor, style = Stroke(width = 3.4f * (1f + 0.4f * beat) * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
