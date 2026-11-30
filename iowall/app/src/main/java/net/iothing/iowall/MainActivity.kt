package net.iothing.iowall

import android.Manifest
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar
import net.iothing.iowall.ui.WallRoot

/** The one screen of the tablet: the wall, or setting up. It is the home screen, pinned when it may be (Kiosk). */
class MainActivity : ComponentActivity() {
    private val model: WallModel by viewModels()

    /** The night has turned the screen black (night brightness 0): the next touch only lights it. */
    private val dark = MutableStateFlow(false)
    private var lastTouch = 0L
    private var lastUpdateDay = -1
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { Voice.sync(this) }

    /** Settings turned "Hey Jarvis" on or off: the microphone is asked for when it is not allowed yet. */
    fun voiceChanged() {
        if (Prefs.listen && !Voice.allowed(this)) {
            Kiosk.apply(this)   // the device owner allows it by itself
            if (!Voice.allowed(this)) askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
        Voice.sync(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fromHome = intent?.hasCategory(Intent.CATEGORY_HOME) == true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideBars()
        // Back does nothing on the wall itself (the panels close with it: BackHandler in the screens)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {}
        })
        val m = resources.displayMetrics
        model.screenW = maxOf(m.widthPixels, m.heightPixels)
        model.screenH = minOf(m.widthPixels, m.heightPixels)
        setContent { WallRoot(model, dark, this) }
        lifecycleScope.launch {
            while (true) {
                Alarms.tick()
                night()
                daily()
                delay(1000)
            }
        }
    }

    /** The wall came to the front by a press of Home (the tablet's home screen is the wall). */
    private var fromHome = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        fromHome = intent.hasCategory(Intent.CATEGORY_HOME)
    }

    override fun onResume() {
        super.onResume()
        // the tablet was given for a while (Settings › Leave the wall): Home goes to its own home screen
        val home = fromHome
        fromHome = false
        if (Kiosk.stillAway(this, home)) return
        hideBars()
        Kiosk.apply(this)
        Kiosk.lock(this)
        Voice.sync(this)
        Music.sync(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    private fun hideBars() {
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            val wasDark = dark.value
            lastTouch = System.currentTimeMillis()
            if (wasDark) {
                dark.value = false
                night()
                return true   // this touch only lights the screen
            }
            night()
        }
        if (dark.value) return true
        return super.dispatchTouchEvent(ev)
    }

    fun inNight(hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Boolean {
        val from = Prefs.nightFrom
        val to = Prefs.nightTo
        if (from == to) return false
        return if (from < to) hour in from until to else hour >= from || hour < to
    }

    /** The screen's brightness by the hour, as the firmware: dim at night, a touch lights it for 30 seconds. */
    private fun night() {
        val touched = System.currentTimeMillis() - lastTouch < 30_000
        val atNight = inNight() && !touched && Alarms.ringing.value == null
        val pct = if (atNight) Prefs.nightBright else if (Prefs.autoBright && lux >= 0) (Prefs.dayBright * roomFactor()).toInt() else Prefs.dayBright
        val lp = window.attributes
        val want = if (atNight && pct == 0) 0.01f else (pct.coerceIn(1, 100) / 100f)
        if (lp.screenBrightness != want) {
            lp.screenBrightness = want
            window.attributes = lp
        }
        dark.value = atNight && pct == 0
    }

    // ------------------------------------------------------------------ the room's light

    /** The room's light in lux, smoothed; -1 until the sensor has spoken (or when the tablet has none). */
    private var lux = -1f
    private val light = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val v = e.values[0]
            lux = if (lux < 0) v else lux * 0.8f + v * 0.2f
        }

        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    /** For Settings: what the light sensor says now. */
    fun roomNow(): String = if (lux < 0) "This tablet has no light sensor." else "The room now: ${lux.toInt()} lux, so ${(roomFactor() * 100).toInt()}% of it."

    /** How much of the day's brightness the room asks for: a dark room a fifth, a bright one all of it. */
    private fun roomFactor(): Float = when {
        lux < 3f -> 0.2f
        lux < 20f -> 0.35f
        lux < 80f -> 0.55f
        lux < 300f -> 0.8f
        else -> 1f
    }

    override fun onStart() {
        super.onStart()
        val sm = getSystemService(SensorManager::class.java)
        sm.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { sm.registerListener(light, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    override fun onStop() {
        super.onStop()
        getSystemService(SensorManager::class.java).unregisterListener(light)
    }

    /** At 3 AM: a newer build, when Settings allows it. */
    private suspend fun daily() {
        val c = Calendar.getInstance()
        val day = c.get(Calendar.DAY_OF_YEAR)
        if (c.get(Calendar.HOUR_OF_DAY) == 3 && day != lastUpdateDay) {
            lastUpdateDay = day
            if (Prefs.autoUpdate) Updater.checkAndUpdate(this)
        }
    }
}
