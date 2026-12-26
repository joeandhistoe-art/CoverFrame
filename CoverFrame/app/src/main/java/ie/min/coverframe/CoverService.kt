package ie.min.coverframe

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Display
import android.view.View
import android.view.WindowManager
import java.util.concurrent.Executors
import rikka.shizuku.Shizuku

class CoverService : Service(), SensorEventListener, DisplayManager.DisplayListener {

    private val main = Handler(Looper.getMainLooper())
    private val shell = Executors.newSingleThreadExecutor()
    private val displays by lazy { getSystemService(DisplayManager::class.java) }
    private val sensors by lazy { getSystemService(SensorManager::class.java) }

    private var view: View? = null
    private var viewManager: WindowManager? = null
    private var open = true
    private var screenOn = true
    private var wanted = false
    private var stateId: String? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOn = intent.action != Intent.ACTION_SCREEN_OFF
            update()
        }
    }

    // Shizuku can come up well after the phone has booted.
    private val shizukuReady = Shizuku.OnBinderReceivedListener {
        wanted = false
        update()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Cover screen", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(1, notification("Starting"), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        screenOn = getSystemService(PowerManager::class.java).isInteractive
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        })
        displays.registerDisplayListener(this, main)
        Shizuku.addBinderReceivedListenerSticky(shizukuReady, main)
        sensors.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        detach() // picks up a changed image or scale setting
        wanted = false
        update()
        return START_STICKY
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(shizukuReady)
        sensors.unregisterListener(this)
        displays.unregisterDisplayListener(this)
        unregisterReceiver(screenReceiver)
        wanted = false
        main.removeCallbacksAndMessages(null)
        detach()
        shell.execute { reset() }
        shell.shutdown()
        super.onDestroy()
    }

    // The override hides the real posture from Android, so read the hinge directly.
    override fun onSensorChanged(event: SensorEvent) {
        val angle = event.values[0]
        val now = if (open) angle > 140 else angle > 160
        if (now != open) {
            open = now
            update()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDisplayAdded(displayId: Int) = attach()
    override fun onDisplayChanged(displayId: Int) = attach()
    override fun onDisplayRemoved(displayId: Int) {
        if (view?.display?.displayId == displayId) detach()
    }

    private fun update() {
        if (!Shell.allowed()) {
            wanted = false
            detach()
            status("Waiting for Shizuku")
            return
        }
        val show = open && screenOn
        if (show == wanted) return
        wanted = show
        if (!show) detach()
        shell.execute {
            runCatching {
                if (show) {
                    Shell.run("cmd", "device_state", "state", concurrentState())
                    main.postDelayed({ attach() }, 500)
                    main.postDelayed({ attach(report = true) }, 2000)
                } else {
                    reset()
                    status("Paused while folded or locked")
                }
            }.onFailure { status("Failed: ${it.message}") }
        }
    }

    private fun concurrentState(): String = stateId ?: run {
        val states = Shell.run("cmd", "device_state", "print-states")
        val match = Regex("identifier=(\\d+),\\s*name='?CONCURRENT_INNER_DEFAULT").find(states)
        checkNotNull(match) { "No dual-screen state on this phone" }.groupValues[1]
            .also { stateId = it }
    }

    private fun reset() {
        runCatching { Shell.run("cmd", "device_state", "state", "reset") }
            .onFailure { Log.e(TAG, "Reset failed", it) }
    }

    private fun coverDisplay(): Display? {
        val rear = displays.getDisplays("android.hardware.display.category.REAR")
        return (rear + displays.displays).firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }
    }

    private fun attach(report: Boolean = false) {
        if (!wanted || view != null) return
        val display = coverDisplay()
        if (display == null) {
            if (report) status("Cover screen not visible to apps")
            return
        }
        runCatching {
            val context = createDisplayContext(display)
                .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            val manager = context.getSystemService(WindowManager::class.java)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.OPAQUE
            )
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            params.fitInsetsTypes = 0
            val picture = Pictures.view(context)
            manager.addView(picture, params)
            view = picture
            viewManager = manager
            status("Showing on the cover screen")
        }.onFailure { status("Couldn't draw: ${it.message}") }
    }

    private fun detach() {
        view?.let { runCatching { viewManager?.removeView(it) } }
        view = null
        viewManager = null
    }

    private fun status(text: String) {
        getSharedPreferences("settings", MODE_PRIVATE).edit().putString("status", text).apply()
        main.post {
            if (!shell.isShutdown) {
                getSystemService(NotificationManager::class.java).notify(1, notification(text))
            }
        }
    }

    private fun notification(text: String): Notification {
        val stop = PendingIntent.getService(
            this, 0, Intent(this, CoverService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setContentTitle("CoverFrame")
            .setContentText(text)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    companion object {
        const val STOP = "ie.min.coverframe.STOP"
        private const val CHANNEL = "cover"
        private const val TAG = "CoverFrame"
    }
}
