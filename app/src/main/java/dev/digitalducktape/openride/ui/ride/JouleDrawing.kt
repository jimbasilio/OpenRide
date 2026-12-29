package dev.digitalducktape.openride.ui.ride

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.util.lerp
import dev.digitalducktape.openride.core.ride.Cheer.Mood
import dev.digitalducktape.openride.ui.common.CrownGold
import dev.digitalducktape.openride.ui.designsystem.OrColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

// Everything about Joule is made of jelly: it pops up too far and settles, and gives when it is hit.
// Drawn in units, with the edge he pops up from at y = 0 and his middle at x = 0.

/** From 0 to 1 and back, over [ease] seconds at each end. */
internal fun during(sec: Float, from: Float, to: Float, ease: Float = 0.3f): Float =
    minOf((sec - from) / ease, (to - sec) / ease).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/** How far up something is that pops up at [from], a little too far at first, and ducks at [to]. */
private fun popped(sec: Float, from: Float, to: Float): Float {
    val t = ((sec - from) / 0.45f).coerceIn(0f, 1f) - 1
    val down = ((sec - to) / 0.4f).coerceIn(0f, 1f)
    return (1 + 2.9f * t * t * t + 1.9f * t * t) * (1 - down * down)
}

/** How jelly shakes [since] seconds after it was hit: squashed first, then back and forth, less and less. */
private fun jelly(since: Float, speed: Float = 20f, fade: Float = 5.5f): Float =
    if (since < 0) 0f else exp(-fade * since) * sin(since * speed)

/** The kibble of one [act]: when each piece leaves the machine and where in the bowl it lands. */
internal class Feeding(act: Act, private val narrow: Boolean) {
    class Piece(val at: Float, val x: Float, val size: Float)

    /** One for each kilojoule as it is earned, and a treat with a cheer. A record is one that hardly fits through the door. */
    val pieces: List<Piece> = when (act.kind) {
        Act.Kind.SNACK -> List(act.snack.coerceAtMost(MOST_SNACKS)) { i -> Piece(0.3f + SNACK_GAP * i, Landing[(act.from.kj + i) % Landing.size], KIBBLE) }
        Act.Kind.CHEER -> when (act.cheer?.mood) {
            Mood.EAGER -> listOf(Piece(1.5f, 0f, KIBBLE))
            Mood.WILD -> listOf(Piece(2.1f, 0f, 7.5f))
            else -> List(9) { i -> Piece(if (i < 3) 1.1f + 0.32f * i else 1.8f + 0.075f * i, Landing[i % Landing.size], KIBBLE) }
        }
        else -> emptyList()
    }
    val giant: Piece? = pieces.firstOrNull().takeIf { act.cheer?.mood == Mood.WILD }

    /** When [piece] lands in the bowl. A big one takes its time. */
    fun lands(piece: Piece): Float = piece.at + if (piece === giant) ROLL * 2.4f + FALL else ROLL + FALL

    /** How much of it has landed, from 0 to 1. */
    fun landed(sec: Float): Float = if (pieces.isEmpty()) 1f else pieces.count { sec >= lands(it) } / pieces.size.toFloat()

    /** How squashed the bowl is by what fell in it. */
    fun squash(sec: Float): Float =
        pieces.fold(0f) { sum, it -> sum + (if (it === giant) 0.34f else 0.07f) * jelly(sec - lands(it)) }.coerceIn(-0.3f, 0.34f)

    /** How far the machine bulges as a piece squeezes out. */
    fun bulge(sec: Float): Float = pieces.fold(0f) { most, it ->
        val before = (sec - it.at + if (it === giant) 1f else 0.18f) / if (it === giant) 1f else 0.18f
        maxOf(most, if (before in 0f..1f) before * before else jelly(sec - it.at + 0.08f, speed = 26f).coerceAtLeast(0f) * 0.8f)
    }

    /** Calls [onPlaced] for each piece currently in flight with its position, size, and rotation. */
    inline fun forEachInFlight(sec: Float, top: Float, onPlaced: (at: Offset, size: Float, turned: Float) -> Unit) {
        val bowlBaseX = if (narrow) 0f else BOWL_X
        for (i in pieces.indices) {
            val piece = pieces[i]
            val roll = if (piece === giant) ROLL * 2.4f else ROLL
            val t = sec - piece.at
            if (t < 0 || t >= roll + FALL) continue
            val bowlX = bowlBaseX + piece.x
            when {
                narrow -> {
                    val p = t / (roll + FALL)
                    onPlaced(Offset(bowlX, lerp(-95f, top, p * p)), piece.size, t * 300f)
                }
                t < roll -> {
                    // Down the slide, faster and faster.
                    val u = (t / roll).let { it * it * 0.75f + it * 0.25f }
                    val a = lerpOffset(SlideTop, SlideBend, u)
                    val b = lerpOffset(SlideBend, SlideLip, u)
                    onPlaced(lerpOffset(a, b, u) - Offset(0f, piece.size), piece.size, u * 420f)
                }
                else -> {
                    val fall = ((t - roll) / FALL).coerceIn(0f, 1f)
                    val lipX = SlideLip.x
                    val lipY = SlideLip.y - piece.size
                    onPlaced(
                        Offset(lerp(lipX, bowlX, fall), lerp(lipY, top, fall * fall) - 24f * fall * (1 - fall)),
                        piece.size,
                        420f + fall * 260f,
                    )
                }
            }
        }
    }
}

private fun lerpOffset(a: Offset, b: Offset, t: Float) = Offset(lerp(a.x, b.x, t), lerp(a.y, b.y, t))

/** When he has seen enough of his bowl and turns to the rider. */
private val Act.party: Float get() = if (cheer?.mood == Mood.WILD) 3.3f else 3.2f

/** How he looks and what he does at [sec] into [act]: at his bowl while it fills, then at the rider. */
internal fun joulePose(sec: Float, act: Act): JoulePose {
    val end = act.length - 0.5f
    fun blink(at: Float) = during(sec, at, at + 0.16f, 0.07f)
    return when (act.kind) {
        Act.Kind.ARRIVE -> JoulePose(blink = blink(0.8f), wave = if (act.cheer == null) 0f else during(sec, 1f, end))
        Act.Kind.BLINK -> JoulePose(blink = blink(0.2f))
        Act.Kind.SNACK -> JoulePose(turn = 0.92f * during(sec, 0.1f, end), blink = blink(end - 0.1f))
        Act.Kind.CHEER -> {
            val mood = act.cheer?.mood
            val trick = if (mood == Mood.HAPPY) act.number % 3 else -1
            JoulePose(
                turn = 0.92f * if (mood == Mood.EAGER) maxOf(during(sec, 0.9f, 2.6f), during(sec, 3.7f, 4.7f)) else during(sec, 0.9f, act.party),
                wave = if (mood == Mood.WILD || trick == 0) during(sec, act.party + 0.1f, end) else 0f,
                blink = maxOf(blink(0.75f), blink(act.party - 0.1f), blink(end - 0.3f)),
                wink = if (trick == 1) during(sec, act.party + 0.6f, act.party + 1.3f, 0.1f) else 0f,
            )
        }
    }
}

/** [act] at [sec]. Beside a class ([narrow]) he stands behind his bowl instead of next to it, and only for as long as it takes. */
internal fun DrawScope.drawAct(
    sec: Float,
    act: Act,
    feeding: Feeding,
    name: TextLayoutResult,
    unit: Float,
    narrow: Boolean,
    scratch: JouleScratch = JouleScratch(),
) {
    // When things pop up and duck again; long ago and never if he is here to stay.
    val arrives = narrow || act.kind == Act.Kind.ARRIVE
    val out = if (narrow) act.length - 0.55f else NEVER
    fun up(from: Float, to: Float = out) = popped(sec, if (arrives) from else -NEVER, to)
    fun wobble(from: Float) = if (arrives) jelly(sec - from - 0.3f, speed = 17f) else 0f

    val bowlX = if (narrow) 0f else BOWL_X
    val newBowl = act.from.bigger != act.to.bigger
    val start = if (newBowl) act.to.full else act.from.full
    val full = lerp(start, act.to.full, feeding.landed(sec))
    val top = MOUTH - 7f * ((full - 0.8f) / 0.2f).coerceIn(0f, 1.2f)
    withTransform({ translate(0f, if (narrow) -17f else 0f) }) {
        // Behind it, he waits for the bowl to hide the rest of him.
        val at = if (narrow) 0.45f else 0.2f
        drawVisitor(sec, act, up(at, out - 0.1f), wobble(at), hold = up(at - 0.2f), behindBowl = narrow, scratch = scratch)
    }
    if (!narrow) drawFeeder(sec, feeding, up(0.1f), wobble(0.15f))
    val bowlAt = if (narrow) 0f else 0.45f
    val drop = 32f * (1 - if (newBowl) popped(sec, 0f, NEVER) else up(bowlAt, out + 0.1f))
    val squash = feeding.squash(sec) + 0.14f * if (newBowl) jelly(sec - 0.3f, speed = 17f) else wobble(bowlAt)
    val nervous = if (act.cheer?.mood == Mood.EAGER) 3f * during(sec, 1.2f, act.length - 0.5f) * sin(sec * 19f) else 0f
    val scale = if (act.to.bigger) 1.1f else 1f
    withTransform({
        translate(bowlX, drop)
        rotate(nervous, Offset.Zero)
        scale(scale * (1 + 0.6f * squash), scale * (1 - squash), Offset.Zero)
    }) {
        drawBowl(full, act.to.bigger, name, unit) {
            withTransform({ translate(-bowlX, -drop) }) {
                feeding.forEachInFlight(sec, top) { at, size, turned -> kibble(at, size, turned, stretch = 0.12f) }
            }
        }
    }
    feeding.giant?.let { drawSpill(sec - feeding.lands(it), bowlX) }
}

private fun DrawScope.drawVisitor(
    sec: Float,
    act: Act,
    up: Float,
    wobble: Float,
    hold: Float,
    behindBowl: Boolean,
    scratch: JouleScratch,
) {
    val pose = joulePose(sec, act)
    val mood = act.cheer?.mood
    val trick = if (act.kind == Act.Kind.CHEER && mood == Mood.HAPPY) act.number % 3 else -1
    val end = act.length - 0.6f
    // Hops on every third cheer and for a record, and a wobble whenever he lands.
    val hops = if (mood == Mood.WILD || trick == 2) during(sec, act.party, end - 0.3f, 0.1f) else 0f
    val hop = hops * abs(sin((sec - act.party) * PI.toFloat() / 0.45f))
    // A happy little bob for every piece.
    val bob = if (act.kind == Act.Kind.SNACK) 0.06f * jelly(sec - 1f, speed = 15f) else 0f
    val eager = if (mood == Mood.EAGER) during(sec, 1.2f, end) else 0f
    val squash = 0.16f * wobble + bob + hops * (0.05f - 0.12f * hop)
    val tilt = 11f * during(sec, act.party + 0.3f, end - 0.4f) * if (trick == 1) 1f else if (act.kind == Act.Kind.CHEER) 0.3f * sin(sec * 7f) else 0f
    withTransform({
        translate(0.7f * eager * sin(sec * 31f), 50f * (1 - up) - 6f * hop)
        scale(1 + 0.7f * squash, 1 - squash, Offset.Zero)
        rotate(tilt, VisitorPivot)
    }) { drawJoule(VisitorHeadCenter, sec, pose, crown = false, lively = during(sec, 0f, act.length, 0.2f), scratch = scratch) }

    if (behindBowl && pose.wave < 0.1f) return
    // His paws have hold of the edge before the rest of him is up. For a record both go up.
    val low = 12f * (1 - hold)
    val tap = 2.5f * abs(sin(sec * 11f)) * eager
    for (idx in 0..1) {
        val side = if (idx == 0) -1 else 1
        val wave = if (side > 0 || mood == Mood.WILD) pose.wave else 0f
        val swing = 4.5f * sin(sec * 13f + side) * wave
        drawPaw(
            Offset(side * (16f + 2f * wave), 9f + low - 6f * wave),
            Offset(side * (14f + 12f * wave) + swing, -2.5f + low - 24f * wave + 0.12f * swing * swing - if (side > 0) tap else 0f),
            open = wave > 0.5f,
        )
    }
}

/** His bowl, filled to [fill], with [falling] behind its front as it drops in. */
private fun DrawScope.drawBowl(fill: Float, bigger: Boolean, name: TextLayoutResult, unit: Float, falling: () -> Unit) {
    drawOval(Ink, BowlMouthOuterTopLeft, BowlMouthOuterSize)
    drawOval(BowlInsideColor, BowlMouthTopLeft, BowlMouthSize)
    // Down in the bowl at first, then level with the rim, then a heap.
    val level = MOUTH + 7.5f * (1 - fill / 0.8f).coerceAtLeast(0f)
    val heap = 7f * ((fill - 0.8f) / 0.2f).coerceIn(0f, 1.2f)
    if (fill > 0.02f) {
        drawOval(KibbleDark, Offset(-21f, level - 3.5f), BowlKibbleBaseSize)
        Heap.forEachIndexed { i, (x, y) -> kibble(Offset(x, level + 1f - heap * y - if (i % 2 == 0) 1.6f else 0f), KIBBLE, i * 50f, light = i % 2 == 1) }
    }
    falling()
    val color = if (bigger) CrownGold else OrColors.DefaultAccent
    part(color, VisitPaths.bowlFront)
    drawPath(VisitPaths.bowlBottomShade, if (bigger) BowlGoldShade else LimeDark)
    // The light on its rim (strictly inside bowlFront).
    drawPath(VisitPaths.bowlRim, RimHighlightColor, style = RimStroke)
    if (fill > 1.05f) Over.forEachIndexed { i, (x, y) -> kibble(Offset(x, MOUTH + y), KIBBLE, i * 70f, light = i % 2 == 0) }
    withTransform({ scale(1 / unit, 1 / unit, Offset.Zero) }) {
        drawText(name, topLeft = Offset(-name.size.width / 2f, -5.6f * unit - name.size.height / 2f))
    }
}

/**
 * The kilojoules coming out of the bowl. Each piece sends up its own [one] as it lands, which grows, floats up and
 * pops; when they come fast there is a stream of them. A cheer sends up hearts, and then the ride's [total].
 */
internal fun DrawScope.drawCount(sec: Float, act: Act, feeding: Feeding, one: TextLayoutResult, total: TextLayoutResult?, unit: Float) {
    val cheers = act.kind == Act.Kind.CHEER
    if (cheers && act.cheer?.mood != Mood.HAPPY) return
    feeding.pieces.forEachIndexed { i, piece ->
        val t = (sec - feeding.lands(piece)) / (0.85f + 0.1f * (i % 3))
        val rise = 1 - (1 - t) * (1 - t)
        val column = if (cheers) Columns[i % Columns.size] else Columns[(act.from.kj + i) % Columns.size] * 0.6f
        val at = Offset(BOWL_X + column * (0.5f + 0.5f * rise), MOUTH - 4f - 24f * rise)
        bubble(t, at, reach = 6f, popAt = 0.8f, sparks = 5) { shown ->
            if (cheers) heart(shown) else drawBubbleText(one, unit, shown)
        }
    }
    if (cheers && total != null) {
        val t = (sec - feeding.pieces.maxOf(feeding::lands) - 0.55f) / 1.7f
        val rise = 1 - (1 - (t / 0.3f).coerceIn(0f, 1f)).let { it * it * it }
        bubble(t, Offset(BOWL_X, MOUTH - 2f - 22f * rise - 1.2f * sin(sec * 5f) * rise), reach = total.size.width / unit * 0.55f, popAt = 0.9f, sparks = 11) { shown ->
            drawBubbleText(total, unit, shown)
        }
    }
}

private fun DrawScope.drawBubbleText(text: TextLayoutResult, unit: Float, shown: Float) {
    withTransform({ scale(1 / unit, 1 / unit, Offset.Zero) }) {
        drawText(text, topLeft = Offset(-text.size.width / 2f, -text.size.height / 2f), alpha = shown)
    }
}

private fun DrawScope.heart(shown: Float) = drawPath(VisitPaths.heart, HeartColor.copy(alpha = shown))

/** Something that swells up a little too far, settles, and pops like a soap bubble, [t] from 0 to 1. [draw] is told how visible it is. */
private inline fun DrawScope.bubble(t: Float, at: Offset, reach: Float, popAt: Float, sparks: Int, draw: DrawScope.(Float) -> Unit) {
    if (t !in 0f..1f) return
    val grown = (t / (popAt * 0.4f)).coerceIn(0f, 1f) - 1
    val pop = ((t - popAt) / (1 - popAt)).coerceIn(0f, 1f)
    val size = (0.25f + 0.75f * (1 + 2.7f * grown * grown * grown + 1.7f * grown * grown)) * (1 + 0.5f * pop)
    withTransform({
        translate(at.x, at.y)
        scale(size, size, Offset.Zero)
    }) { draw((t / (popAt * 0.25f)).coerceIn(0f, 1f) * (1 - pop)) }
    if (pop <= 0f) return
    val sparkColor = CrownGold.copy(alpha = 1 - pop)
    val from = reach * (0.7f + 0.6f * pop)
    val to = from + reach * 0.35f * (1 - pop)
    repeat(sparks) { i ->
        val turn = 2 * PI.toFloat() * (i + 0.3f) / sparks
        val way = Offset(cos(turn), 0.75f * sin(turn))
        drawLine(sparkColor, at + way * from, at + way * to, 1.1f, StrokeCap.Round)
    }
}

private class SpillSeed(val fromX: Float, val speedX: Float, val speedY: Float)

private val SpillSeeds: List<SpillSeed> = Random(7).let { random ->
    List(16) {
        val fromX = random.nextFloat() * 36f - 18f
        val speedX = fromX * 1.6f + random.nextFloat() * 30f - 15f
        val speedY = 50f + random.nextFloat() * 45f
        SpillSeed(fromX, speedX, speedY)
    }
}

/** What the big one knocks out of the bowl [since] it landed: up, down on the edge, a few bounces and away. */
private fun DrawScope.drawSpill(since: Float, bowlX: Float) {
    if (since !in 0f..2.4f) return
    val gone = ((since - 1.8f) / 0.5f).coerceIn(0f, 1f)
    if (gone >= 1f) return
    val kibbleSize = KIBBLE * (1 - gone)
    for (i in SpillSeeds.indices) {
        val seed = SpillSeeds[i]
        var speedY = seed.speedY
        var height = 21f
        var t = since
        // Each bounce is half as fast as the last.
        for (bounce in 0..2) {
            val lands = (speedY + sqrt(speedY * speedY + 2 * GRAVITY * height)) / GRAVITY
            if (t < lands) break
            t -= lands
            speedY = (speedY + GRAVITY * 0.05f) * 0.5f
            height = 0f
        }
        val y = (height + speedY * t - GRAVITY * t * t / 2).coerceAtLeast(0f)
        kibble(Offset(bowlX + seed.fromX + seed.speedX * since * 0.8f, -y - 2.4f), kibbleSize, since * 400f + i * 40f, light = i % 2 == 0)
    }
}

/** A gumball machine for kibble, with a slide down to the bowl. */
private fun DrawScope.drawFeeder(sec: Float, feeding: Feeding, up: Float, wobble: Float) {
    val bulge = feeding.bulge(sec)
    val strain = if (feeding.giant != null) during(sec, 1.1f, 2.15f, 0.2f) * sin(sec * 48f) else 0f
    val squash = 0.16f * wobble
    withTransform({
        translate(FEEDER_X + 0.7f * strain, 60f * (1 - up))
        scale(1 + 0.6f * squash, 1 - squash, Offset.Zero)
    }) {
        drawPath(VisitPaths.feederSlide, Ink, style = SlideOuterStroke)
        drawPath(VisitPaths.feederSlide, CrownGold, style = SlideInnerStroke)

        // The jar, and the kibble in it that shakes as some of it leaves.
        val jarY = -38.5f - 1.5f * bulge
        translate(0f, jarY) {
            drawCircle(Ink, 13.9f, Offset.Zero)
            drawCircle(JarGlassColor, 12f, Offset.Zero)
            clipPath(VisitPaths.jarInside) {
                Jar.forEachIndexed { i, (x, y) ->
                    kibble(Offset(x + 0.8f * bulge * sin(sec * 40f + i), y - bulge * abs(cos(sec * 33f + i))), 3.1f, i * 60f, light = i % 3 == 0)
                }
            }
            drawArc(Color.White, 190f, 55f, useCenter = false, topLeft = JarShineTopLeft, size = JarShineSize, style = JarShineStroke)
        }
        // The lid jumps when a big one gets out.
        val lid = feeding.giant?.let { 9f * during(sec, it.at, it.at + 0.5f, 0.22f) } ?: (1.6f * bulge)
        withTransform({
            translate(0f, jarY - 11f - lid)
            rotate(lid * 2f, Offset.Zero)
        }) {
            part(OrColors.DefaultAccent, VisitPaths.feederLid)
        }

        // Its belly, which is where a piece squeezes through.
        withTransform({ scale(1 + 0.13f * bulge, 1 - 0.05f * bulge, Offset.Zero) }) {
            part(MachineBlue, VisitPaths.feederBelly)
            drawPath(VisitPaths.feederBellyShade, MachineDark)
            drawLine(BellyHighlightColor, BellyHighlightStart, BellyHighlightEnd, 2f, StrokeCap.Round)
            drawCircle(Ink, 6.6f, CrankCenter)
            drawCircle(CrownGold, 4.9f, CrankCenter)
            val turned = feeding.pieces.fold(0f) { sum, it -> sum + ((sec - it.at + 0.2f) / 0.3f).coerceIn(0f, 1f) } * 1.4f + 0.5f
            val handle = Offset(cos(turned), sin(turned)) * 4.6f
            drawLine(Ink, CrankCenter - handle, CrankCenter + handle, 2.4f, StrokeCap.Round)
        }
        val open = 1 + 0.35f * bulge
        drawOval(Ink, DoorCenter - Offset(4.8f, 5.4f) * open, Size(9.6f, 10.8f) * open)
        drawOval(DoorInsideColor, DoorCenter - Offset(3f, 3.6f) * open, Size(6f, 7.2f) * open)
    }
}

/** A piece of kibble, longer than wide while it moves ([stretch]), which shows as it rolls. */
private fun DrawScope.kibble(at: Offset, size: Float, turned: Float, light: Boolean = false, stretch: Float = 0.06f) = withTransform({
    translate(at.x, at.y)
    rotate(turned, Offset.Zero)
}) {
    val halfW = size * (1 + stretch)
    val halfH = size * (1 - stretch)
    drawOval(Ink, Offset(-halfW - 0.9f, -halfH - 0.9f), Size(2 * halfW + 1.8f, 2 * halfH + 1.8f))
    drawOval(if (light) KibbleLight else Kibble, Offset(-halfW, -halfH), Size(2 * halfW, 2 * halfH))
    drawCircle(KibbleShine, 0.24f * size, Offset(-0.35f * halfW, -0.4f * halfH))
}

/** A few that come together roll out one by one; any more would take too long. */
internal const val MOST_SNACKS = 6
internal const val SNACK_GAP = 0.2f
private const val NEVER = 1_000f
private const val BOWL_X = -57f
private const val FEEDER_X = -104f

/** The middle of the bowl's opening. */
private const val MOUTH = -17.5f
private const val KIBBLE = 2.9f
private const val ROLL = 0.3f
private const val FALL = 0.34f
private const val GRAVITY = 190f

private val VisitorPivot = Offset(0f, -8f)
private val VisitorHeadCenter = Offset(0f, -28.5f)
private val BowlMouthOuterTopLeft = Offset(-27f, MOUTH - 7.5f)
private val BowlMouthOuterSize = Size(54f, 15f)
private val BowlMouthTopLeft = Offset(-25f, MOUTH - 5.5f)
private val BowlMouthSize = Size(50f, 11f)
private val BowlKibbleBaseSize = Size(42f, 9f)
private val JarShineTopLeft = Offset(-9.2f, -9.2f)
private val JarShineSize = Size(18.4f, 18.4f)
private val BellyHighlightStart = Offset(-9.5f, -17f)
private val BellyHighlightEnd = Offset(-11.5f, -8f)
private val CrankCenter = Offset(0f, -12f)
private val SlideTop = Offset(FEEDER_X + 11f, -25f)
private val SlideBend = Offset(FEEDER_X + 20f, -18f)
private val SlideLip = Offset(FEEDER_X + 29f, -23.5f)
private val DoorCenter = SlideTop - Offset(FEEDER_X + 2.5f, 4f)
private val Landing = listOf(-5f, 6f, 0f, 11f, -10f, 3f, -13f, 8f)

/** Where the numbers go up, spread out so that a stream of them stays readable. */
private val Columns = listOf(-4f, 15f, -19f, 6f, 23f, -12f)

/** Across the bowl, and how far up the heap. */
private val Heap = listOf(-17f to 0f, 17f to 0f, -12f to 0.35f, 12f to 0.35f, -6f to 0.3f, 6f to 0.3f, 0f to 0.2f, -8f to 0.85f, 8f to 0.85f, 0f to 1.25f, -4f to 0.8f, 4f to 0.75f)

/** What hangs over the rim once it runs over. */
private val Over = listOf(-19f to 3.5f, -13f to 6f, 16f to 5f, 21f to 2f, 4f to 6.8f)
private val Jar = listOf(-9f to 6f, -4f to 8f, 2f to 9f, 7f to 7f, -7f to 1f, -1f to 3f, 5f to 2f, 10f to 1.5f, -3.5f to -2.5f, 2.5f to -2.5f)

private val RimStroke = Stroke(1.1f, cap = StrokeCap.Round)
private val SlideOuterStroke = Stroke(8.6f, cap = StrokeCap.Round)
private val SlideInnerStroke = Stroke(5f, cap = StrokeCap.Round)
private val JarShineStroke = Stroke(1.8f, cap = StrokeCap.Round)

private val Kibble = Color(0xFFB0682C)
private val KibbleLight = Color(0xFFCB8440)
private val KibbleDark = Color(0xFF6E3D17)
private val KibbleShine = Color(0xFFE9B27A)
private val MachineBlue = Color(0xFF3FA7F0)
private val MachineDark = Color(0xFF2478BD)
private val BowlInsideColor = Color(0xFF4A5D12)
private val BowlGoldShade = Color(0xFFD9A021)
private val RimHighlightColor = Color.White.copy(alpha = 0.55f)
private val BellyHighlightColor = Color.White.copy(alpha = 0.5f)
private val JarGlassColor = Color(0xFFD9EFFB)
private val DoorInsideColor = Color(0xFF3A2413)
private val HeartColor = Color(0xFFFF6B81)

/** Immutable geometry for the bowl, feeder, and hearts, built lazily on first draw so plain-JVM tests stay safe. */
private object VisitPaths {
    val bowlFront = Path().apply {
        moveTo(-25f, MOUTH)
        cubicTo(-22f, MOUTH + 7.4f, 22f, MOUTH + 7.4f, 25f, MOUTH)
        cubicTo(26f, -11f, 28f, -5f, 29.5f, -1f)
        cubicTo(29.5f, 1f, 27f, 1f, 26f, 1f)
        lineTo(-26f, 1f)
        cubicTo(-27f, 1f, -29.5f, 1f, -29.5f, -1f)
        cubicTo(-28f, -5f, -26f, -11f, -25f, MOUTH)
        close()
    }

    val bowlBottomShade = Path.combine(
        PathOperation.Intersect,
        bowlFront,
        Path().apply {
            moveTo(-30f, -2.4f)
            cubicTo(-12f, 0.4f, 12f, 0.4f, 30f, -2.4f)
            lineTo(30f, 2f)
            lineTo(-30f, 2f)
            close()
        },
    )

    val bowlRim = Path().apply {
        moveTo(-23.5f, MOUTH + 2.4f)
        cubicTo(-20f, MOUTH + 8.6f, 20f, MOUTH + 8.6f, 23.5f, MOUTH + 2.4f)
    }

    val feederSlide = Path().apply {
        val at = Offset(FEEDER_X, 0f)
        (SlideTop - at).let { moveTo(it.x - 3f, it.y) }
        quadraticTo((SlideBend - at).x, (SlideBend - at).y, (SlideLip - at).x, (SlideLip - at).y)
    }

    val jarInside = Path().apply { addOval(Rect(Offset.Zero, 12f)) }

    val feederLid = Path().apply {
        moveTo(-9f, 1.5f)
        cubicTo(-8f, -4.5f, 8f, -4.5f, 9f, 1.5f)
        close()
    }

    val feederBelly = Path().apply {
        moveTo(-9f, -28f)
        cubicTo(-10f, -20f, -17f, -14f, -15f, 1.5f)
        lineTo(15f, 1.5f)
        cubicTo(17f, -14f, 10f, -20f, 9f, -28f)
        close()
    }

    val feederBellyShade = Path.combine(
        PathOperation.Intersect,
        feederBelly,
        Path().apply { addOval(Rect(-20f, -5f, 20f, 7f)) },
    )

    val heart = Path().apply {
        moveTo(0f, 3.6f)
        cubicTo(-6.5f, -1f, -3.4f, -5.2f, 0f, -2f)
        cubicTo(3.4f, -5.2f, 6.5f, -1f, 0f, 3.6f)
        close()
    }
}
