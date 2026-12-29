package dev.digitalducktape.openride.ui.ride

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
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.util.lerp
import dev.digitalducktape.openride.ui.common.drawCrown
import kotlin.math.cos
import kotlin.math.sin

/**
 * What Joule is up to.
 *
 * @property turn 0 looks at the rider, 1 looks to the left.
 * @property wave how far a paw is up.
 * @property blink and [wink] close both eyes, or only one.
 * @property tip how far its crown is raised to the rider.
 */
data class JoulePose(val turn: Float = 0f, val wave: Float = 0f, val blink: Float = 0f, val wink: Float = 0f, val tip: Float = 0f)

/** Per-scene reusable scratch paths for the few shapes that deform each frame (never shared across scenes or eyes in one frame). */
internal class JouleScratch {
    val tongue = Path()
    val lidLeft = Path()
    val lidRight = Path()
    val browLeft = Path()
    val browRight = Path()
    val crown = Path()
}

/**
 * Joule, OpenRide's golden retriever, from the chest up, with the middle of his head at [center]. The head is a ball that turns: everything on it sits at some
 * angle around it, and moves, narrows or goes out of sight as he looks away. He is drawn in units, his head about 35 of them wide.
 *
 * @param crown whether he wears one, which he does for a record.
 * @param lively how much he pants and his ears blow about, down to 0 for sitting still.
 */
internal fun DrawScope.drawJoule(
    center: Offset,
    sec: Float,
    pose: JoulePose,
    crown: Boolean,
    lively: Float = 1f,
    scratch: JouleScratch = JouleScratch(),
) {
    val turned = pose.turn * 1.08f
    val wind = lively * sin(sec * 15f)
    val pant = lively * sin(sec * 12f)
    fun across(angle: Float, depth: Float = 1f) = HEAD * depth * sin(angle - turned)

    translate(center.x, center.y + 0.6f * pant) {
        // The chest, down in the cockpit.
        part(FurLight, JoulePaths.chest)

        fun ear(side: Int) {
            val atX = across(side * 1.35f, 1.02f)
            // Down beside the face, except that the wind has got hold of the one behind.
            val lift = if (side > 0) lerp(-42f, -62f, pose.turn) + 9f * wind else 17f + 5f * wind
            translate(atX, -9.5f) {
                rotate(lift, Offset.Zero) {
                    part(EarGold, JoulePaths.earFlap)
                    drawPath(JoulePaths.earTipShade, EarShadeColor)
                }
            }
        }
        val farEarBehind = pose.turn > 0.3f
        if (farEarBehind) ear(side = -1)

        part(Fur, JoulePaths.head)
        clipPath(JoulePaths.head) {
            drawOval(FurShade, Offset(-20f + 5f * pose.turn, 9f), Size(42f, 16f))
            // The light blaze up between the eyes.
            drawOval(FurLight, Offset(across(0f, 0.95f) - 4.5f, -14f), Size(9f, 24f))
            drawOval(HeadShineColor, Offset(-9f, -16f), Size(12f, 4f))
        }

        val snout = across(0f, 1.12f)
        val narrow = cos(turned)
        // A wide open grin with the tongue out, blown back along the cheek when it looks ahead.
        translate(snout, 0f) {
            drawPath(JoulePaths.mouthOuter, Ink)
            drawPath(JoulePaths.mouthInner, MouthInsideColor)
        }
        val tipX = snout + lerp(0f, 9f, pose.turn) + 0.8f * wind
        val tipY = 21.5f - 2f * pose.turn + 1.3f * pant
        val tongue = scratch.tongue.apply {
            rewind()
            moveTo(snout - 4f, 10f)
            cubicTo(snout - 5f, 16f, tipX - 5f, tipY + 3f, tipX, tipY + 2.4f)
            cubicTo(tipX + 5.4f, tipY + 2f, snout + 5f, 16f, snout + 4f, 10f)
            close()
        }
        part(Tongue, tongue, StrokeThin)
        drawLine(TongueLineColor, Offset(snout, 12f), Offset(lerp(snout, tipX, 0.7f), tipY - 2f), 0.9f, StrokeCap.Round)

        val cheekOffset = 5.2f * narrow + 0.8f
        val leftCheek = Offset(snout - cheekOffset, 6f)
        val rightCheek = Offset(snout + cheekOffset, 6f)
        drawCircle(Ink, 8.3f, leftCheek)
        drawCircle(Ink, 8.3f, rightCheek)
        drawCircle(Cream, 7.2f, leftCheek)
        drawCircle(Cream, 7.2f, rightCheek)

        drawOval(Cream, Offset(snout - 7f, -4f), Size(14f, 13f))
        val whiskerScale = lerp(1f, 0.75f, pose.turn)
        for (i in WhiskerX.indices) {
            val dx = WhiskerX[i] * whiskerScale
            val y = WhiskerY[i]
            drawCircle(FurDark, 0.55f, Offset(snout - dx, y))
            drawCircle(FurDark, 0.55f, Offset(snout + dx, y))
        }

        fun eye(side: Int) {
            val angle = side * 0.49f
            val wide = cos(angle - turned)
            if (wide < 0.25f) return
            val atX = across(angle)
            val atY = -5.3f
            val open = 1 - maxOf(pose.blink, if (side > 0) pose.wink else 0f)
            if (open < 0.3f) {
                // Shut in a smile.
                val lid = (if (side < 0) scratch.lidLeft else scratch.lidRight).apply {
                    rewind()
                    moveTo(atX - 3.6f * wide, atY + 0.8f)
                    quadraticTo(atX, atY - 3.4f, atX + 3.6f * wide, atY + 0.8f)
                }
                drawPath(lid, Ink, style = StrokeEye)
            } else {
                drawOval(Ink, Offset(atX - 4.1f * wide, atY - 5.2f * open), Size(8.2f * wide, 10.4f * open))
                drawOval(IrisColor, Offset(atX - 2.9f * wide, atY - 0.8f * open), Size(5.8f * wide, 5.2f * open))
                drawCircle(Color.White, 1.8f * open, Offset(atX - 1.1f * wide, atY - 2.1f * open))
                drawCircle(Color.White, 0.7f * open, Offset(atX + 1.3f * wide, atY + 1.7f * open))
            }
            val brow = (if (side < 0) scratch.browLeft else scratch.browRight).apply {
                rewind()
                moveTo(atX - 3f * wide, atY - 7.4f - 0.8f * pose.wave)
                quadraticTo(atX + side, atY - 9.8f - 1.6f * pose.wave, atX + 3.2f * wide, atY - 7.4f - 0.4f * pose.wave)
            }
            drawPath(brow, FurDark, style = StrokeEye)
        }
        eye(-1)
        eye(1)

        val nose = across(0f, 1.62f)
        translate(nose, 0f) {
            part(Ink, JoulePaths.nose, StrokeNose)
        }
        drawOval(NoseShineColor, Offset(nose - 2.6f, -4f), Size(3.2f, 1.5f))

        if (!farEarBehind) ear(side = -1)
        ear(side = 1)
        if (crown) {
            translate(-10f - 2f * pose.turn, -30.5f - 5f * pose.tip) {
                rotate(5f + 3f * wind - 24f * pose.tip, CrownPivot) {
                    drawCrown(20f, flop = 0.05f * wind, scratch = scratch.crown)
                }
            }
        }
    }
}

/** One of his paws, on an arm from [shoulder]. An [open] one shows its pads, as he waves. */
fun DrawScope.drawPaw(shoulder: Offset, paw: Offset, open: Boolean) {
    drawLine(Ink, shoulder, paw, 11f, StrokeCap.Round)
    drawLine(Fur, shoulder, paw, 7.6f, StrokeCap.Round)
    drawCircle(Ink, 7.5f, paw)
    drawCircle(FurLight, 5.8f, paw)
    if (open) {
        drawOval(PadPink, paw + Offset(-2.4f, 0f), Size(4.8f, 3.6f))
        drawCircle(PadPink, 1.15f, paw + Offset(-3.2f, -1.4f))
        drawCircle(PadPink, 1.15f, paw + Offset(0f, -3f))
        drawCircle(PadPink, 1.15f, paw + Offset(3.2f, -1.4f))
    } else {
        drawLine(FurDark, paw + Offset(-1.7f, 1.6f), paw + Offset(-1.7f, 4.4f), 1f, StrokeCap.Round)
        drawLine(FurDark, paw + Offset(1.7f, 1.6f), paw + Offset(1.7f, 4.4f), 1f, StrokeCap.Round)
    }
}

private const val HEAD = 17f
private val CrownPivot = Offset(10f, 14f)
private val WhiskerX = floatArrayOf(5f, 7.4f, 6f)
private val WhiskerY = floatArrayOf(6f, 7.6f, 9.2f)

internal val Ink = Color(0xFF0B0D10)
internal val LimeDark = Color(0xFF93BF22)
private val Fur = Color(0xFFEDAE4B)
private val FurLight = Color(0xFFF8CF85)
private val FurShade = Color(0xFFDB9636)
private val FurDark = Color(0xFFC47A26)
private val EarGold = Color(0xFFDD9A38)
private val EarShadeColor = FurDark.copy(alpha = 0.55f)
private val HeadShineColor = Color.White.copy(alpha = 0.25f)
private val NoseShineColor = Color.White.copy(alpha = 0.8f)
private val MouthInsideColor = Color(0xFF8C2F39)
private val TongueLineColor = Color(0xFFD9566B)
private val IrisColor = Color(0xFF6B3D18)
private val Cream = Color(0xFFFFEBC8)
private val Tongue = Color(0xFFFF8093)
private val PadPink = Color(0xFFD98C7A)

internal val StrokeDefault = Stroke(3.8f, join = StrokeJoin.Round)
private val StrokeThin = Stroke(2.2f, join = StrokeJoin.Round)
private val StrokeNose = Stroke(1.2f, join = StrokeJoin.Round)
private val StrokeEye = Stroke(1.7f, cap = StrokeCap.Round)

/** Immutable geometry for Joule, built lazily on first draw so plain-JVM tests never touch android.graphics.Path. */
private object JoulePaths {
    val chest = Path().apply {
        moveTo(-12f, 8f)
        cubicTo(-16f, 14f, -18f, 20f, -14f, 21f)
        cubicTo(-18f, 25f, -15f, 29f, -11f, 31f)
        lineTo(13f, 31f)
        cubicTo(18f, 28f, 19f, 23f, 15f, 21f)
        cubicTo(19f, 18f, 17f, 12f, 13f, 8f)
        close()
    }

    val earFlap = Path().apply {
        moveTo(-3.5f, -3.5f)
        cubicTo(-8f, 3f, -9f, 12f, -6.5f, 16f)
        cubicTo(-7f, 19f, -4.5f, 20.5f, -2.5f, 19.5f)
        cubicTo(-1f, 23f, 2.5f, 22.5f, 3f, 19.5f)
        cubicTo(8f, 16f, 8.5f, 4f, 4.5f, -3.5f)
        close()
    }

    val earTipShade = Path.combine(
        PathOperation.Intersect,
        earFlap,
        Path().apply { addOval(Rect(-9f, 11f, 9f, 27f)) },
    )

    val head = Path().apply {
        moveTo(0f, -HEAD)
        cubicTo(11f, -HEAD - 0.5f, 17.5f, -10f, 17.5f, -1f)
        cubicTo(17.5f, 4f, 20.5f, 8f, 18f, 12f)
        cubicTo(13f, 17f, 6f, 18f, 0f, 18f)
        cubicTo(-6f, 18f, -13f, 17f, -18f, 12f)
        cubicTo(-20.5f, 8f, -17.5f, 4f, -17.5f, -1f)
        cubicTo(-17.5f, -10f, -11f, -HEAD - 0.5f, 0f, -HEAD)
        close()
    }

    val mouthOuter = Path().apply {
        moveTo(-9f, 7f)
        cubicTo(-8f, 21f, 8f, 21f, 9f, 7f)
        close()
    }

    val mouthInner = Path().apply {
        moveTo(-7.4f, 7f)
        cubicTo(-6.6f, 18.6f, 6.6f, 18.6f, 7.4f, 7f)
        close()
    }

    val nose = Path().apply {
        moveTo(-4.4f, -3f)
        cubicTo(-4f, -5.4f, 4f, -5.4f, 4.4f, -3f)
        cubicTo(4.4f, 0f, 1.4f, 2.4f, 0f, 2.4f)
        cubicTo(-1.4f, 2.4f, -4.4f, 0f, -4.4f, -3f)
        close()
    }
}

/** One piece with a dark line around it. */
internal fun DrawScope.part(color: Color, shape: Path, stroke: Stroke = StrokeDefault) {
    drawPath(shape, Ink, style = stroke)
    drawPath(shape, color)
}
