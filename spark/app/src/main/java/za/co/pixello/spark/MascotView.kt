package za.co.pixello.spark

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Spark: an orange blob with wavy ribbon rays that stream in the wind as she moves,
 * big googly eyes with real wobble physics, eyebrows, a mouth, and little idle tricks.
 * Everything is drawn in code, so no image files are needed.
 *
 * The character sheet (tools/render_sheet.py) is a Python copy of this drawing code:
 * change one, change the other.
 */
class MascotView(ctx: Context) : View(ctx) {

    enum class Mood { IDLE, THINKING, TALKING, HAPPY, SURPRISED, WINK, LOVE, LAUGH, SLEEPY, GRUMPY, DIZZY, SPIN }

    companion object {
        /** On-screen size compared with the first version (0.85 = 15% smaller). */
        const val SCALE = 0.85f

        /** What a single tap cycles through, in order. */
        val TAP_EMOTES = listOf(
            Mood.HAPPY, Mood.WINK, Mood.LOVE, Mood.LAUGH, Mood.SURPRISED,
            Mood.DIZZY, Mood.SPIN, Mood.SLEEPY, Mood.GRUMPY
        )

        fun emoteLength(m: Mood): Float = when (m) {
            Mood.HAPPY -> 1.6f
            Mood.WINK -> 1.4f
            Mood.LOVE -> 2.6f
            Mood.LAUGH -> 2.2f
            Mood.SURPRISED -> 1.6f
            Mood.DIZZY -> 2.6f
            Mood.SPIN -> 1.1f
            Mood.SLEEPY -> 3.2f
            Mood.GRUMPY -> 2.2f
            else -> 0f
        }
    }

    var mood = Mood.IDLE
        set(v) { field = v; moodT = 0f; timed = false }

    /** Play an emote that goes back to idle by itself. */
    fun emote(m: Mood) { mood = m; timed = true }

    private var timed = false

    /** Window position in pixels, kept up to date by the service; used to feel motion. */
    var winX = 0f
    var winY = 0f

    private val d = resources.displayMetrics.density * SCALE
    private val bodyR = 20f * d
    private val rayLen = 22f * d
    val sizePx = (bodyR * 5.4f).toInt()

    private val orange = Color.rgb(217, 119, 87)
    private val bodyOrange = Color.rgb(224, 128, 94)
    private val ink = Color.rgb(43, 26, 18)
    private val heartRed = Color.rgb(230, 57, 70)
    private val blushPink = Color.argb(110, 255, 105, 130)
    private val tonguePink = Color.rgb(240, 110, 120)
    private val starYellow = Color.rgb(255, 205, 60)

    private val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = orange; style = Paint.Style.FILL }
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bodyOrange }
    private val shinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(55, 255, 255, 255) }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(40, 0, 0, 0) }
    private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val inkFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    private val inkLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink; style = Paint.Style.STROKE; strokeWidth = 1.6f * d; strokeCap = Paint.Cap.ROUND
    }
    private val browPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink; style = Paint.Style.STROKE; strokeWidth = 2.4f * d; strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    private val heartPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = heartRed }
    private val blushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = blushPink }
    private val tonguePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tonguePink }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = starYellow }
    private val angerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = heartRed; style = Paint.Style.STROKE; strokeWidth = 1.8f * d; strokeCap = Paint.Cap.ROUND
    }
    private val zPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink; isFakeBoldText = true; textAlign = Paint.Align.CENTER
    }

    private val rand = Random(System.nanoTime())
    private val path = Path()
    private val path2 = Path()
    private val rect = RectF()
    private val steps = 12
    private val cxs = FloatArray(steps + 1)
    private val cys = FloatArray(steps + 1)
    private val rays = 9

    // time + motion
    private var lastNs = 0L
    private var t = 0f
    private var moodT = 0f
    private var prevX = Float.NaN
    private var prevY = 0f
    private var vx = 0f
    private var vy = 0f
    private var windX = 0f
    private var windY = 0f
    private var lean = 0f
    private var rayRot = 0f

    // googly pupils (offsets from eye centre, px)
    private class Pupil { var x = 0f; var y = 0f; var vx = 0f; var vy = 0f }
    private val pupils = arrayOf(Pupil(), Pupil())

    // blinking + tricks
    private var nextBlink = 2f
    private var blinkT = -1f
    private var winkT = -1f
    private var trick = 0
    private var trickT = 0f
    private var nextTrick = 4f

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(sizePx, sizePx)

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (lastNs == 0L) 0.016f else ((now - lastNs) / 1e9f).coerceIn(0.001f, 0.05f)
        lastNs = now
        t += dt
        moodT += dt
        update(dt)
        drawSpark(c)
        postInvalidateOnAnimation()
    }

    // ---------------------------------------------------------------- physics

    private fun update(dt: Float) {
        if (prevX.isNaN()) { prevX = winX; prevY = winY }
        val rawVx = (winX - prevX) / dt
        val rawVy = (winY - prevY) / dt
        prevX = winX; prevY = winY
        val oldVx = vx; val oldVy = vy
        val k = min(1f, dt * 14f)
        vx += (rawVx - vx) * k
        vy += (rawVy - vy) * k
        val ax = ((vx - oldVx) / dt).coerceIn(-4000f * d, 4000f * d)
        val ay = ((vy - oldVy) / dt).coerceIn(-4000f * d, 4000f * d)

        // wind: rays stream away from the direction of travel, plus a gentle breeze
        val ref = 700f * d
        var tWindX = (-vx / ref).coerceIn(-1.2f, 1.2f) + sin(t * 0.8f) * 0.12f
        var tWindY = (-vy / ref).coerceIn(-1.2f, 1.2f) + 0.05f + cos(t * 0.6f) * 0.06f
        if (mood == Mood.SLEEPY) { tWindY += 0.55f; tWindX *= 0.4f }      // rays droop
        val wk = min(1f, dt * 6f)
        windX += (tWindX - windX) * wk
        windY += (tWindY - windY) * wk

        // lean into the motion
        val tLean = (vx / (1500f * d)).coerceIn(-1f, 1f) * 14f
        lean += (tLean - lean) * min(1f, dt * 8f)

        val spin = when {
            mood == Mood.THINKING -> 2.6f
            mood == Mood.DIZZY -> 7f
            mood == Mood.SLEEPY -> 0.04f
            trick == 4 -> 6f
            else -> 0.15f
        }
        rayRot += dt * spin

        // pupils: spring toward look target, wobble from gravity + window acceleration
        val eyeR = bodyR * 0.44f
        val pupR = eyeR * 0.46f
        val maxR = eyeR - pupR - 0.8f * d
        val (lx, ly) = lookTarget()
        for (p in pupils) {
            val fx = 55f * (lx * maxR - p.x) - 5f * p.vx - ax * 0.03f
            val fy = 55f * (ly * maxR - p.y) - 5f * p.vy - ay * 0.03f + 45f * d
            p.vx += fx * dt; p.vy += fy * dt
            p.x += p.vx * dt; p.y += p.vy * dt
            val dist = hypot(p.x, p.y)
            if (dist > maxR) {
                val nx = p.x / dist; val ny = p.y / dist
                p.x = nx * maxR; p.y = ny * maxR
                val dot = p.vx * nx + p.vy * ny
                if (dot > 0) { p.vx -= 1.6f * dot * nx; p.vy -= 1.6f * dot * ny }
            }
        }

        // blinking
        nextBlink -= dt
        if (nextBlink <= 0f && blinkT < 0f) { blinkT = 0f; nextBlink = 2.5f + rand.nextFloat() * 4f }
        if (blinkT >= 0f) { blinkT += dt; if (blinkT > 0.16f) blinkT = -1f }
        if (winkT >= 0f) { winkT += dt; if (winkT > 0.45f) winkT = -1f }

        // idle tricks, Clippy style
        if (mood == Mood.IDLE && trick == 0) {
            nextTrick -= dt
            if (nextTrick <= 0f) {
                trick = 1 + rand.nextInt(5)
                trickT = 0f
                nextTrick = 5f + rand.nextFloat() * 8f
                if (trick == 2) winkT = 0f
            }
        }
        if (trick != 0) {
            trickT += dt
            val dur = when (trick) { 1 -> 2.6f; 2 -> 0.5f; 3 -> 0.75f; 4 -> 1.2f; else -> 0.9f }
            if (trickT > dur || mood != Mood.IDLE) trick = 0
        }

        // moods that time out on their own
        if (timed && moodT > emoteLength(mood)) mood = Mood.IDLE
        if (mood == Mood.HAPPY && moodT > 1.6f) mood = Mood.IDLE
        if (mood == Mood.TALKING && moodT > 5f) mood = Mood.IDLE
    }

    private fun lookTarget(): Pair<Float, Float> = when {
        mood == Mood.THINKING -> Pair(0.65f + 0.25f * cos(t * 2.2f), -0.75f + 0.15f * sin(t * 2.2f))
        mood == Mood.TALKING -> Pair(0.15f * sin(t * 1.3f), 0.25f)
        mood == Mood.SURPRISED -> Pair(0f, 0f)
        mood == Mood.GRUMPY -> Pair(-0.55f, 0.2f)
        mood == Mood.WINK -> Pair(0.3f, -0.1f)
        trick == 1 -> Pair(if (trickT < 1.1f) -0.9f else if (trickT < 2.2f) 0.9f else 0f, -0.1f)
        else -> Pair(0.25f * sin(t * 0.37f), 0.15f * sin(t * 0.23f))
    }

    // ---------------------------------------------------------------- drawing

    private fun drawSpark(c: Canvas) {
        val cx = width / 2f
        var cy = height / 2f

        // hover bob + hops
        cy += if (mood == Mood.SLEEPY) 2f * d + sin(t * 1.1f) * 2.2f * d else sin(t * 2.1f) * 1.6f * d
        if (trick == 3) cy -= abs(sin(trickT * PI.toFloat() / 0.375f)) * 7f * d
        if (mood == Mood.HAPPY) cy -= abs(sin(moodT * 9f)) * 5f * d * (1f - min(1f, moodT / 1.6f))
        if (mood == Mood.TALKING) cy -= abs(sin(t * 10f)) * 1.5f * d
        if (mood == Mood.LAUGH) cy -= abs(sin(moodT * 14f)) * 2.5f * d
        if (mood == Mood.LOVE) cy -= sin(moodT * 3f) * 1.5f * d

        var rot = lean
        if (trick == 5) rot += sin(trickT * 28f) * 9f * (1f - trickT / 0.9f)
        if (mood == Mood.SURPRISED) rot += sin(t * 40f) * 2f
        if (mood == Mood.LAUGH) rot += sin(t * 30f) * 4f
        if (mood == Mood.DIZZY) rot += sin(t * 5f) * 10f
        if (mood == Mood.GRUMPY) rot += sin(moodT * 45f) * 3f * max(0f, 1f - moodT / 0.5f)
        if (mood == Mood.SPIN) {
            val p = min(1f, moodT / 1.0f)
            rot += 360f * (p * p * (3f - 2f * p))
        }

        // soft shadow under her
        rect.set(cx - bodyR * 0.8f, cy + bodyR * 1.55f, cx + bodyR * 0.8f, cy + bodyR * 1.75f)
        c.drawOval(rect, shadowPaint)

        c.save()
        c.rotate(rot, cx, cy)

        for (i in 0 until rays) drawRay(c, i, cx, cy)

        // body with a little breathing squash
        val breathe = sin(t * 2.2f) * 0.03f
        val sx = 1f + breathe
        val sy = 1f - breathe
        rect.set(cx - bodyR * sx, cy - bodyR * sy, cx + bodyR * sx, cy + bodyR * sy)
        c.drawOval(rect, bodyPaint)
        rect.set(cx - bodyR * 0.6f, cy - bodyR * 0.85f, cx - bodyR * 0.05f, cy - bodyR * 0.45f)
        c.drawOval(rect, shinePaint)

        drawFace(c, cx, cy)
        c.restore()

        when (mood) {
            Mood.THINKING -> drawThinkingDots(c, cx, cy)
            Mood.LOVE -> drawFloatingHearts(c, cx, cy)
            Mood.SLEEPY -> drawZs(c, cx, cy)
            Mood.DIZZY -> drawStars(c, cx, cy)
            Mood.GRUMPY -> drawAnger(c, cx, cy)
            else -> {}
        }
    }

    private fun drawRay(c: Canvas, i: Int, cx: Float, cy: Float) {
        val a = rayRot + i * 2f * PI.toFloat() / rays
        val dx = cos(a); val dy = sin(a)
        val px = -dy; val py = dx
        val len = rayLen * (0.82f + 0.18f * sin(i * 1.7f))
        val start = bodyR * 0.55f
        val flutter = if (hypot(vx, vy) > 200f * d) 1.8f else 1f
        for (k in 0..steps) {
            val s = k / steps.toFloat()
            val wave = sin(t * 3.4f * flutter + i * 1.3f - s * 4.5f) * 3.6f * d * s
            val bend = len * 0.95f * s * s
            cxs[k] = cx + dx * (start + s * len) + px * wave + windX * bend
            cys[k] = cy + dy * (start + s * len) + py * wave + windY * bend
        }
        path.reset()
        // left edge out, right edge back, so the ribbon tapers to a point
        for (k in 0..steps) {
            val (nx, ny) = normal(k)
            val w = halfWidth(k)
            if (k == 0) path.moveTo(cxs[k] + nx * w, cys[k] + ny * w) else path.lineTo(cxs[k] + nx * w, cys[k] + ny * w)
        }
        for (k in steps downTo 0) {
            val (nx, ny) = normal(k)
            val w = halfWidth(k)
            path.lineTo(cxs[k] - nx * w, cys[k] - ny * w)
        }
        path.close()
        c.drawPath(path, rayPaint)
        c.drawCircle(cxs[steps], cys[steps], halfWidth(steps), rayPaint)
    }

    private fun halfWidth(k: Int): Float {
        val s = k / steps.toFloat()
        return 3.4f * d * (1f - s) + 0.9f * d
    }

    private fun normal(k: Int): Pair<Float, Float> {
        val a = (k - 1).coerceAtLeast(0)
        val b = (k + 1).coerceAtMost(steps)
        val tx = cxs[b] - cxs[a]
        val ty = cys[b] - cys[a]
        val l = hypot(tx, ty).coerceAtLeast(0.001f)
        return Pair(-ty / l, tx / l)
    }

    /** Heart centred on (x, y), about 2*s wide. */
    private fun heart(c: Canvas, x: Float, y: Float, s: Float, paint: Paint) {
        path2.reset()
        path2.moveTo(x, y + s * 0.95f)
        path2.cubicTo(x - s * 1.25f, y + s * 0.1f, x - s * 1.0f, y - s * 1.05f, x, y - s * 0.4f)
        path2.cubicTo(x + s * 1.0f, y - s * 1.05f, x + s * 1.25f, y + s * 0.1f, x, y + s * 0.95f)
        path2.close()
        c.drawPath(path2, paint)
    }

    private fun drawFace(c: Canvas, cx: Float, cy: Float) {
        val eyeR = bodyR * 0.44f
        val pupR = eyeR * 0.46f
        val eyeY = cy - bodyR * 0.16f
        val eyeDX = bodyR * 0.43f
        val blink = if (blinkT >= 0f) sin(PI.toFloat() * blinkT / 0.16f) else 0f
        val wink = if (winkT >= 0f) sin(PI.toFloat() * winkT / 0.45f) else 0f
        val emoteWink = if (mood == Mood.WINK)
            min(1f, moodT / 0.12f) * min(1f, max(0f, emoteLength(Mood.WINK) - moodT) / 0.15f) else 0f
        val happyEyes = mood == Mood.HAPPY || mood == Mood.LAUGH || mood == Mood.SPIN
        val surprised = mood == Mood.SURPRISED
        val er = if (surprised) eyeR * 1.12f else eyeR

        // rosy cheeks
        if (mood == Mood.LOVE || mood == Mood.LAUGH || mood == Mood.WINK) {
            for (side in 0..1) {
                val bx = cx + (if (side == 0) -1f else 1f) * bodyR * 0.62f
                rect.set(bx - 4.5f * d, cy + bodyR * 0.18f, bx + 4.5f * d, cy + bodyR * 0.18f + 5f * d)
                c.drawOval(rect, blushPaint)
            }
        }

        for (side in 0..1) {
            val ex = cx + if (side == 0) -eyeDX else eyeDX
            when {
                happyEyes -> {
                    // ^ ^ eyes, no brows
                    rect.set(ex - er * 0.7f, eyeY - er * 0.2f, ex + er * 0.7f, eyeY + er * 1.0f)
                    c.drawArc(rect, 200f, 140f, false, browPaint)
                    continue
                }
                mood == Mood.LOVE -> {
                    heart(c, ex, eyeY, er * 0.95f, heartPaint)
                    c.drawCircle(ex - er * 0.35f, eyeY - er * 0.3f, er * 0.18f, whitePaint)
                }
                mood == Mood.SLEEPY -> {
                    // closed, relaxed eyes
                    rect.set(ex - er * 0.7f, eyeY - er * 0.9f, ex + er * 0.7f, eyeY + er * 0.4f)
                    c.drawArc(rect, 20f, 140f, false, browPaint)
                }
                mood == Mood.WINK && side == 0 && emoteWink > 0.6f -> {
                    // closed winking eye: a happy curve
                    rect.set(ex - er * 0.7f, eyeY - er * 0.2f, ex + er * 0.7f, eyeY + er * 1.0f)
                    c.drawArc(rect, 200f, 140f, false, browPaint)
                }
                mood == Mood.DIZZY -> {
                    c.drawCircle(ex, eyeY, er, whitePaint)
                    drawSpiral(c, ex, eyeY, er * 0.78f, t * 9f * (if (side == 0) 1f else -1f))
                    c.drawCircle(ex, eyeY, er, inkLine)
                }
                else -> {
                    c.drawCircle(ex, eyeY, er, whitePaint)
                    val p = pupils[side]
                    val pr = if (surprised) pupR * 0.75f else pupR
                    c.drawCircle(ex + p.x, eyeY + p.y, pr, inkFill)
                    c.drawCircle(ex + p.x - pr * 0.35f, eyeY + p.y - pr * 0.35f, pr * 0.3f, whitePaint)

                    // eyelid for blinks, winks and a grumpy half-lid
                    var lid = if (side == 0) maxOf(blink, wink, emoteWink) else blink
                    if (mood == Mood.GRUMPY) lid = max(lid, 0.42f)
                    if (lid > 0.01f) {
                        c.save()
                        path.reset(); path.addCircle(ex, eyeY, er, Path.Direction.CW)
                        c.clipPath(path)
                        c.drawRect(ex - er, eyeY - er, ex + er, eyeY - er + 2f * er * lid, bodyPaint)
                        if (lid < 0.99f) c.drawLine(ex - er, eyeY - er + 2f * er * lid, ex + er, eyeY - er + 2f * er * lid, inkLine)
                        c.restore()
                    }
                    c.drawCircle(ex, eyeY, er, inkLine)
                }
            }

            // eyebrows
            val browY = eyeY - er - 2.6f * d
            var raise = 0f; var tilt = 0f
            when (mood) {
                Mood.SURPRISED -> raise = 3.5f * d
                Mood.THINKING -> { if (side == 0) raise = 2.5f * d else { raise = -1f * d; tilt = 3f * d } }
                Mood.TALKING -> raise = abs(sin(t * 5f)) * 1.5f * d
                Mood.GRUMPY -> { raise = -0.5f * d; tilt = 4f * d }
                Mood.SLEEPY -> raise = -1.2f * d
                Mood.LOVE -> raise = 2f * d
                Mood.WINK -> raise = if (side == 0) -1.2f * d else 2.6f * d
                Mood.DIZZY -> raise = sin(t * 8f + side * PI.toFloat()) * 2f * d
                else -> if (trick == 1) raise = 1.5f * d
            }
            val inner = if (side == 0) ex + er * 0.7f else ex - er * 0.7f
            val outer = if (side == 0) ex - er * 0.7f else ex + er * 0.7f
            c.drawLine(outer, browY - raise, inner, browY - raise + tilt, browPaint)
        }

        // mouth
        val my = cy + bodyR * 0.5f
        when (mood) {
            Mood.SURPRISED -> { rect.set(cx - 3f * d, my - 3.5f * d, cx + 3f * d, my + 3.5f * d); c.drawOval(rect, inkFill) }
            Mood.TALKING -> {
                val open = 1f + abs(sin(t * 12f)) * 4f
                rect.set(cx - 4f * d, my - open * 0.5f * d, cx + 4f * d, my + open * d)
                c.drawOval(rect, inkFill)
            }
            Mood.THINKING -> c.drawLine(cx - 2f * d, my + 1f * d, cx + 4f * d, my - 0.5f * d, inkLine)
            Mood.HAPPY, Mood.LOVE, Mood.SPIN -> { rect.set(cx - 6f * d, my - 5f * d, cx + 6f * d, my + 4f * d); c.drawArc(rect, 10f, 160f, false, browPaint) }
            Mood.LAUGH -> {
                val open = 0.75f + 0.25f * abs(sin(moodT * 14f))
                rect.set(cx - 6.5f * d, my - 6f * d * open, cx + 6.5f * d, my + 6f * d * open)
                c.drawArc(rect, 0f, 180f, true, inkFill)
                rect.set(cx - 3.2f * d, my + 1.8f * d * open, cx + 3.2f * d, my + 5.6f * d * open)
                c.drawOval(rect, tonguePaint)
            }
            Mood.WINK -> { rect.set(cx - 3f * d, my - 4.5f * d, cx + 6.5f * d, my + 2.5f * d); c.drawArc(rect, 15f, 140f, false, browPaint) }
            Mood.SLEEPY -> {
                val o = 1f + 0.25f * sin(t * 1.1f)
                rect.set(cx - 2.2f * d, my - 1.6f * d * o, cx + 2.2f * d, my + 2.4f * d * o); c.drawOval(rect, inkFill)
            }
            Mood.GRUMPY -> { rect.set(cx - 5f * d, my - 0.5f * d, cx + 5f * d, my + 6f * d); c.drawArc(rect, 200f, 140f, false, browPaint) }
            Mood.DIZZY -> {
                path.reset()
                for (k in 0..16) {
                    val s = k / 16f
                    val x = cx - 6f * d + s * 12f * d
                    val y = my + sin(s * 3f * PI.toFloat() * 2f + t * 6f) * 1.6f * d
                    if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                c.drawPath(path, inkLine)
            }
            else -> { rect.set(cx - 4.5f * d, my - 4f * d, cx + 4.5f * d, my + 2f * d); c.drawArc(rect, 20f, 140f, false, inkLine) }
        }
    }

    private fun drawSpiral(c: Canvas, x: Float, y: Float, r: Float, spin: Float) {
        path.reset()
        val turns = 2.2f
        val n = 40
        for (k in 0..n) {
            val s = k / n.toFloat()
            val a = spin + s * turns * 2f * PI.toFloat()
            val rr = r * s
            val px = x + cos(a) * rr; val py = y + sin(a) * rr
            if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        c.drawPath(path, inkLine)
    }

    private fun drawThinkingDots(c: Canvas, cx: Float, cy: Float) {
        for (k in 0..2) {
            val phase = (t * 3f - k * 0.5f)
            dotPaint.alpha = (120 + 135 * (0.5f + 0.5f * sin(phase))).toInt()
            val x = cx + bodyR * 1.05f + k * 6f * d
            val y = cy - bodyR * 1.35f - k * 5f * d
            c.drawCircle(x, y, (1.6f + k * 0.5f) * d, dotPaint)
        }
    }

    private fun drawFloatingHearts(c: Canvas, cx: Float, cy: Float) {
        for (k in 0..2) {
            val p = ((moodT * 0.8f + k / 3f) % 1f)
            heartPaint.alpha = (255 * sin(p * PI.toFloat())).toInt()
            val x = cx + (k - 1) * bodyR * 0.9f + sin(p * 6f + k) * 3f * d
            val y = cy - bodyR * 1.1f - p * bodyR * 1.2f
            heart(c, x, y, (2.6f + k * 0.6f) * d, heartPaint)
        }
        heartPaint.alpha = 255
    }

    private fun drawZs(c: Canvas, cx: Float, cy: Float) {
        for (k in 0..2) {
            val p = ((moodT * 0.45f + k / 3f) % 1f)
            zPaint.alpha = (255 * sin(p * PI.toFloat())).toInt()
            zPaint.textSize = (7f + p * 7f) * d
            val x = cx + bodyR * 0.9f + p * bodyR * 0.9f
            val y = cy - bodyR * 0.9f - p * bodyR * 1.3f
            c.drawText("z", x, y, zPaint)
        }
    }

    private fun drawStars(c: Canvas, cx: Float, cy: Float) {
        for (k in 0..2) {
            val a = t * 4f + k * 2f * PI.toFloat() / 3f
            val x = cx + cos(a) * bodyR * 1.0f
            val y = cy - bodyR * 1.3f + sin(a) * bodyR * 0.28f
            drawStar(c, x, y, 3.2f * d)
        }
    }

    private fun drawStar(c: Canvas, x: Float, y: Float, r: Float) {
        path2.reset()
        for (k in 0..9) {
            val a = -PI.toFloat() / 2f + k * PI.toFloat() / 5f
            val rr = if (k % 2 == 0) r else r * 0.45f
            if (k == 0) path2.moveTo(x + cos(a) * rr, y + sin(a) * rr) else path2.lineTo(x + cos(a) * rr, y + sin(a) * rr)
        }
        path2.close()
        c.drawPath(path2, starPaint)
    }

    private fun drawAnger(c: Canvas, cx: Float, cy: Float) {
        val pulse = 1f + 0.15f * sin(t * 10f)
        val x = cx + bodyR * 0.95f
        val y = cy - bodyR * 1.05f
        val s = 3.2f * d * pulse
        val g = 1.1f * d
        // four little bent strokes, the classic cartoon "cross" vein
        c.drawLine(x - g, y - s, x - g, y - g, angerPaint); c.drawLine(x - g, y - g, x - s, y - g, angerPaint)
        c.drawLine(x + g, y - s, x + g, y - g, angerPaint); c.drawLine(x + g, y - g, x + s, y - g, angerPaint)
        c.drawLine(x - g, y + s, x - g, y + g, angerPaint); c.drawLine(x - g, y + g, x - s, y + g, angerPaint)
        c.drawLine(x + g, y + s, x + g, y + g, angerPaint); c.drawLine(x + g, y + g, x + s, y + g, angerPaint)
    }
}
