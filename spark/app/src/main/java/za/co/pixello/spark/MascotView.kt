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
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Spark: an orange blob with wavy ribbon rays that stream in the wind as she moves,
 * big googly eyes with real wobble physics, eyebrows, a mouth, and little idle tricks.
 * Everything is drawn in code, so no image files are needed.
 */
class MascotView(ctx: Context) : View(ctx) {

    enum class Mood { IDLE, THINKING, TALKING, HAPPY, SURPRISED }

    var mood = Mood.IDLE
        set(v) { field = v; moodT = 0f }

    /** Window position in pixels, kept up to date by the service; used to feel motion. */
    var winX = 0f
    var winY = 0f

    private val d = resources.displayMetrics.density
    private val bodyR = 20f * d
    private val rayLen = 22f * d
    val sizePx = (bodyR * 5.4f).toInt()

    private val orange = Color.rgb(217, 119, 87)
    private val bodyOrange = Color.rgb(224, 128, 94)
    private val ink = Color.rgb(43, 26, 18)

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

    private val rand = Random(System.nanoTime())
    private val path = Path()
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
        val tWindX = (-vx / ref).coerceIn(-1.2f, 1.2f) + sin(t * 0.8f) * 0.12f
        val tWindY = (-vy / ref).coerceIn(-1.2f, 1.2f) + 0.05f + cos(t * 0.6f) * 0.06f
        val wk = min(1f, dt * 6f)
        windX += (tWindX - windX) * wk
        windY += (tWindY - windY) * wk

        // lean into the motion
        val tLean = (vx / (1500f * d)).coerceIn(-1f, 1f) * 14f
        lean += (tLean - lean) * min(1f, dt * 8f)

        val spin = when {
            mood == Mood.THINKING -> 2.6f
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
        if (mood == Mood.HAPPY && moodT > 1.6f) mood = Mood.IDLE
        if (mood == Mood.TALKING && moodT > 5f) mood = Mood.IDLE
    }

    private fun lookTarget(): Pair<Float, Float> = when {
        mood == Mood.THINKING -> Pair(0.65f + 0.25f * cos(t * 2.2f), -0.75f + 0.15f * sin(t * 2.2f))
        mood == Mood.TALKING -> Pair(0.15f * sin(t * 1.3f), 0.25f)
        mood == Mood.SURPRISED -> Pair(0f, 0f)
        trick == 1 -> Pair(if (trickT < 1.1f) -0.9f else if (trickT < 2.2f) 0.9f else 0f, -0.1f)
        else -> Pair(0.25f * sin(t * 0.37f), 0.15f * sin(t * 0.23f))
    }

    // ---------------------------------------------------------------- drawing

    private fun drawSpark(c: Canvas) {
        val cx = width / 2f
        var cy = height / 2f

        // hover bob + hops
        cy += sin(t * 2.1f) * 1.6f * d
        if (trick == 3) cy -= abs(sin(trickT * PI.toFloat() / 0.375f)) * 7f * d
        if (mood == Mood.HAPPY) cy -= abs(sin(moodT * 9f)) * 5f * d * (1f - min(1f, moodT / 1.6f))
        if (mood == Mood.TALKING) cy -= abs(sin(t * 10f)) * 1.5f * d

        var rot = lean
        if (trick == 5) rot += sin(trickT * 28f) * 9f * (1f - trickT / 0.9f)
        if (mood == Mood.SURPRISED) rot += sin(t * 40f) * 2f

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

        if (mood == Mood.THINKING) drawThinkingDots(c, cx, cy)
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

    private fun drawFace(c: Canvas, cx: Float, cy: Float) {
        val eyeR = bodyR * 0.44f
        val pupR = eyeR * 0.46f
        val eyeY = cy - bodyR * 0.16f
        val eyeDX = bodyR * 0.43f
        val blink = if (blinkT >= 0f) sin(PI.toFloat() * blinkT / 0.16f) else 0f
        val wink = if (winkT >= 0f) sin(PI.toFloat() * winkT / 0.45f) else 0f
        val happy = mood == Mood.HAPPY
        val surprised = mood == Mood.SURPRISED
        val er = if (surprised) eyeR * 1.12f else eyeR

        for (side in 0..1) {
            val ex = cx + if (side == 0) -eyeDX else eyeDX
            if (happy) {
                // ^ ^ eyes
                rect.set(ex - er * 0.7f, eyeY - er * 0.2f, ex + er * 0.7f, eyeY + er * 1.0f)
                c.drawArc(rect, 200f, 140f, false, browPaint)
                continue
            }
            c.drawCircle(ex, eyeY, er, whitePaint)
            val p = pupils[side]
            val pr = if (surprised) pupR * 0.75f else pupR
            c.drawCircle(ex + p.x, eyeY + p.y, pr, inkFill)
            c.drawCircle(ex + p.x - pr * 0.35f, eyeY + p.y - pr * 0.35f, pr * 0.3f, whitePaint)

            // eyelid for blinks and winks
            val lid = if (side == 0) maxOf(blink, wink) else blink
            if (lid > 0.01f) {
                c.save()
                path.reset(); path.addCircle(ex, eyeY, er, Path.Direction.CW)
                c.clipPath(path)
                c.drawRect(ex - er, eyeY - er, ex + er, eyeY - er + 2f * er * lid, bodyPaint)
                c.restore()
            }
            c.drawCircle(ex, eyeY, er, inkLine)

            // eyebrows
            val browY = eyeY - er - 2.6f * d
            var raise = 0f; var tilt = 0f
            when (mood) {
                Mood.SURPRISED -> raise = 3.5f * d
                Mood.THINKING -> { if (side == 0) raise = 2.5f * d else { raise = -1f * d; tilt = 3f * d } }
                Mood.TALKING -> raise = abs(sin(t * 5f)) * 1.5f * d
                else -> if (trick == 1) raise = 1.5f * d
            }
            val inner = if (side == 0) ex + er * 0.7f else ex - er * 0.7f
            val outer = if (side == 0) ex - er * 0.7f else ex + er * 0.7f
            c.drawLine(outer, browY - raise, inner, browY - raise + tilt, browPaint)
        }

        // mouth
        val my = cy + bodyR * 0.5f
        when {
            surprised -> { rect.set(cx - 3f * d, my - 3.5f * d, cx + 3f * d, my + 3.5f * d); c.drawOval(rect, inkFill) }
            mood == Mood.TALKING -> {
                val open = 1f + abs(sin(t * 12f)) * 4f
                rect.set(cx - 4f * d, my - open * 0.5f * d, cx + 4f * d, my + open * d)
                c.drawOval(rect, inkFill)
            }
            mood == Mood.THINKING -> c.drawLine(cx - 2f * d, my + 1f * d, cx + 4f * d, my - 0.5f * d, inkLine)
            happy -> { rect.set(cx - 6f * d, my - 5f * d, cx + 6f * d, my + 4f * d); c.drawArc(rect, 10f, 160f, false, browPaint) }
            else -> { rect.set(cx - 4.5f * d, my - 4f * d, cx + 4.5f * d, my + 2f * d); c.drawArc(rect, 20f, 140f, false, inkLine) }
        }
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
}
