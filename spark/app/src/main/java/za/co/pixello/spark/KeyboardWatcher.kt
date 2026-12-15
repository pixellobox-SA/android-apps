package za.co.pixello.spark

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Optional accessibility service: only looks at which windows are on screen to tell whether
 * an on-screen keyboard (e.g. Gboard) is open, so Spark can keep off the keys.
 * It never reads what's typed or what's on screen.
 */
class KeyboardWatcher : AccessibilityService() {

    companion object {
        var instance: KeyboardWatcher? = null
        /** Top edge of the keyboard in screen pixels, or -1 when no keyboard is showing. */
        var keyboardTop = -1
            private set

        fun isEnabled(c: Context): Boolean {
            val list = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return list.split(':').any { it.startsWith(c.packageName + "/") && it.contains("KeyboardWatcher") }
        }
    }

    private val r = Rect()

    override fun onServiceConnected() {
        instance = this
        check()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = check()

    private fun check() {
        var top = -1
        try {
            for (w in windows) {
                if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    w.getBoundsInScreen(r)
                    if (r.height() > 0 && (top < 0 || r.top < top)) top = r.top
                }
            }
        } catch (e: Exception) { }
        if (top != keyboardTop) {
            keyboardTop = top
            BuddyService.instance?.onKeyboardFromWatcher(top)
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        keyboardTop = -1
        BuddyService.instance?.onKeyboardFromWatcher(-1)
        super.onDestroy()
    }
}
