package ie.min.coverframe

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {

    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private lateinit var preview: ImageView
    private lateinit var message: TextView

    private val picker = registerForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) save(uri)
    }
    private val notifications = registerForActivityResult(RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        preview = ImageView(this)
        message = TextView(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, pad / 2, 0, pad / 2)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(pad, pad, pad, pad)
            addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(message)
        }
        fun button(label: String, action: () -> Unit) = root.addView(Button(this).apply {
            text = label
            setOnClickListener { action() }
        })
        button("Choose photo or GIF") {
            picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        }
        button("Switch fill / fit") {
            prefs.edit().putBoolean("fill", !prefs.getBoolean("fill", true)).apply()
            message.text = "Press Start to apply."
        }
        button("Start") { start() }
        button("Stop") {
            prefs.edit().putBoolean("enabled", false).apply()
            stopService(Intent(this, CoverService::class.java))
            message.text = "Stopped."
        }
        setContentView(root)
        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onResume() {
        super.onResume()
        preview.setImageDrawable(Pictures.load(this))
        message.text = prefs.getString("status", "Pick a picture, then press Start.")
    }

    private fun start() {
        when {
            !Pictures.file(this).exists() -> message.text = "Choose a picture first."
            !Settings.canDrawOverlays(this) -> {
                message.text = "Allow 'appear on top', then press Start again."
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }
            !Shell.running() -> message.text = "Shizuku isn't running. Open Shizuku and start it."
            !Shell.allowed() -> {
                message.text = "Allow Shizuku access, then press Start again."
                Shizuku.requestPermission(1)
            }
            else -> {
                prefs.edit().putBoolean("enabled", true).apply()
                startForegroundService(Intent(this, CoverService::class.java))
                message.text = "Started. You can leave the app now."
            }
        }
    }

    private fun save(uri: Uri) {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)!!.use { input ->
                        Pictures.file(this@MainActivity).outputStream().use { input.copyTo(it) }
                    }
                }.isSuccess
            }
            preview.setImageDrawable(Pictures.load(this@MainActivity))
            message.text = if (ok) "Press Start to show it." else "Couldn't open that image."
        }
    }
}
