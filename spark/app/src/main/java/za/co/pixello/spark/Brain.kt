package za.co.pixello.spark

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Sends the screenshot + chat to the chosen AI and returns its reply text. Call off the main thread. */
object Brain {
    private const val SYSTEM = """You are Spark, a tiny playful orange helper floating on the user's Android phone.
With the first message you get a screenshot of whatever is on screen under you (ignore the little orange character with googly eyes if you see it - that's you).
Work out what the user is looking at and give the most useful help: answer the question on screen, summarise it, explain it, or suggest the next step.
Your first reply appears in a small speech bubble: keep it under 60 words, plain text, no markdown, friendly and a little cheeky.
Follow-up replies can be longer if needed, still plain text. Use South African English."""

    fun ask(c: Context, turns: List<Turn>, imageB64: String?): String = try {
        val key = Prefs.key(c)
        if (key.isBlank()) "I need an API key first. Open the Spark app and add one."
        else when (Prefs.mode(c)) {
            Prefs.MODE_GEMINI -> gemini(key, Prefs.model(c), turns, imageB64)
            else -> anthropic(key, Prefs.model(c), turns, imageB64)
        }.trim().ifBlank { "Hmm, I came up empty. Try me again?" }
    } catch (e: Exception) {
        "Eish, I couldn't reach my brain: ${e.message}"
    }

    private fun anthropic(key: String, model: String, turns: List<Turn>, img: String?): String {
        val messages = JSONArray()
        turns.forEachIndexed { i, t ->
            val content = JSONArray()
            if (i == 0 && img != null) {
                content.put(JSONObject().put("type", "image").put("source",
                    JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", img)))
            }
            content.put(JSONObject().put("type", "text").put("text", t.text))
            messages.put(JSONObject().put("role", if (t.fromUser) "user" else "assistant").put("content", content))
        }
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", 600)
            .put("system", SYSTEM)
            .put("messages", messages)
        val res = post("https://api.anthropic.com/v1/messages",
            mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"), body)
        val parts = res.getJSONArray("content")
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val o = parts.getJSONObject(i)
            if (o.optString("type") == "text") sb.append(o.optString("text"))
        }
        return sb.toString()
    }

    private fun gemini(key: String, model: String, turns: List<Turn>, img: String?): String {
        val contents = JSONArray()
        turns.forEachIndexed { i, t ->
            val parts = JSONArray()
            if (i == 0 && img != null) {
                parts.put(JSONObject().put("inline_data",
                    JSONObject().put("mime_type", "image/jpeg").put("data", img)))
            }
            parts.put(JSONObject().put("text", t.text))
            contents.put(JSONObject().put("role", if (t.fromUser) "user" else "model").put("parts", parts))
        }
        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM))))
            .put("contents", contents)
        val res = post("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
            mapOf("x-goog-api-key" to key), body)
        val parts = res.getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts")
        val sb = StringBuilder()
        for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text"))
        return sb.toString()
    }

    private fun post(url: String, headers: Map<String, String>, body: JSONObject): JSONObject {
        val con = URL(url).openConnection() as HttpURLConnection
        con.requestMethod = "POST"
        con.connectTimeout = 20_000
        con.readTimeout = 90_000
        con.doOutput = true
        con.setRequestProperty("content-type", "application/json")
        headers.forEach { (k, v) -> con.setRequestProperty(k, v) }
        con.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = con.responseCode
        val stream = if (code in 200..299) con.inputStream else con.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) {
            val msg = try { JSONObject(text).optJSONObject("error")?.optString("message") } catch (e: Exception) { null }
            throw IOException("error $code - ${msg ?: text.take(160)}")
        }
        return JSONObject(text)
    }
}
