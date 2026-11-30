package net.iothing.iowall

import android.Manifest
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

    override fun onResume() {
        super.onResume()
        hideBars()
        Kiosk.apply(this)
        Kiosk.lock(this)
        Voice.sync(this)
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
        val pct = if (atNight) Prefs.nightBright else Prefs.dayBright
        val lp = window.attributes
        val want = if (atNight && pct == 0) 0.01f else (pct.coerceIn(1, 100) / 100f)
        if (lp.screenBrightness != want) {
            lp.screenBrightness = want
            window.attributes = lp
        }
        dark.value = atNight && pct == 0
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
