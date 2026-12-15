package za.co.pixello.spark

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.TextUtils
import android.util.DisplayMetrics
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot
import kotlin.math.min
import kotlin.random.Random

/** Runs Spark: the floating character, her speech bubble, wandering, dragging and tapping. */
class BuddyService : Service() {

    companion object {
        const val ACTION_START = "za.co.pixello.spark.START"
        const val ACTION_STOP = "za.co.pixello.spark.STOP"
        private const val CHANNEL = "spark"
        var instance: BuddyService? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private lateinit var grabber: ScreenGrabber
    lateinit var mascot: MascotView
    private lateinit var mp: WindowManager.LayoutParams
    private lateinit var bubble: LinearLayout
    private lateinit var bubbleText: TextView
    private lateinit var bp: WindowManager.LayoutParams
    private var shown = false
    private var bubbleShown = false
    private var busy = false
    private val d by lazy { resources.displayMetrics.density }
    private val rand = Random(System.nanoTime())

    // movement
    private var x = 0f
    private var y = 0f
    private var targetX = Float.NaN
    private var targetY = 0f
    private var wanderWait = 8f
    private var dragging = false
    private var lastFrameNs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        wm = getSystemService(WindowManager::class.java)
        grabber = ScreenGrabber(this) {
            main.post { if (shown) say("I lost sight of your screen. Tap me and allow it again.") }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_START -> {
                goForeground()
                val code = intent.getIntExtra("code", 0)
                val data: Intent? = if (Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableExtra("data", Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra("data")
                if (data != null) {
                    try { grabber.start(code, data) } catch (e: Exception) { }
                }
                if (!shown) showMascot()
                if (intent.getBooleanExtra("look", false)) main.postDelayed({ onTap() }, 700)
            }
        }
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Spark", NotificationManager.IMPORTANCE_LOW))
        val stopPi = PendingIntent.getService(this, 1,
            Intent(this, BuddyService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val openPi = PendingIntent.getActivity(this, 2,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_spark)
            .setContentTitle("Spark is floating")
            .setContentText("Tap her to look at your screen")
            .setContentIntent(openPi)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_spark), "Stop Spark", stopPi).build())
            .build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
    }

    // ---------------------------------------------------------------- overlay windows

    private fun screen(): DisplayMetrics {
        val m = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
        return m
    }

    private fun overlayParams(w: Int, h: Int) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private fun showMascot() {
        mascot = MascotView(this)
        val s = screen()
        mp = overlayParams(mascot.sizePx, mascot.sizePx)
        x = (s.widthPixels - mascot.sizePx - 12 * d)
        y = s.heightPixels * 0.55f
        applyPos()
        wm.addView(mascot, mp)
        android.util.Log.d("Spark", "mascot ${mp.x} ${mp.y} ${mascot.sizePx}")
        setupTouch()
        buildBubble()
        shown = true
        mascot.mood = MascotView.Mood.HAPPY
        Choreographer.getInstance().postFrameCallback(frame)
    }

    private fun applyPos() {
        mp.x = x.toInt(); mp.y = y.toInt()
        mascot.winX = x; mascot.winY = y
    }

    private fun buildBubble() {
        bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (12 * d).toInt()
            setPadding(pad, pad, pad, (8 * d).toInt())
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 18 * d
                setStroke((2 * d).toInt(), Color.rgb(217, 119, 87))
            }
            elevation = 6 * d
        }
        bubbleText = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.rgb(34, 34, 34))
            maxLines = 9
            ellipsize = TextUtils.TruncateAt.END
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, (6 * d).toInt(), 0, 0)
        }
        val reply = TextView(this).apply {
            text = "Reply ›"
            textSize = 14f
            setTextColor(Color.rgb(201, 98, 63))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding((8 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), (4 * d).toInt())
        }
        val close = TextView(this).apply {
            text = "✕"
            textSize = 14f
            setTextColor(Color.GRAY)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
            setOnClickListener { hideBubble() }
        }
        row.addView(reply); row.addView(close)
        bubble.addView(bubbleText); bubble.addView(row)
        bubble.setOnClickListener { openReply() }
        reply.setOnClickListener { openReply() }
        bp = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
    }

    fun say(text: String) {
        bubbleText.text = text
        if (!bubbleShown) {
            positionBubble()
            wm.addView(bubble, bp)
            bubbleShown = true
        } else {
            positionBubble()
            wm.updateViewLayout(bubble, bp)
        }
    }

    /** Step out of the way (e.g. while the reply box is open) and come back after. */
    fun setAway(away: Boolean) {
        if (!shown) return
        mascot.visibility = if (away) View.INVISIBLE else View.VISIBLE
        mp.flags = if (away) mp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                   else mp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        try { wm.updateViewLayout(mascot, mp) } catch (e: Exception) { }
    }

    fun hideBubble() {
        if (bubbleShown) {
            try { wm.removeView(bubble) } catch (e: Exception) { }
            bubbleShown = false
        }
    }

    private fun positionBubble() {
        val s = screen()
        val maxW = min((280 * d).toInt(), s.widthPixels - (24 * d).toInt())
        bubble.measure(
            View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val bw = bubble.measuredWidth
        val bh = bubble.measuredHeight
        val size = mascot.sizePx
        val centerX = x + size / 2f
        var by = y + size * 0.12f - bh
        if (by < 36 * d) by = y + size * 0.88f
        val bx = (centerX - bw / 2f).coerceIn(12 * d, s.widthPixels - bw - 12 * d)
        bp.width = bw
        bp.x = bx.toInt(); bp.y = by.toInt()
        android.util.Log.d("Spark", "bubble ${bp.x} ${bp.y} $bw $bh")
    }

    private fun openReply() {
        hideBubble()
        startActivity(Intent(this, ReplyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ---------------------------------------------------------------- touch

    private fun setupTouch() {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startX = 0f; var startY = 0f
        mascot.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = x; startY = y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!dragging && hypot(dx, dy) > slop) {
                        dragging = true
                        targetX = Float.NaN
                        hideBubble()
                        if (!busy) mascot.mood = MascotView.Mood.SURPRISED
                    }
                    if (dragging) {
                        x = startX + dx; y = startY + dy
                        clamp(); applyPos()
                        wm.updateViewLayout(mascot, mp)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        dragging = false
                        android.util.Log.d("Spark", "dragend ${x.toInt()} ${y.toInt()}")
                        if (!busy) mascot.mood = MascotView.Mood.HAPPY
                        wanderWait = 15f + rand.nextFloat() * 20f
                    } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                        onTap()
                    }
                }
            }
            true
        }
    }

    private fun clamp() {
        val s = screen()
        val size = mascot.sizePx
        x = x.coerceIn(-size * 0.2f, s.widthPixels - size * 0.8f)
        y = y.coerceIn(0f, s.heightPixels - size * 0.9f)
    }

    // ---------------------------------------------------------------- wandering

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(ns: Long) {
            if (!shown) return
            val dt = if (lastFrameNs == 0L) 0.016f else ((ns - lastFrameNs) / 1e9f).coerceIn(0.001f, 0.05f)
            lastFrameNs = ns
            step(dt)
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun step(dt: Float) {
        if (dragging || busy || bubbleShown || !Prefs.wander(this)) { mascot.winX = x; mascot.winY = y; return }
        if (targetX.isNaN()) {
            wanderWait -= dt
            if (wanderWait <= 0f) {
                val s = screen()
                val size = mascot.sizePx
                targetX = rand.nextFloat() * (s.widthPixels - size)
                targetY = s.heightPixels * (0.15f + rand.nextFloat() * 0.65f)
            }
            mascot.winX = x; mascot.winY = y
            return
        }
        val dx = targetX - x; val dy = targetY - y
        val dist = hypot(dx, dy)
        if (dist < 2f * d) {
            targetX = Float.NaN
            wanderWait = 12f + rand.nextFloat() * 25f
            return
        }
        // ease in and out of the trip, with a little floaty wobble
        val speed = 260f * d * min(1f, dist / (80f * d)).coerceAtLeast(0.15f)
        val stepLen = min(dist, speed * dt)
        x += dx / dist * stepLen
        y += dy / dist * stepLen + kotlin.math.sin(System.nanoTime() / 2.5e8).toFloat() * 0.6f * d
        clamp(); applyPos()
        wm.updateViewLayout(mascot, mp)
    }

    // ---------------------------------------------------------------- thinking

    fun onTap() {
        if (busy) return
        if (!grabber.active) {
            startActivity(Intent(this, ConsentActivity::class.java)
                .putExtra("look", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        busy = true
        targetX = Float.NaN
        hideBubble()
        mascot.visibility = View.INVISIBLE   // step out of the shot for a moment
        main.postDelayed({
            val shot = grabber.grab()
            mascot.visibility = View.VISIBLE
            android.util.Log.d("Spark", "grab ${shot?.width}x${shot?.height}")
            if (shot == null) {
                busy = false
                mascot.mood = MascotView.Mood.SURPRISED
                say("I couldn't see anything. Tap me again?")
                return@postDelayed
            }
            Chat.start(shot)
            if (Prefs.mode(this) == Prefs.MODE_CLAUDE_APP) {
                busy = false
                mascot.mood = MascotView.Mood.HAPPY
                Share.toClaude(this, shot, Chat.FIRST_PROMPT)
                return@postDelayed
            }
            mascot.mood = MascotView.Mood.THINKING
            say("Hmm, let me have a look…")
            Thread {
                val reply = Brain.ask(applicationContext, Chat.snapshot(), Chat.shotB64)
                main.post {
                    Chat.add(false, reply)
                    busy = false
                    mascot.mood = MascotView.Mood.TALKING
                    say(reply)
                }
            }.start()
        }, 320)
    }

    override fun onDestroy() {
        shown = false
        Choreographer.getInstance().removeFrameCallback(frame)
        hideBubble()
        try { wm.removeView(mascot) } catch (e: Exception) { }
        grabber.shutdown()
        instance = null
        super.onDestroy()
    }
}
