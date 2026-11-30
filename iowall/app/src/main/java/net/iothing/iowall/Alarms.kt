package net.iothing.iowall

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Calendar

/** A running timer: it rings at [endsAt] (ms). */
data class WallTimer(val id: Long, val minutes: Int, val endsAt: Long)

/** What rings now, if anything. */
data class Ringing(val what: String, val since: Long)

/**
 * Timers and alarms, and their sound, as the firmware's alarm.c: four timers, four alarms by weekday or once, snooze.
 * The wall is always on screen, so a tick every second from MainActivity is all that drives them ([tick]); the sound
 * is the tablet's alarm sound on the alarm stream, at Settings' volume.
 */
object Alarms {
    const val TIMERS = 4
    const val ALARMS = 4
    private const val RING_MAX_MS = 10 * 60_000L   // a ring nobody stops ends by itself after ten minutes

    private lateinit var app: Context
    private var ringtone: Ringtone? = null
    private var lastMinute = -1L
    private var snoozeUntil = 0L
    private var snoozeWhat = ""

    private val _timers = MutableStateFlow<List<WallTimer>>(emptyList())
    val timers: StateFlow<List<WallTimer>> = _timers
    private val _ringing = MutableStateFlow<Ringing?>(null)
    val ringing: StateFlow<Ringing?> = _ringing

    fun init(c: Context) {
        app = c.applicationContext
    }

    fun startTimer(minutes: Int) {
        if (_timers.value.size >= TIMERS || minutes <= 0) return
        val now = System.currentTimeMillis()
        _timers.value = (_timers.value + WallTimer(now, minutes, now + minutes * 60_000L)).sortedBy { it.endsAt }
        beep()
    }

    fun cancelTimer(id: Long) {
        _timers.value = _timers.value.filterNot { it.id == id }
    }

    /** Called every second. */
    fun tick() {
        val now = System.currentTimeMillis()
        val due = _timers.value.filter { it.endsAt <= now }
        if (due.isNotEmpty()) {
            _timers.value = _timers.value - due.toSet()
            ring(if (due.first().minutes == 1) "1 minute timer" else "${due.first().minutes} minute timer")
        }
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
        _ringing.value?.let { if (now - it.since > RING_MAX_MS) stop() }
    }

    private fun volume() {
        val am = app.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, (max * Prefs.volume / 100).coerceIn(1, max), 0) }
    }

    fun ring(what: String) {
        if (_ringing.value != null) return
        _ringing.value = Ringing(what, System.currentTimeMillis())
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

    fun stop() {
        ringtone?.stop()
        ringtone = null
        _ringing.value = null
    }

    fun snooze() {
        val r = _ringing.value ?: return
        stop()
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
