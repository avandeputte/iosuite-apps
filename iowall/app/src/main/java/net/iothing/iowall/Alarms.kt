package net.iothing.iowall

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Calendar

/** A timer: it rings at [endsAt] (this tablet's clock, ms). The family's timers come from the start page (/api/timers),
 *  so one started here counts down on every start page too, and one started in the kitchen rings here; [local]: one
 *  the start page could not be told of, kept on the tablet alone. */
data class WallTimer(val id: Long, val seconds: Int, val endsAt: Long, val label: String = "", val by: String = "", val local: Boolean = false) {
    /** "Pasta", "10 min", "1 h 30 min". */
    val name: String
        get() = label.ifEmpty {
            val m = seconds / 60
            when {
                seconds < 60 -> "$seconds s"
                m < 60 -> "$m min"
                m % 60 == 0 -> "${m / 60} h"
                else -> "${m / 60} h ${m % 60} min"
            }
        }
}

/** What rings now, if anything; [timer]: the timer it is, null for an alarm. */
data class Ringing(val what: String, val since: Long, val timer: WallTimer? = null)

/**
 * Timers and alarms, and their sound. The timers are the family's (the start page's kitchen timers): shown on every
 * start page, started and stopped from any of them. The alarms are this tablet's own, as the firmware's: by weekday or
 * once, with snooze. A tick every second from MainActivity drives both ([tick]); the sound is the tablet's alarm sound
 * on the alarm stream, at Settings' volume.
 */
object Alarms {
    const val ALARMS = 4
    private const val RING_MAX_MS = 10 * 60_000L   // a ring nobody stops ends by itself after ten minutes

    private lateinit var app: Context
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var ringtone: Ringtone? = null
    private var lastMinute = -1L
    private var snoozeUntil = 0L
    private var snoozeWhat = ""
    private val rung = mutableSetOf<Long>()        // the timers that rang here already
    private var synced = false

    private val _timers = MutableStateFlow<List<WallTimer>>(emptyList())
    /** Running ones, and the family's that ended a moment ago and nobody dismissed yet. */
    val timers: StateFlow<List<WallTimer>> = _timers
    private val _ringing = MutableStateFlow<Ringing?>(null)
    val ringing: StateFlow<Ringing?> = _ringing

    fun init(c: Context) {
        app = c.applicationContext
        io.launch {
            while (true) {
                if (Prefs.token.isNotEmpty()) runCatching { sync() }
                delay(if (_timers.value.any { !it.local }) 3_000 else 8_000)
            }
        }
    }

    /** The family's timers as the start page has them now. */
    private fun sync() {
        val r = Api.get("/api/timers")
        val o = (if (r.status == 200) r.json() else null) ?: return
        val now = System.currentTimeMillis()
        val off = now - o.optLong("now") * 1000   // the server's clock against this tablet's
        val items = o.optJSONArray("items").objects().map {
            WallTimer(it.optLong("id"), it.optInt("seconds"), it.optLong("endsAt") * 1000 + off, it.str("label"), it.str("by"))
        }
        synchronized(this) {
            // what ended before the wall was looking does not ring now
            if (!synced) items.filter { it.endsAt < now - 90_000 }.forEach { rung += it.id }
            synced = true
            rung.retainAll(items.map { it.id }.toSet() + _timers.value.filter { it.local }.map { it.id })
            // one that got more time elsewhere rings again when it ends
            items.filter { it.endsAt > now }.forEach { rung -= it.id }
            _timers.value = (items + _timers.value.filter { it.local }).sortedBy { it.endsAt }
        }
        // silenced on another screen: silent here too
        _ringing.value?.timer?.let { t -> if (!t.local && items.none { it.id == t.id && it.endsAt <= now }) silence() }
    }

    fun startTimer(minutes: Int, label: String = "") = startTimerOf(minutes * 60, label)

    /** A timer of so many seconds (by voice: "ninety seconds"). */
    fun startTimerOf(seconds: Int, label: String = "") {
        if (seconds <= 0) return
        beep()
        io.launch {
            val r = Api.post("/api/timers", JSONObject().put("seconds", seconds).put("label", label))
            if (r.ok) {
                runCatching { sync() }
            } else {
                // the start page did not take it: the tablet keeps it alone
                val now = System.currentTimeMillis()
                synchronized(this@Alarms) {
                    _timers.value = (_timers.value + WallTimer(-now, seconds, now + seconds * 1000L, label, local = true)).sortedBy { it.endsAt }
                }
            }
        }
    }

    /** Stops a running timer, or dismisses one that ended, on every screen. */
    fun cancelTimer(t: WallTimer) {
        synchronized(this) { _timers.value = _timers.value.filterNot { it.id == t.id } }
        if (!t.local) io.launch {
            Api.request("DELETE", "/api/timers/${t.id}")
            runCatching { sync() }
        }
    }

    /** More time; an ended one starts again from now. */
    fun more(t: WallTimer, seconds: Int = 60) {
        if (_ringing.value?.timer?.id == t.id) silence()
        if (t.local) {
            val now = System.currentTimeMillis()
            synchronized(this) {
                rung -= t.id
                _timers.value = (_timers.value.filterNot { it.id == t.id } + t.copy(endsAt = maxOf(t.endsAt, now) + seconds * 1000L)).sortedBy { it.endsAt }
            }
        } else io.launch {
            Api.post("/api/timers/${t.id}/more", JSONObject().put("seconds", seconds))
            runCatching { sync() }
        }
    }

    /** Called every second. */
    fun tick() {
        val now = System.currentTimeMillis()
        val due = synchronized(this) { _timers.value.firstOrNull { it.endsAt <= now && it.id !in rung }?.also { rung += it.id } }
        if (due != null) ring("${due.name} timer", due)
        if (snoozeUntil in 1..now) {
            snoozeUntil = 0
            ring(snoozeWhat)
        }
        val minute = now / 60_000
        if (minute != lastMinute) {
            lastMinute = minute
            val cal = Calendar.getInstance()
            val dow = cal.get(Calendar.DAY_OF_WEEK) - 1   // 0 Sunday
            val list = Prefs.alarms
            var changed = false
            val after = list.map { a ->
                if (a.on && a.hour == cal.get(Calendar.HOUR_OF_DAY) && a.minute == cal.get(Calendar.MINUTE) &&
                    (a.days == 0 || (a.days shr dow and 1) == 1)) {
                    ring(a.label.ifEmpty { "Alarm" })
                    if (a.days == 0) { changed = true; a.copy(on = false) } else a
                } else a
            }
            if (changed) Prefs.alarms = after
        }
        _ringing.value?.let { if (now - it.since > RING_MAX_MS) silence() }
    }

    private fun volume() {
        val am = app.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, (max * Prefs.volume / 100).coerceIn(1, max), 0) }
    }

    fun ring(what: String, timer: WallTimer? = null) {
        if (_ringing.value != null) return
        _ringing.value = Ringing(what, System.currentTimeMillis(), timer)
        volume()
        val uri = RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        ringtone = RingtoneManager.getRingtone(app, uri)?.apply {
            audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            isLooping = true
            play()
        }
        if (ringtone == null) beep()
    }

    private fun silence() {
        ringtone?.stop()
        ringtone = null
        _ringing.value = null
    }

    /** Stop: the ring ends; a timer is dismissed on every screen. */
    fun stop() {
        val t = _ringing.value?.timer
        silence()
        if (t != null) cancelTimer(t)
    }

    fun snooze() {
        val r = _ringing.value ?: return
        silence()
        snoozeWhat = r.what
        snoozeUntil = System.currentTimeMillis() + Prefs.snoozeMin * 60_000L
    }

    /** A short beep at the alarm's volume: a timer started, a volume tried. */
    fun beep() {
        volume()
        runCatching {
            val t = ToneGenerator(AudioManager.STREAM_ALARM, 80)
            t.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ t.release() }, 400)
        }
    }
}
