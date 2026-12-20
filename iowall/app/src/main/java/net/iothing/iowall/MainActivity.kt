package net.iothing.iowall

import android.Manifest
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.app.AppOpsManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.Process
import android.util.Log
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

/** What the dark has made of the screen: nothing, off (black until the tablet has turned it off), or black with a
 *  faint clock. */
enum class Dark { NO, OFF, CLOCK }

/** The one screen of the tablet: the wall, or setting up. It is the home screen, pinned when it may be (Kiosk). */
class MainActivity : ComponentActivity() {
    private companion object {
        const val DARK_LUX = 3f           // the room is dark from here down,
        const val LIT_LUX = 8f            // and lit again from here up (the screen's own glow must not count)
        const val DARK_AFTER_MS = 10_000L // dark for this long before the wall gives way
    }

    private val model: WallModel by viewModels()

    /** The screen is black (and soon off) or a faint clock: the next touch only lights it. */
    private val dark = MutableStateFlow(Dark.NO)
    private var lastTouch = 0L
    private var hushing = false   // the touch under way ended what the voice was doing, and is not passed on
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
        front = true
        hideBars()
        Kiosk.apply(this)
        Kiosk.lock(this)
        Voice.sync(this)
        Music.sync(this)
    }

    override fun onPause() {
        super.onPause()
        // something else came to the front; a screen that went off leaves the wall where it was
        if (power.isInteractive) front = false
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
            val wasDark = dark.value != Dark.NO
            lastTouch = System.currentTimeMillis()
            // a touch anywhere ends what the voice is doing: the question it took for one, the long answer it is saying.
            // That touch does nothing else, but while something rings, where it may be the press of Stop
            hushing = Voice.hush() && Alarms.ringing.value == null
            if (wasDark) {
                dark.value = Dark.NO
                night()
                return true   // this touch only lights the screen
            }
            night()
        }
        if (dark.value != Dark.NO) return true
        if (hushing) {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) hushing = false
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    fun inNight(hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Boolean {
        val from = Prefs.nightFrom
        val to = Prefs.nightTo
        if (from == to) return false
        return if (from < to) hour in from until to else hour >= from || hour < to
    }

    /** The screen's brightness by the hour, as the firmware: dim at night, a touch lights it for 30 seconds. And in a
     *  dark room (the light sensor; without one, the night's hours) the wall gives way to a faint clock on black, or
     *  the screen turns off, as Settings say (Prefs.inDark). */
    private fun night() {
        val now = System.currentTimeMillis()
        if (asleep && power.isInteractive) {
            asleep = false
            Log.i(TAG, "night: the screen is on again")
            // not at the wall's asking: someone pressed the tablet's button, and that is a touch
            if (now - askedOn > 10_000) lastTouch = now
        }
        if (seen >= 0) lux = if (lux < 0) seen else lux * 0.7f + seen * 0.3f
        // what is asked and answered is to be seen, in the dark too
        if (Voice.state.value !is VoiceState.Idle) lastTouch = now
        val touched = now - lastTouch < 30_000
        val awake = touched || Alarms.ringing.value != null
        val atNight = inNight() && !awake

        if (lux in 0f..DARK_LUX) {
            if (darkSince == 0L) darkSince = now
        } else if (lux < 0 || lux >= LIT_LUX) darkSince = 0L   // between the two it stays what it was
        val roomDark = if (lux < 0) inNight() else darkSince != 0L && now - darkSince >= DARK_AFTER_MS
        val inDark = Prefs.inDark
        val dim = inDark != Prefs.DARK_NOTHING && roomDark && !awake

        val pct = if (atNight) Prefs.nightBright else if (Prefs.autoBright && lux >= 0) (Prefs.dayBright * roomFactor()).toInt() else Prefs.dayBright
        val black = atNight && pct == 0
        val lp = window.attributes
        // 0 asks for the least light the screen gives, not for none (a hundredth is two or three times that): it is
        // what the clock of a dark room gets, and the night at "Lowest" (1)
        val want = if (dim || black || pct <= 1) 0f else pct.coerceAtMost(100) / 100f
        if (lp.screenBrightness != want) {
            lp.screenBrightness = want
            window.attributes = lp
        }
        // the night's brightness all the way down is the same as a dark room: the clock when that is chosen, else off
        val to = if (!dim && !black) Dark.NO else if (inDark == Prefs.DARK_CLOCK) Dark.CLOCK else Dark.OFF
        if (to != dark.value) {
            Log.i(TAG, "night: the screen is ${to.name.lowercase()}, the room ${if (lux < 0) "unknown" else "%.1f lux".format(lux)}")
            dark.value = to
        }
        screen(to == Dark.OFF, now)
    }

    // ------------------------------------------------------------------ the screen, off and on

    private val power by lazy { getSystemService(PowerManager::class.java) }
    private var front = false      // the wall is what the tablet shows (or would, were its screen on)
    private var asleep = false     // the screen is off, and the wall wanted it so
    private var askedOff = 0L
    private var askedOn = 0L
    private var lookedAt = 0L
    private var ticking: PowerManager.WakeLock? = null

    /** A black picture still glows on a screen with a light behind it, so off is asked of the tablet itself: the
     *  device owner may turn the screen off; without it the screen is only no longer kept on, and Android's own
     *  timeout turns it off. A screen that is off feels no touch. It comes back on for what rings, for what is
     *  said to the wall, when the room is lit again and when the night is over (asked for here), and by the
     *  tablet's own button. */
    private fun screen(off: Boolean, now: Long) {
        val lit = power.isInteractive
        val kept = window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        if (off) {
            if (!lit) {
                if (!asleep) {
                    asleep = true
                    Log.i(TAG, "night: the screen is off")
                }
                tick(true)
                // the light sensor speaks only of a change, and may sleep with the screen: asked again every minute,
                // it says what the room is now
                if (now - lookedAt >= 60_000) {
                    lookedAt = now
                    Log.i(TAG, "night: the screen is off, the room ${if (lux < 0) "unknown" else "%.1f lux, said %d s ago".format(lux, (now - seenAt) / 1000)}")
                    listenToLight()
                }
            } else if (front && now - askedOff >= 5_000) {
                askedOff = now
                lookedAt = now
                tick(true)
                runCatching { setTurnScreenOn(false) }
                val owner = Kiosk.screenOff(this)
                if (!owner && kept) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                Log.i(TAG, "night: the screen is asked off${if (owner) "" else " (not the device owner: by Android's timeout)"}, turning it on is ${mayTurnOn()}")
            }
            return
        }
        if (lit) {
            tick(false)
            if (!kept) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else if ((asleep || Alarms.ringing.value != null || Voice.state.value !is VoiceState.Idle) && now - askedOn >= 5_000) {
            askedOn = now
            Log.i(TAG, "night: the screen is asked on")
            // three ways, since Android's versions differ in which they allow: the window says so, a wake lock that
            // wakes, and the wall brought to the front
            runCatching { setTurnScreenOn(true) }
            runCatching {
                @Suppress("DEPRECATION")
                power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "iowall:on").acquire(3_000)
            }.onFailure { Log.w(TAG, "night: the wake lock", it) }
            runCatching {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }.onFailure { Log.w(TAG, "night: the wall to the front", it) }
        }
    }

    /** While the screen is off the tablet must not sleep: the wall still counts the seconds to an alarm. */
    private fun tick(on: Boolean) {
        runCatching {
            val l = ticking ?: power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "iowall:tick").also {
                it.setReferenceCounted(false)
                ticking = it
            }
            if (on) {
                if (!l.isHeld) l.acquire()
            } else if (l.isHeld) l.release()
            Unit
        }.onFailure { Log.w(TAG, "night: the tick", it) }
    }

    /** For the log: what Android says of this app turning the screen on (0 allowed, 3 its default). */
    private fun mayTurnOn(): String = if (Build.VERSION.SDK_INT < 29) "not asked" else runCatching {
        getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow("android:turn_screen_on", Process.myUid(), packageName).toString()
    }.getOrDefault("unknown")

    // ------------------------------------------------------------------ the room's light

    /** The room's light in lux: what the sensor said last (it speaks only when the light changes), and that smoothed
     *  once a second; -1 until the sensor has spoken (or when the tablet has none). */
    private var seen = -1f
    private var seenAt = 0L
    private var lux = -1f
    private var darkSince = 0L   // since when the room has been dark; 0: it is not
    private val light = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            if (seen < 0) Log.i(TAG, "night: the light sensor speaks, ${e.values[0]} lux")
            seen = e.values[0]
            seenAt = System.currentTimeMillis()
        }

        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    /** Whether the tablet tells how light the room is. */
    fun seesLight() = lux >= 0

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

    /** Listens to the light sensor, from now: it then says what the room is at once. */
    private fun listenToLight() {
        runCatching {
            val sm = getSystemService(SensorManager::class.java)
            sm.unregisterListener(light)
            sm.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { sm.registerListener(light, it, SensorManager.SENSOR_DELAY_NORMAL) }
        }
    }

    override fun onStart() {
        super.onStart()
        listenToLight()
    }

    override fun onStop() {
        super.onStop()
        // a screen that the wall turned off comes back on with the light: it goes on listening
        if (dark.value != Dark.OFF) getSystemService(SensorManager::class.java).unregisterListener(light)
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { getSystemService(SensorManager::class.java).unregisterListener(light) }
        tick(false)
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
