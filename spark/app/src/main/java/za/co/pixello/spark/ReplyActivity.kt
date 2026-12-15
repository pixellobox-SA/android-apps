package za.co.pixello.spark

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Opens when you tap the speech bubble: full chat + a box to reply. */
class ReplyActivity : Activity() {
    private lateinit var log: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var send: Button
    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Int) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(12))
        }
        root.addView(TextView(this).apply {
            text = "Chat with Spark"
            textSize = 20f
            setTextColor(Color.rgb(201, 98, 63))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })

        log = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply { addView(log) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            (resources.displayMetrics.heightPixels * 0.45f).toInt()))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        input = EditText(this).apply { hint = "Reply to Spark…"; maxLines = 4 }
        send = Button(this).apply { text = "Send"; setOnClickListener { sendReply() } }
        row.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(send)
        root.addView(row)

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        row2.addView(Button(this).apply {
            text = "Open in Claude app"
            isAllCaps = false
            setOnClickListener {
                val txt = input.text.toString().ifBlank { Chat.FIRST_PROMPT }
                Share.toClaude(this@ReplyActivity, Chat.shot, txt)
                finish()
            }
        })
        row2.addView(Button(this).apply { text = "Close"; setOnClickListener { finish() } })
        root.addView(row2)

        setContentView(root)
        window.setLayout((resources.displayMetrics.widthPixels * 0.94f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        render()
    }

    override fun onResume() {
        super.onResume()
        BuddyService.instance?.setAway(true)
    }

    override fun onPause() {
        super.onPause()
        BuddyService.instance?.setAway(false)
    }

    private fun render(thinking: Boolean = false) {
        log.removeAllViews()
        val turns = Chat.snapshot()
        if (turns.isEmpty()) addLine(false, "Hi! Double-tap me while I'm floating over something and I'll have a look.")
        turns.forEachIndexed { i, t ->
            if (i == 0 && t.fromUser && Chat.shot != null) addLine(true, "📸 (showed Spark the screen)")
            else addLine(t.fromUser, t.text)
        }
        if (thinking) addLine(false, "…")
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun addLine(fromUser: Boolean, text: String) {
        val tv = TextView(this).apply {
            this.text = text
            textSize = 15f
            setTextColor(Color.rgb(34, 34, 34))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setTextIsSelectable(true)
            background = GradientDrawable().apply {
                cornerRadius = 14 * d
                setColor(if (fromUser) Color.rgb(238, 238, 238) else Color.rgb(253, 236, 228))
            }
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = if (fromUser) Gravity.END else Gravity.START
            setMargins(if (fromUser) dp(40) else 0, dp(4), if (fromUser) 0 else dp(40), dp(4))
        }
        log.addView(tv, lp)
    }

    private fun sendReply() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        if (Prefs.mode(this) == Prefs.MODE_CLAUDE_APP) {
            Share.toClaude(this, Chat.shot, text)
            finish()
            return
        }
        input.setText("")
        send.isEnabled = false
        Chat.add(true, text)
        render(thinking = true)
        BuddyService.instance?.mascot?.mood = MascotView.Mood.THINKING
        Thread {
            val reply = Brain.ask(applicationContext, Chat.snapshot(), Chat.shotB64)
            runOnUiThread {
                Chat.add(false, reply)
                send.isEnabled = true
                render()
                BuddyService.instance?.mascot?.mood = MascotView.Mood.TALKING
            }
        }.start()
    }
}
