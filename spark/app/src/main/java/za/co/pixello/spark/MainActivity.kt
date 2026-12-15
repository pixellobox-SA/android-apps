package za.co.pixello.spark

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Settings screen: pick Spark's brain, add a key, start/stop her. */
class MainActivity : Activity() {
    private lateinit var modeGroup: RadioGroup
    private lateinit var keyField: EditText
    private lateinit var modelField: EditText
    private lateinit var keyBox: LinearLayout
    private lateinit var wanderBox: CheckBox
    private lateinit var keyboardBtn: Button
    private var currentMode = Prefs.MODE_CLAUDE_APP
    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Int) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(36), dp(22), dp(36))
        }

        val preview = MascotView(this)
        root.addView(preview, LinearLayout.LayoutParams(preview.sizePx, preview.sizePx).apply { gravity = Gravity.CENTER_HORIZONTAL })

        root.addView(TextView(this).apply {
            text = "Spark"; textSize = 30f; gravity = Gravity.CENTER
            setTextColor(Color.rgb(201, 98, 63)); setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        root.addView(text("Your floating screen buddy. Double-tap her and she looks at the screen she's floating over. Tap once to see her expressions. Drag her around, or flick her across the screen. Tap her speech bubble to reply.", 15f))

        root.addView(text("\nHow should Spark answer?", 17f, bold = true))
        modeGroup = RadioGroup(this)
        modeGroup.addView(radio(Prefs.MODE_CLAUDE_APP, "Claude app (free, uses your Claude plan). Sends the screenshot into the Claude app."))
        modeGroup.addView(radio(Prefs.MODE_ANTHROPIC, "Anthropic API key. She answers right in her speech bubble (paid per use)."))
        modeGroup.addView(radio(Prefs.MODE_GEMINI, "Google Gemini API key. Answers in the bubble; Google has a free tier."))
        root.addView(modeGroup)

        keyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        keyField = EditText(this).apply {
            hint = "Paste your API key"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        modelField = EditText(this).apply { hint = "Model (blank = default)"; inputType = InputType.TYPE_CLASS_TEXT }
        keyBox.addView(keyField); keyBox.addView(modelField)
        root.addView(keyBox)

        wanderBox = CheckBox(this).apply { text = "Let her wander around the screen by herself" }
        root.addView(wanderBox)

        keyboardBtn = Button(this).apply { setOnClickListener { openKeyboardSetting() } }
        root.addView(keyboardBtn)
        root.addView(text("So she keeps off the keyboard: tap the button above, open \"Spark keyboard dodge\" (it may be under Downloaded apps or Installed services) and switch it on. It only checks whether a keyboard is open.", 13f).apply { setTextColor(Color.GRAY) })

        root.addView(Button(this).apply { text = "Start Spark"; setOnClickListener { start() } })
        root.addView(Button(this).apply { text = "Stop Spark"; setOnClickListener { stop() } })
        root.addView(text("\nWhen Android asks, choose \"Entire screen\". On Oppo also allow Spark to auto-start and set battery to \"Allow background activity\" so she doesn't get put to sleep.", 13f).apply { setTextColor(Color.GRAY) })

        setContentView(ScrollView(this).apply { addView(root) })

        // load saved settings
        currentMode = Prefs.mode(this)
        modeGroup.check(100 + currentMode)
        loadFields(currentMode)
        wanderBox.isChecked = Prefs.wander(this)
        modeGroup.setOnCheckedChangeListener { _, id ->
            saveFields(currentMode)
            currentMode = id - 100
            loadFields(currentMode)
        }

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)

        handleAutostart(intent)
    }

    override fun onNewIntent(newIntent: Intent) {
        super.onNewIntent(newIntent)
        setIntent(newIntent)
        handleAutostart(newIntent)
    }

    // Used by the automated emulator test: adb ... --ez autostart true --ei mode 2 --es key test
    private fun handleAutostart(intent: Intent) {
        if (intent.getBooleanExtra("autostart", false)) {
            if (intent.hasExtra("mode")) {
                currentMode = intent.getIntExtra("mode", Prefs.MODE_CLAUDE_APP)
                modeGroup.check(100 + currentMode)
                keyField.setText(intent.getStringExtra("key") ?: "")
                wanderBox.isChecked = intent.getBooleanExtra("wander", true)
            }
            start()
        }
    }

    private fun text(s: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(Color.rgb(40, 40, 40))
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun radio(mode: Int, label: String) = RadioButton(this).apply {
        id = 100 + mode; text = label; setPadding(dp(4), dp(8), 0, dp(8))
    }

    private fun loadFields(mode: Int) {
        keyField.setText(Prefs.key(this, mode))
        modelField.setText(Prefs.rawModel(this, mode))
        keyBox.visibility = if (mode == Prefs.MODE_CLAUDE_APP) View.GONE else View.VISIBLE
    }

    private fun saveFields(mode: Int) {
        Prefs.p(this).edit()
            .putString("key_$mode", keyField.text.toString().trim())
            .putString("model_$mode", modelField.text.toString().trim())
            .apply()
    }

    private fun saveAll() {
        saveFields(currentMode)
        Prefs.p(this).edit().putInt("mode", currentMode).putBoolean("wander", wanderBox.isChecked).apply()
    }

    override fun onResume() {
        super.onResume()
        keyboardBtn.text = if (KeyboardWatcher.isEnabled(this)) "Keyboard dodge: ON ✓" else "Turn on keyboard dodge"
    }

    private fun openKeyboardSetting() {
        Toast.makeText(this, "Find \"Spark keyboard dodge\" and switch it on.", Toast.LENGTH_LONG).show()
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    override fun onPause() {
        super.onPause()
        saveAll()
    }

    private fun start() {
        saveAll()
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow Spark to display over other apps, then come back and tap Start again.", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (currentMode != Prefs.MODE_CLAUDE_APP && Prefs.key(this).isBlank()) {
            Toast.makeText(this, "Paste an API key first (or pick the free Claude app option).", Toast.LENGTH_LONG).show()
            return
        }
        startActivity(Intent(this, ConsentActivity::class.java))
    }

    private fun stop() {
        startService(Intent(this, BuddyService::class.java).setAction(BuddyService.ACTION_STOP))
    }
}
