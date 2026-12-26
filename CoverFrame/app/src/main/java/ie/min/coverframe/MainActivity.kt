package ie.min.coverframe

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

private val BACKGROUND = Color.rgb(14, 15, 20)
private val SURFACE = Color.rgb(27, 29, 38)
private val ACCENT = Color.rgb(124, 108, 255)
private val DANGER = Color.rgb(196, 64, 80)
private val TEXT = Color.rgb(242, 242, 247)
private val MUTED = Color.rgb(150, 153, 170)

class MainActivity : ComponentActivity() {

    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }

    private lateinit var preview: ImageView
    private lateinit var hint: TextView
    private lateinit var status: TextView
    private lateinit var fillChip: TextView
    private lateinit var fitChip: TextView
    private lateinit var overlayRow: TextView
    private lateinit var shizukuRow: TextView
    private lateinit var mainButton: TextView

    private val picker = registerForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) save(uri)
    }
    private val notifications = registerForActivityResult(RequestPermission()) {}

    // Held in a field because SharedPreferences only keeps a weak reference.
    private val prefsChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        runOnUiThread { refresh() }
    }
    private val permissionResult =
        Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { refresh() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            SystemBarStyle.dark(Color.TRANSPARENT),
            SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        buildUi()
        Shizuku.addRequestPermissionResultListener(permissionResult)
        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        prefs.registerOnSharedPreferenceChangeListener(prefsChanged)
        preview.setImageDrawable(Pictures.load(this))
        refresh()
    }

    override fun onPause() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefsChanged)
        super.onPause()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int = 20) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun text(value: String, size: Float, color: Int = TEXT) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    private fun button(label: String, color: Int, action: () -> Unit) = text(label, 16f).apply {
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        minHeight = dp(56)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        paint(this, color)
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    private fun paint(view: View, color: Int) {
        view.background = RippleDrawable(
            ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), rounded(color), null
        )
    }

    private fun spaced(top: Int = 12) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun buildUi() {
        preview = ImageView(this)
        hint = text("Tap to choose a photo or GIF", 15f, MUTED).apply { gravity = Gravity.CENTER }
        val card = FrameLayout(this).apply {
            background = rounded(SURFACE, 28)
            clipToOutline = true
            addView(preview, FrameLayout.LayoutParams(-1, -1))
            addView(hint, FrameLayout.LayoutParams(-1, -1))
            setOnClickListener { choose() }
        }

        status = text("", 14f, MUTED).apply { gravity = Gravity.CENTER }
        fillChip = button("Fill", SURFACE) { setFill(true) }
        fitChip = button("Fit", SURFACE) { setFill(false) }
        val chips = LinearLayout(this).apply {
            addView(fillChip, LinearLayout.LayoutParams(0, -2, 1f))
            addView(fitChip, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        }
        overlayRow = button("", SURFACE) { allowOverlay() }
        shizukuRow = button("", SURFACE) { allowShizuku() }
        mainButton = button("", ACCENT) { toggle() }

        val controls = column().apply {
            addView(text("CoverFrame", 30f).apply { typeface = Typeface.DEFAULT_BOLD })
            addView(text("Your picture on the back of your Fold", 14f, MUTED))
            addView(button("Choose photo or GIF", SURFACE) { choose() }, spaced(20))
            addView(chips, spaced())
            addView(overlayRow, spaced(20))
            addView(shizukuRow, spaced())
            addView(mainButton, spaced(20))
            addView(status, spaced())
        }
        val scroll = ScrollView(this).apply { addView(controls) }

        val wide = resources.configuration.screenWidthDp >= 600
        val root = LinearLayout(this).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setBackgroundColor(BACKGROUND)
            if (wide) {
                addView(card, LinearLayout.LayoutParams(0, -1, 1f))
                addView(scroll, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(20) })
            } else {
                addView(card, LinearLayout.LayoutParams(-1, 0, 2f))
                addView(scroll, LinearLayout.LayoutParams(-1, 0, 3f).apply { topMargin = dp(20) })
            }
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                view.setPadding(
                    bars.left + dp(20), bars.top + dp(16),
                    bars.right + dp(20), bars.bottom + dp(16)
                )
                insets
            }
        }
        setContentView(root)
    }

    private fun refresh() {
        val fill = prefs.getBoolean("fill", true)
        paint(fillChip, if (fill) ACCENT else SURFACE)
        paint(fitChip, if (fill) SURFACE else ACCENT)
        preview.scaleType =
            if (fill) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        hint.visibility = if (Pictures.file(this).exists()) View.GONE else View.VISIBLE
        overlayRow.text =
            if (Settings.canDrawOverlays(this)) "✓  Appear on top allowed" else "Allow appear on top"
        shizukuRow.text = when {
            !Shell.running() -> "Shizuku isn't running. Tap to open it"
            !Shell.allowed() -> "Allow Shizuku access"
            else -> "✓  Shizuku connected"
        }
        val on = prefs.getBoolean("enabled", false)
        mainButton.text = if (on) "Stop" else "Start"
        paint(mainButton, if (on) DANGER else ACCENT)
        status.text = if (on) prefs.getString("status", "Starting") else "Off"
    }

    private fun choose() =
        picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))

    private fun setFill(fill: Boolean) {
        prefs.edit().putBoolean("fill", fill).apply()
        apply()
        refresh()
    }

    /** Redraws the cover screen if the service is meant to be running. */
    private fun apply() {
        if (prefs.getBoolean("enabled", false)) {
            startForegroundService(Intent(this, CoverService::class.java))
        }
    }

    private fun allowOverlay() = startActivity(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
    )

    private fun allowShizuku() {
        if (!Shell.running()) {
            val app = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
            if (app != null) startActivity(app)
        } else if (!Shell.allowed()) {
            Shizuku.requestPermission(1)
        }
    }

    private fun toggle() {
        if (prefs.getBoolean("enabled", false)) {
            prefs.edit().putBoolean("enabled", false).apply()
            stopService(Intent(this, CoverService::class.java))
        } else {
            when {
                !Pictures.file(this).exists() -> choose()
                !Settings.canDrawOverlays(this) -> allowOverlay()
                !Shell.allowed() -> allowShizuku()
                else -> {
                    prefs.edit().putBoolean("enabled", true).putString("status", "Starting").apply()
                    apply()
                }
            }
        }
        refresh()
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
            refresh()
            if (ok) apply() else status.text = "Couldn't open that image."
        }
    }
}
