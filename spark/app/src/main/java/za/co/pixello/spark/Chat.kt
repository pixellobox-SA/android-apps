package za.co.pixello.spark

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
import java.io.ByteArrayOutputStream

data class Turn(val fromUser: Boolean, val text: String)

/** The current conversation: one screenshot + the back-and-forth about it. */
object Chat {
    const val FIRST_PROMPT = "Have a look at what's on my screen and help me with it."

    val turns = mutableListOf<Turn>()
    var shot: Bitmap? = null
    var shotB64: String? = null

    @Synchronized
    fun start(bmp: Bitmap) {
        turns.clear()
        shot = bmp
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
        shotB64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        turns.add(Turn(true, FIRST_PROMPT))
    }

    @Synchronized
    fun add(fromUser: Boolean, text: String) {
        turns.add(Turn(fromUser, text))
    }

    @Synchronized
    fun snapshot(): List<Turn> = turns.toList()
}

/** Free route: save the screenshot and open it in the official Claude app. */
object Share {
    private const val CLAUDE_PACKAGE = "com.anthropic.claude"

    fun toClaude(c: Context, bmp: Bitmap?, text: String) {
        val send = Intent(Intent.ACTION_SEND)
        val uri = bmp?.let { save(c, it) }
        if (uri != null) {
            send.type = "image/jpeg"
            send.putExtra(Intent.EXTRA_STREAM, uri)
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            send.type = "text/plain"
        }
        send.putExtra(Intent.EXTRA_TEXT, text)
        send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            c.startActivity(Intent(send).setPackage(CLAUDE_PACKAGE))
        } catch (e: ActivityNotFoundException) {
            c.startActivity(Intent.createChooser(send, "Send to…").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Saves into Pictures/Spark so other apps can open it. */
    private fun save(c: Context, bmp: Bitmap): Uri? = try {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "spark_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Spark")
        }
        val uri = c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        uri?.let { u -> c.contentResolver.openOutputStream(u)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        uri
    } catch (e: Exception) {
        null
    }
}
