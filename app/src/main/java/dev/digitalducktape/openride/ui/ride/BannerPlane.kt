package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import dev.digitalducktape.openride.ui.common.CrownGold
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrType
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** The room it all takes, from the pilot's crown to the wheels. */
val PlaneSky = 184.dp

private val PlaneLength = 156.dp
private val Rope = 30.dp
private val BannerHeight = 48.dp
private val BannerMargin = 20.dp
private val TailCut = 18.dp
private val Outline = 3.dp

/**
 * For the rider's best of all rides this long, on top of the [Fireworks]: a plane crosses from right to
 * left with [message] on a banner behind it, and Joule at the controls, who is just as
 * happy about it. Drawn only, like them, and gone when it's across.
 */
@Composable
fun BannerPlane(message: String, show: Celebration, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val letters = remember(message) {
        val style = OrType.Title.copy(fontSize = 26.sp, fontWeight = FontWeight.Black, color = Ink)
        message.map { measurer.measure(it.toString(), style) }
    }
    val lettersWidth = remember(letters) { letters.sumOf { it.size.width }.toFloat() }
    val density = LocalDensity.current
    val clothStroke = remember(density) { Stroke(2 * with(density) { Outline.toPx() }, join = StrokeJoin.Round) }
    val clothPath = remember { Path() }
    val scratch = remember { JouleScratch() }
    Canvas(modifier.fillMaxWidth().height(PlaneSky).clipToBounds()) {
        val now = show.planeSec() - PLANE_SEC
        if (now < 0f || now >= CROSSING_SEC) return@Canvas
        val planeLengthPx = PlaneLength.toPx()
        val ropePx = Rope.toPx()
        val cloth = lettersWidth + 2 * BannerMargin.toPx() + TailCut.toPx()
        val nose = size.width - now / CROSSING_SEC * (size.width + planeLengthPx + ropePx + cloth)
        val midY = size.height * 0.675f
        val waveAmp = 5.dp.toPx()
        val waveLen = 95.dp.toPx()
        // Everything rides the same wave, the plane first.
        fun sway(x: Float) = midY + waveAmp * sin((x - nose) / waveLen - now * 4f)
        val banner = nose + planeLengthPx + ropePx
        val tail = Offset(banner - ropePx - 2.dp.toPx(), sway(nose))
        val bannerHalfH = BannerHeight.toPx() / 2
        val bannerSway = sway(banner)
        val ropeWidth = 1.5.dp.toPx()
        drawLine(OrColors.OnSurfaceMuted, tail, Offset(banner, bannerSway - bannerHalfH), ropeWidth)
        drawLine(OrColors.OnSurfaceMuted, tail, Offset(banner, bannerSway + bannerHalfH), ropeWidth)
        drawBanner(letters, banner, cloth, bannerHalfH, clothPath, clothStroke, ::sway)
        val unit = planeLengthPx / 100f
        withTransform({
            translate(nose, sway(nose))
            rotate(2.5f * cos(now * 4f), Offset(50f * unit, 0f))
            scale(unit, unit, Offset.Zero)
        }) { drawPlane(now, pilotPose(now), scratch) }
    }
}

private fun DrawScope.drawBanner(
    letters: List<TextLayoutResult>,
    left: Float,
    length: Float,
    half: Float,
    cloth: Path,
    stroke: Stroke,
    sway: (Float) -> Float,
) {
    val steps = 32
    cloth.apply {
        rewind()
        for (i in 0..steps) {
            val x = left + length * i / steps
            if (i == 0) moveTo(x, sway(x) - half) else lineTo(x, sway(x) - half)
        }
        val cutX = left + length - TailCut.toPx()
        lineTo(cutX, sway(cutX))
        for (i in steps downTo 0) {
            val x = left + length * i / steps
            lineTo(x, sway(x) + half)
        }
        close()
    }
    drawPath(cloth, Ink, style = stroke)
    drawPath(cloth, CrownGold)
    var x = left + BannerMargin.toPx()
    for (i in letters.indices) {
        val letter = letters[i]
        val halfW = letter.size.width / 2f
        val midX = x + halfW
        val middle = Offset(midX, sway(midX))
        val slope = atan2(sway(midX + 1f) - sway(midX - 1f), 2f) * 57.3f
        rotate(slope, middle) { drawText(letter, topLeft = Offset(middle.x - halfW, middle.y - letter.size.height / 2f)) }
        x += letter.size.width
    }
}

/** Eyes on the sky, then a big hello as the plane passes the middle, and one more look and a wink before it leaves. */
fun pilotPose(sec: Float): JoulePose {
    fun during(from: Float, to: Float, ease: Float = 0.35f): Float =
        minOf((sec - from) / ease, (to - sec) / ease).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    return JoulePose(
        turn = 1 - maxOf(during(1.3f, 3.7f), during(4.4f, 5.7f)),
        wave = during(1.7f, 3.5f),
        blink = maxOf(during(0.7f, 0.86f, 0.08f), during(2.2f, 2.36f, 0.08f), during(4f, 4.16f, 0.08f)),
        wink = during(4.85f, 5.3f, 0.1f),
        tip = during(2.6f, 3.2f, 0.25f),
    )
}

// Everything below is drawn in units: the plane is 100 long, its nose at 0 and the middle of its body at y = 0.

/** A chubby little propeller plane heading left. */
private fun DrawScope.drawPlane(sec: Float, pilot: JoulePose, scratch: JouleScratch) {
    part(SkyDark, PlanePaths.backWing)
    part(OrColors.DefaultAccent, PlanePaths.tailFin)
    drawOval(Ink, CockpitTopLeft, CockpitSize)
    drawJoule(PilotCenter, sec, pilot, crown = true, scratch = scratch)

    part(Sky, PlanePaths.body)
    drawPath(PlanePaths.bodyBellyShade, SkyDark)
    drawPath(PlanePaths.bodyWhiteStripe, Color.White)
    drawPath(PlanePaths.bodyShine, BodyShineColor)
    // The engine's cowl, rounding off the nose.
    drawPath(PlanePaths.cowlInk, Ink)
    drawPath(PlanePaths.cowlAccent, OrColors.DefaultAccent)
    drawPath(PlanePaths.cowlShade, LimeDark)
    drawPath(PlanePaths.cowlShine, CowlShineColor)

    // A windshield to keep the wind off its nose, more or less.
    part(WindshieldColor, PlanePaths.windshield)
    drawArm(sec, pilot)

    drawLine(Ink, StrutTop, StrutBottom, 3.4f, StrokeCap.Round)
    drawCircle(Ink, 6.6f, WheelCenter)
    drawCircle(HubcapColor, 2.6f, WheelCenter)
    part(OrColors.DefaultAccent, PlanePaths.wheelSpat)

    part(SkyLight, PlanePaths.wing)
    drawPath(PlanePaths.wingStripe, OrColors.DefaultAccent)
    drawLine(WingShineColor, WingShineStart, WingShineEnd, 1.8f, StrokeCap.Round)
    part(SkyLight, PlanePaths.stabilizer)

    // The propeller, edge on: its blades seem to grow and shrink as they turn.
    drawOval(PropBlurColor, PropBlurTopLeft, PropBlurSize)
    val bladeY = 7f + 17f * abs(cos(sec * 31f))
    val bladeTop = Offset(PropHub.x, PropHub.y - bladeY)
    val bladeBottom = Offset(PropHub.x, PropHub.y + bladeY)
    drawLine(Ink, bladeTop, bladeBottom, 6.4f, StrokeCap.Round)
    drawLine(Color.White, bladeTop, bladeBottom, 3.2f, StrokeCap.Round)
    part(CrownGold, PlanePaths.spinner)
}

/** A paw on the edge of the cockpit, or up and waving. */
private fun DrawScope.drawArm(sec: Float, pilot: JoulePose) {
    val swing = 5f * sin(sec * 13f) * pilot.wave
    drawPaw(
        shoulder = ArmShoulder,
        paw = Offset(lerp(38f, 26f, pilot.wave) + swing, lerp(-14f, -36f, pilot.wave) + 0.12f * swing * swing),
        open = pilot.wave > 0.5f,
    )
}

private val CockpitTopLeft = Offset(35f, -20f)
private val CockpitSize = Size(40f, 10f)
private val PilotCenter = Offset(56f, -38.5f)
private val StrutTop = Offset(27f, 16f)
private val StrutBottom = Offset(25f, 25f)
private val WheelCenter = Offset(24.5f, 27f)
private val WingShineStart = Offset(42f, 6f)
private val WingShineEnd = Offset(38f, 18f)
private val PropHub = Offset(6f, 1f)
private val PropBlurTopLeft = PropHub - Offset(3.4f, 25f)
private val PropBlurSize = Size(6.8f, 50f)
private val ArmShoulder = Offset(42f, -13f)

private val Sky = Color(0xFF3FA7F0)
private val SkyLight = Color(0xFF7CC8FA)
private val SkyDark = Color(0xFF2478BD)
private val WindshieldColor = Color(0xFFBFE6FF)
private val HubcapColor = Color(0xFF8E97A3)
private val BodyShineColor = Color.White.copy(alpha = 0.45f)
private val CowlShineColor = Color.White.copy(alpha = 0.5f)
private val WingShineColor = Color.White.copy(alpha = 0.7f)
private val PropBlurColor = Color.White.copy(alpha = 0.16f)

/** Immutable geometry for the plane, built lazily on first draw so plain-JVM tests stay safe. */
private object PlanePaths {
    val backWing = Path().apply {
        moveTo(20f, -13f)
        cubicTo(16f, -19f, 15f, -25f, 19f, -26f)
        cubicTo(26f, -27f, 33f, -20f, 37f, -13f)
        close()
    }

    val tailFin = Path().apply {
        moveTo(79f, -9f)
        cubicTo(85f, -16f, 86f, -31f, 94f, -33f)
        cubicTo(101f, -34f, 102f, -26f, 100f, -6f)
        close()
    }

    val body = Path().apply {
        moveTo(11f, -11f)
        cubicTo(22f, -17f, 44f, -16f, 62f, -14f)
        cubicTo(78f, -13f, 90f, -10f, 99f, -7f)
        cubicTo(103f, -5f, 103f, -1f, 99f, 1f)
        cubicTo(84f, 9f, 66f, 17f, 40f, 18f)
        cubicTo(25f, 18f, 15f, 16f, 11f, 13f)
        cubicTo(7f, 7f, 7f, -5f, 11f, -11f)
        close()
    }

    private fun clipToBody(other: Path) = Path.combine(PathOperation.Intersect, body, other)
    private fun ovalPath(left: Float, top: Float, width: Float, height: Float) =
        Path().apply { addOval(Rect(left, top, left + width, top + height)) }

    val bodyBellyShade = clipToBody(
        Path().apply {
            moveTo(0f, 9f)
            cubicTo(30f, 14f, 70f, 8f, 104f, -4f)
            lineTo(104f, 22f)
            lineTo(0f, 22f)
            close()
        },
    )

    val bodyWhiteStripe = clipToBody(
        Path().apply {
            moveTo(0f, -4f)
            cubicTo(35f, 0f, 70f, -2f, 104f, -8f)
            lineTo(104f, -4.5f)
            cubicTo(70f, 3f, 35f, 5f, 0f, 1.5f)
            close()
        },
    )

    val bodyShine = clipToBody(ovalPath(24f, -14.5f, 16f, 2.6f))
    val cowlInk = clipToBody(ovalPath(-12f, -20f, 33.6f, 42f))
    val cowlAccent = clipToBody(ovalPath(-12f, -20f, 32f, 42f))
    val cowlShade = clipToBody(ovalPath(-14f, 8f, 33f, 20f))
    val cowlShine = clipToBody(ovalPath(11.5f, -9f, 3.4f, 6f))

    val windshield = Path().apply {
        moveTo(23f, -13.5f)
        cubicTo(23f, -19f, 25f, -23f, 28f, -24f)
        cubicTo(29.5f, -21f, 30.5f, -18f, 31f, -14f)
        close()
    }

    val wheelSpat = Path().apply {
        moveTo(16f, 26f)
        cubicTo(17f, 17f, 31f, 16f, 34f, 26f)
        cubicTo(28f, 23.5f, 22f, 23.5f, 16f, 26f)
        close()
    }

    val wing = Path().apply {
        moveTo(39f, 4f)
        cubicTo(36f, 12f, 33f, 21f, 34f, 27f)
        cubicTo(35f, 33f, 49f, 33f, 54f, 28f)
        cubicTo(60f, 21f, 65f, 12f, 69f, 3f)
        cubicTo(60f, 0f, 47f, 0f, 39f, 4f)
        close()
    }

    val wingStripe = Path.combine(
        PathOperation.Intersect,
        wing,
        Path().apply {
            moveTo(28f, 23f)
            cubicTo(38f, 27f, 50f, 26f, 66f, 20f)
            lineTo(66f, 36f)
            lineTo(28f, 36f)
            close()
        },
    )

    val stabilizer = Path().apply {
        moveTo(80f, -4f)
        cubicTo(88f, -6f, 100f, -3f, 107f, 1f)
        cubicTo(109f, 4f, 101f, 6f, 95f, 5f)
        cubicTo(89f, 4f, 83f, 1f, 80f, -4f)
        close()
    }

    val spinner = Path().apply {
        moveTo(9.5f, -5f)
        cubicTo(3f, -5f, 0f, -1f, 0f, 1f)
        cubicTo(0f, 3f, 3f, 7f, 9.5f, 7f)
        close()
    }
}
