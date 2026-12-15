package za.co.pixello.spark

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Toast

/** Invisible screen that shows Android's "allow screen capture?" prompt, then starts Spark. */
class ConsentActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            @Suppress("DEPRECATION")
            startActivityForResult(mpm.createScreenCaptureIntent(), 7)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && data != null) {
            startForegroundService(Intent(this, BuddyService::class.java)
                .setAction(BuddyService.ACTION_START)
                .putExtra("code", resultCode)
                .putExtra("data", data)
                .putExtra("look", intent.getBooleanExtra("look", false)))
        } else {
            Toast.makeText(this, "Spark needs to see the screen to help.", Toast.LENGTH_LONG).show()
        }
        finish()
    }
}
