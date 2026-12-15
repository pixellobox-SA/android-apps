package za.co.pixello.spark

import android.content.Context
import android.content.SharedPreferences

/** Saved settings: which "brain" Spark uses, API keys and models. */
object Prefs {
    const val MODE_CLAUDE_APP = 0   // free: hands the screenshot to the Claude app
    const val MODE_ANTHROPIC = 1    // in-bubble answers via Anthropic API key
    const val MODE_GEMINI = 2       // in-bubble answers via Google Gemini API key

    fun p(c: Context): SharedPreferences = c.getSharedPreferences("spark", Context.MODE_PRIVATE)

    fun mode(c: Context) = p(c).getInt("mode", MODE_CLAUDE_APP)
    fun key(c: Context, mode: Int = mode(c)) = p(c).getString("key_$mode", "") ?: ""
    fun rawModel(c: Context, mode: Int = mode(c)) = p(c).getString("model_$mode", "") ?: ""
    fun model(c: Context, mode: Int = mode(c)): String =
        rawModel(c, mode).ifBlank { if (mode == MODE_GEMINI) "gemini-2.5-flash" else "claude-haiku-5-5" }
    fun wander(c: Context) = p(c).getBoolean("wander", true)
}
