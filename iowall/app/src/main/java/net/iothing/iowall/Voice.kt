package net.iothing.iowall

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.tensorflow.lite.Interpreter
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.format.DateTimeFormatter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.concurrent.thread
import kotlin.math.sqrt

/** What the voice is doing, for the screen. */
sealed interface VoiceState {
    data object Idle : VoiceState
    data class Listening(val level: Float) : VoiceState      // 0…1: how loud the room is, to show it hears
    data object Thinking : VoiceState
    /** speaking: it is being said aloud now (a touch ends that). heardOut: it was said to its end, so it need not stay to be read. */
    data class Answer(val heard: String, val said: String, val more: Boolean, val speaking: Boolean = false, val heardOut: Boolean = false) : VoiceState
    data class Problem(val text: String) : VoiceState
}

/**
 * "Hey Jarvis": Home Assistant's assistant by voice, as on the 7B (voice.c), with the wake word heard on the tablet
 * itself.
 *
 * The wake word is openWakeWord's "hey jarvis" (github.com/dscripka/openWakeWord; its models are fetched from that
 * project's release the first time listening is turned on, and are licensed CC BY-NC-SA 4.0): 16 kHz sound in pieces of
 * 80 ms goes through a mel spectrogram model, the last 76 mel frames through an embedding model, and the last 16
 * embeddings through the wake word's own model, which gives a score between 0 and 1. Nothing leaves the tablet until
 * the word is heard.
 *
 * A high score alone does not wake it (WakeGate): the model is as sure of talk that sounds alike, and of talk in the
 * next room, as of the phrase said to the tablet. How strict it is is a setting.
 *
 * Then: a beep, the question is recorded until the room is quiet again, and sent to the start page
 * (POST /api/ha/assist/audio), which asks Home Assistant; the answer is shown and, when Settings says so, said aloud.
 *
 * And the words decide in the end: but for "Easily", the two seconds before the wake go with the question, and the
 * start page only asks what came after "Jarvis" when Home Assistant's speech-to-text heard that word (its `wake`).
 * Talk the model took for the phrase then costs a beep and a moment of listening; it is not answered, and nothing
 * is done in the house.
 *
 * A touch on the screen ends whatever the voice is doing (hush): the question is not sent, the answer not said.
 */
object Voice {
    private const val RATE = 16000
    private const val CHUNK = 1280            // 80 ms
    /** What the settings call each of WakeGate.RULES, by Prefs.wakeSure. */
    val SURE = listOf("Easily", "Normal", "Strict")
    private const val MAX_QUESTION_MS = 12_000
    private const val QUIET_AFTER_MS = 900    // this long quiet after words: the question is over
    private const val NOTHING_MS = 6_000      // nothing stood out for this long: what there is, is sent
    private const val WAKE = "hey jarvis"     // the phrase, as the start page looks for it among the words heard
    private const val BEFORE = 25             // pieces kept from before a wake (2 s): the phrase itself, for its words
    private const val SAY_MOST_MS = 5 * 60_000L
    private const val MODELS = "https://github.com/dscripka/openWakeWord/releases/download/v0.5.1"
    private val FILES = listOf("melspectrogram.tflite", "embedding_model.tflite", "hey_jarvis_v0.1.tflite")

    private val _state = MutableStateFlow<VoiceState>(VoiceState.Idle)
    val state: StateFlow<VoiceState> = _state

    private lateinit var app: Context
    @Volatile private var worker: Thread? = null
    @Volatile private var run = false
    @Volatile private var askAsked = false
    @Volatile private var note = ""
    @Volatile private var hushed = false      // a touch ended this question or its answer
    private val still = Object()              // what waits for a spoken answer's end, or for that touch
    private val gate = WakeGate()
    private fun room(): Float = gate.room()

    /** For Settings: the last time the wake word's score rose, and what came of it. */
    @Volatile var last = ""
        private set

    fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** A line for Settings. */
    fun status(): String = when {
        !::app.isInitialized -> ""
        !allowed(app) -> "The microphone is not allowed yet: turning this on asks for it."
        note.isNotEmpty() -> note
        Prefs.listen && worker != null -> "Listening. Say “Hey Jarvis”, wait for the beep, then ask."
        else -> "Off. The microphone button on the wall's bar asks without the wake word."
    }

    /** Starts or stops listening as Settings says; called at start and when the setting or the permission changes. */
    fun sync(c: Context) {
        app = c.applicationContext
        if (Prefs.listen && Prefs.token.isNotEmpty() && allowed(app)) start() else if (!askAsked) stop()
    }

    /** The microphone button: ask now, without the wake word. */
    fun askNow() {
        if (!::app.isInitialized) return
        if (!allowed(app)) {
            _state.value = VoiceState.Problem("The microphone is not allowed: turn on “Hey Jarvis” in Settings once to allow it")
            return
        }
        askAsked = true
        start()
    }

    fun dismiss() {
        if (_state.value is VoiceState.Answer || _state.value is VoiceState.Problem) _state.value = VoiceState.Idle
    }

    /**
     * A touch on the screen: what the voice is doing ends there. While it listens the question is dropped, while
     * Home Assistant is asked the answer is, and an answer being said aloud stops (its words stay to be read).
     * True when there was something to end, so that the touch does nothing else.
     */
    fun hush(): Boolean {
        val s = _state.value
        if (!(s is VoiceState.Listening || s == VoiceState.Thinking || (s is VoiceState.Answer && s.speaking))) return false
        synchronized(still) {
            hushed = true
            still.notifyAll()
        }
        if (s is VoiceState.Answer) _state.value = s.copy(more = false, speaking = false) else _state.value = VoiceState.Idle
        Log.i(TAG, "voice: ended by a touch")
        return true
    }

    private fun start() {
        run = true
        // heard while the screen is off too (ListenService); asked at every start, since Android refuses it to an app
        // that is not in front, and the next time the wall is, it is allowed
        runCatching { app.startService(Intent(app, ListenService::class.java)) }.onFailure { Log.i(TAG, "voice: the service did not start: ${it.message}") }
        if (worker != null) return
        worker = thread(name = "voice", isDaemon = true) {
            try {
                loop()
            } catch (e: Throwable) {
                Log.w(TAG, "voice", e)
                note = "Listening stopped: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                worker = null
                runCatching { app.stopService(Intent(app, ListenService::class.java)) }
            }
        }
    }

    fun stop() {
        run = false
    }

    // ------------------------------------------------------------------ the wake word

    private class Detector(dir: File) {
        private val mel = Interpreter(File(dir, FILES[0])).apply { resizeInput(0, intArrayOf(1, CHUNK + 480)); allocateTensors() }
        private val emb = Interpreter(File(dir, FILES[1])).apply { allocateTensors() }
        private val word = Interpreter(File(dir, FILES[2])).apply { allocateTensors() }
        private val raw = FloatArray(CHUNK + 480)                 // the piece and the 30 ms before it
        private val mels = Array(76) { FloatArray(32) { 1f } }    // the last 76 mel frames
        private val feats = Array(16) { FloatArray(96) }          // the last 16 embeddings
        private var have = 0
        private val melOut = Array(1) { Array(1) { Array(8) { FloatArray(32) } } }
        private val embIn = Array(1) { Array(76) { Array(32) { FloatArray(1) } } }
        private val embOut = Array(1) { Array(1) { Array(1) { FloatArray(96) } } }
        private val wordOut = Array(1) { FloatArray(1) }

        /** One piece of 80 ms in; the wake word's score out (0 until enough has been heard). */
        fun feed(pcm: ShortArray): Float {
            System.arraycopy(raw, CHUNK, raw, 0, 480)
            for (i in 0 until CHUNK) raw[480 + i] = pcm[i].toFloat()
            mel.run(arrayOf(raw), melOut)
            System.arraycopy(mels, 8, mels, 0, 68)
            for (i in 0 until 8) mels[68 + i] = FloatArray(32) { j -> melOut[0][0][i][j] / 10f + 2f }
            for (i in 0 until 76) for (j in 0 until 32) embIn[0][i][j][0] = mels[i][j]
            emb.run(embIn, embOut)
            System.arraycopy(feats, 1, feats, 0, 15)
            feats[15] = embOut[0][0][0].copyOf()
            if (++have < 16) return 0f
            word.run(arrayOf(feats), wordOut)
            return wordOut[0][0]
        }

        /** Forget what was heard (after an answer: its own voice must not wake it). */
        fun reset() {
            have = 0
            raw.fill(0f)
            mels.forEach { it.fill(1f) }
        }

        fun close() {
            mel.close(); emb.close(); word.close()
        }
    }

    /** The wake word's models, fetched once. */
    private fun models(): File? {
        val dir = File(app.filesDir, "oww").apply { mkdirs() }
        for (f in FILES) {
            val to = File(dir, f)
            if (to.length() > 100_000) continue
            note = "Fetching the wake word ($f)…"
            val tmp = File(dir, "$f.part")
            val ok = runCatching {
                val c = URL("$MODELS/$f").openConnection() as HttpURLConnection
                c.connectTimeout = 15_000
                c.readTimeout = 60_000
                try {
                    if (c.responseCode != 200) error("GitHub said ${c.responseCode}")
                    c.inputStream.use { i -> tmp.outputStream().use { i.copyTo(it) } }
                } finally {
                    c.disconnect()
                }
                tmp.renameTo(to)
            }.getOrElse {
                note = "The wake word could not be fetched (${it.message}). It is tried again in a minute."
                false
            }
            if (!ok) return null
        }
        note = ""
        return dir
    }

    // ------------------------------------------------------------------ the microphone's loop

    private fun rms(b: ShortArray, n: Int): Float {
        var s = 0.0
        for (i in 0 until n) s += b[i].toDouble() * b[i]
        return sqrt(s / n.coerceAtLeast(1)).toFloat()
    }

    @SuppressLint("MissingPermission")
    private fun loop() {
        var detector: Detector? = null
        var triedAt = 0L
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(min, CHUNK * 2 * 8))
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            note = "The microphone could not be opened"
            askAsked = false
            return
        }
        val buf = ShortArray(CHUNK)
        val before = ShortArray(CHUNK * BEFORE)   // the last two seconds, the newest piece last from `at` on
        var at = 0
        try {
            rec.startRecording()
            Log.i(TAG, "voice: listening" + if (Prefs.listen) " for the wake word" else "")
            while (run) {
                var n = 0
                while (n < CHUNK) {
                    val r = rec.read(buf, n, CHUNK - n)
                    if (r <= 0) error("the microphone stopped ($r)")
                    n += r
                }
                var woke = false
                var checked = false
                System.arraycopy(buf, 0, before, at * CHUNK, CHUNK)
                at = (at + 1) % BEFORE
                if (Prefs.listen) {
                    if (detector == null && System.currentTimeMillis() - triedAt > 60_000) {
                        triedAt = System.currentTimeMillis()
                        detector = models()?.let { runCatching { Detector(it) }.onFailure { e -> note = "The wake word did not load: ${e.message}" }.getOrNull() }
                    }
                    val level = rms(buf, CHUNK)
                    val score = detector?.feed(buf) ?: 0f
                    // while something rings the easy rule is enough: "Hey Jarvis, stop" is said over the ring, and
                    // waking by mistake then costs nothing
                    val rule = WakeGate.RULES[if (Alarms.ringing.value != null) 0 else Prefs.wakeSure]
                    when (val v = gate.feed(level, score, rule)) {
                        is WakeGate.Verdict.Woke -> {
                            woke = true
                            checked = rule !== WakeGate.RULES[0]   // "Easily", and while something rings: the model's word is enough
                            told("woke", v.score, v.pieces, v.loud, v.needs, rule)
                        }
                        is WakeGate.Verdict.Not -> told(if (v.tooQuiet) "not woken, too far away" else "not woken, too short", v.score, v.pieces, v.loud, v.needs, rule)
                        WakeGate.Verdict.No -> {}
                    }
                }
                if (woke || askAsked) {
                    askAsked = false
                    Music.duck(true)   // what the tablet itself plays is quieter while it listens and answers
                    Alarms.hold(true)  // and what rings keeps quiet: "stop" is to be heard
                    try {
                        // woken by the phrase: it goes with the question, oldest piece first, for its words to be checked
                        converse(rec, buf, if (woke && checked) ShortArray(before.size) { i -> before[(at * CHUNK + i) % before.size] } else null)
                    } finally {
                        Music.duck(false)
                        Alarms.hold(false)
                    }
                    detector?.reset()
                    gate.reset()
                }
                if (!Prefs.listen) break   // asked by the button only: done
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
            detector?.close()
            if (_state.value is VoiceState.Listening || _state.value is VoiceState.Thinking) _state.value = VoiceState.Idle
        }
    }

    /** A rise of the wake word's score and what came of it: to the log, and (from the model's own bar on) to Settings. */
    private fun told(what: String, score: Float, pieces: Int, loud: Float, needs: Float, rule: WakeGate.Rule) {
        val line = "$what: score %.2f, %d of the %d pieces needed at %.2f, loudness %d of the %d needed (the room's quiet %d)"
            .format(score, pieces, rule.pieces, rule.bar, loud.toInt(), needs.toInt(), gate.quiet.toInt())
        Log.i(TAG, "voice: $line")
        if (score >= 0.5f) last = LocalDateTime.now().format(DateTimeFormatter.ofPattern("EEE HH:mm")) + " $line"
    }

    private fun beep(tone: Int = ToneGenerator.TONE_PROP_BEEP) {
        runCatching {
            val t = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            t.startTone(tone, 120)
            Thread.sleep(180)
            t.release()
        }
    }

    /** A question and its answer, and again while the assistant asks something back. phrase: the sound up to the wake,
     *  when the words are to say whether it was the wake phrase. */
    private fun converse(rec: AudioRecord, buf: ShortArray, phrase: ShortArray?) {
        var conversation = ""
        var lead = phrase
        hushed = false
        while (true) {
            beep()
            // what the beep left in the microphone is thrown away
            repeat(3) { rec.read(buf, 0, CHUNK) }
            // a follow-up nobody answers ends quietly; a first question is always sent
            val pcm = question(rec, buf, mustStandOut = conversation.isNotEmpty(), lead = lead)
            if (hushed) {
                _state.value = VoiceState.Idle
                return
            }
            if (pcm == null) {
                _state.value = if (conversation.isEmpty()) VoiceState.Problem("I did not hear anything") else VoiceState.Idle
                return
            }
            _state.value = VoiceState.Thinking
            val speak = Prefs.speak
            val r = Api.postBytes("/api/ha/assist/audio?rate=$RATE&speak=${if (speak) "true" else "false"}" +
                (if (conversation.isNotEmpty()) "&conversation=" + URLEncoder.encode(conversation, "UTF-8") else "") +
                (if (lead != null) "&wake=" + URLEncoder.encode(WAKE, "UTF-8") else ""), pcm, "application/octet-stream")
            val o = r.json()
            if (hushed) return   // touched while Home Assistant was asked: the answer is neither shown nor said
            if (lead != null && r.ok && o != null && !o.optBoolean("wake", true)) {
                // what woke it was not the phrase: nothing was asked, and nothing is said of it on the wall
                Log.i(TAG, "voice: not for it, the words heard have no “Jarvis”: \"${o.str("heard")}\"")
                last = LocalDateTime.now().format(DateTimeFormatter.ofPattern("EEE HH:mm")) + " woke, and nothing was asked: “Jarvis” was not among the words heard after it"
                _state.value = VoiceState.Idle
                return
            }
            lead = null
            if (!r.ok || o == null) {
                _state.value = VoiceState.Problem(when (r.status) {
                    422 -> "I did not catch any words"
                    404 -> "The start page has no assistant yet (Settings › Home Assistant)"
                    else -> r.why.ifEmpty { "No answer" }
                })
                beep(ToneGenerator.TONE_PROP_NACK)
                return
            }
            // "set a timer for ten minutes": the family's timer on the start page, which this wall rings (Home Assistant's
            // own timers need a voice satellite of its own, and it says so to anything else)
            val heard = o.str("heard")
            Log.i(TAG, "voice: heard \"$heard\"")
            val asked = TimerWords.ask(heard, ringing = Alarms.ringing.value != null, running = Alarms.timers.value.isNotEmpty())
            val timerSaid = when (asked) {
                is TimerAsk.Start -> {
                    Alarms.startTimerOf(asked.seconds, asked.label)
                    "A timer of ${TimerWords.said(asked.seconds)}" + if (asked.label.isNotEmpty()) " for ${asked.label.lowercase()}" else ""
                }
                TimerAsk.Cancel -> {
                    val t = Alarms.timers.value.firstOrNull()
                    if (Alarms.ringing.value != null) {
                        Alarms.stop()
                        "Stopped"
                    } else if (t != null) {
                        Alarms.cancelTimer(t)
                        "The timer is cancelled"
                    } else "No timer is running"
                }
                TimerAsk.Snooze -> {
                    val t = Alarms.ringing.value?.timer
                    if (t != null) {
                        Alarms.more(t)
                        "One more minute"
                    } else {
                        Alarms.snooze()
                        "Again in ${Prefs.snoozeMin} minutes"
                    }
                }
                TimerAsk.HowLong -> "For how long? Say it in one go: “a timer for ten minutes”"
                null -> alarm(heard)
            }
            if (timerSaid != null) {
                _state.value = VoiceState.Answer(heard, timerSaid, false)
                return
            }
            val more = o.optBoolean("more")
            val audio = o.str("audio")
            val answer = VoiceState.Answer(o.str("heard"), o.str("said"), more, speaking = speak && audio.isNotEmpty())
            _state.value = answer
            if (answer.speaking) {
                say(audio)
                if (hushed) return   // hush left its words to be read
                if (_state.value == answer) _state.value = answer.copy(speaking = false, heardOut = true)
            } else Thread.sleep(if (more) 2500 else 0)
            if (hushed) return
            conversation = o.str("conversation")
            if (!more || conversation.isEmpty()) return
        }
    }

    /** "set an alarm for seven", "cancel the alarm": this tablet's own alarms (Home Assistant has none of them). What
     *  is said back, or null when the words are not about an alarm. */
    private fun alarm(heard: String): String? {
        val now = LocalDateTime.now()
        val h24 = Prefs.clock24
        fun told(a: WallAlarm): String {
            val day = if (a.days == 0 && a.after > 0) Instant.ofEpochMilli(a.after).atZone(ZoneId.systemDefault()).toLocalDate() else null
            return listOf(AlarmWords.time(a.hour, a.minute, h24), AlarmWords.days(a.days, day, now.toLocalDate())).filter(String::isNotEmpty).joinToString(" ")
        }
        return when (val asked = AlarmWords.ask(heard, now)) {
            is AlarmAsk.Set -> {
                val after = asked.day?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: 0L
                val a = WallAlarm(asked.hour, asked.minute, asked.days, true, asked.label, after)
                if (Alarms.addAlarm(a)) "An alarm for ${told(a)}" + if (a.label.isNotEmpty()) ", ${a.label.lowercase()}" else ""
                else "This tablet keeps ${Alarms.ALARMS} alarms and all are taken. Cancel one first"
            }
            is AlarmAsk.Cancel -> {
                val on = Alarms.alarmsOn()
                val which = when {
                    asked.all -> on
                    asked.hour == null -> on
                    else -> on.filter { it.minute == asked.minute && if (asked.sure) it.hour == asked.hour else it.hour % 12 == asked.hour }
                }
                when {
                    on.isEmpty() -> "No alarm is set"
                    which.isEmpty() -> "There is no alarm at that time. Set: " + on.joinToString(", ") { told(it) }
                    which.size > 1 && !asked.all -> "Which one? Say its time: " + which.joinToString(", ") { told(it) }
                    else -> {
                        Alarms.cancelAlarms(which)
                        if (which.size == 1) "The ${AlarmWords.time(which[0].hour, which[0].minute, h24)} alarm is cancelled" else "All alarms are cancelled"
                    }
                }
            }
            AlarmAsk.Tell -> Alarms.alarmsOn().let { on -> if (on.isEmpty()) "No alarm is set" else "Alarms: " + on.joinToString(", ") { told(it) } }
            AlarmAsk.ForWhen -> "For what time? Say it in one go: “an alarm for seven a.m.”"
            null -> null
        }
    }

    /**
     * Records until the room is quiet again after words. Whether there were words is Home Assistant's to say, not the
     * tablet's: microphones differ too much in how loud a voice comes out of them (the Pixel Tablet's is quiet), so a
     * recording in which nothing stood out is sent as well, cut at [NOTHING_MS]. Null only when the microphone gave
     * nothing at all.
     */
    private fun question(rec: AudioRecord, buf: ShortArray, mustStandOut: Boolean, lead: ShortArray? = null): ByteArray? {
        val out = ByteArrayOutputStream()
        // the wake phrase first, when its words are to be checked
        lead?.forEach {
            out.write(it.toInt() and 0xff)
            out.write(it.toInt() shr 8 and 0xff)
        }
        val led = out.size()
        val room = room()
        val loud = maxOf(room * 2.5f, 60f)   // above this, someone speaks
        var peak = 0f
        var spoke = false
        var quietMs = 0
        var ms = 0
        while (ms < MAX_QUESTION_MS) {
            val n = rec.read(buf, 0, CHUNK)
            if (n <= 0) break
            if (hushed) return null
            val level = rms(buf, n)
            peak = maxOf(peak, level)
            _state.value = VoiceState.Listening((level / maxOf(peak, loud * 3f)).coerceIn(0f, 1f))
            for (i in 0 until n) {
                out.write(buf[i].toInt() and 0xff)
                out.write(buf[i].toInt() shr 8 and 0xff)
            }
            ms += n * 1000 / RATE
            // a voice once heard sets the bar: quiet is well under its loudest
            if (level >= maxOf(loud, peak * 0.3f)) {
                spoke = true
                quietMs = 0
            } else {
                quietMs += n * 1000 / RATE
            }
            if (spoke && quietMs >= QUIET_AFTER_MS && ms >= 1200) break
            if (!spoke && ms >= NOTHING_MS) break
        }
        Log.i(TAG, "voice: question ${ms} ms, room ${room.toInt()}, bar ${loud.toInt()}, peak ${peak.toInt()}, words ${if (spoke) "heard" else "not told apart"}")
        if (mustStandOut && !spoke) return null
        return if (out.size() - led > RATE / 2) out.toByteArray() else null
    }

    /** Plays the assistant's spoken answer (api/ha/assist/say/<name>), and waits for its end, or for the touch that
     *  ends it (hush). */
    private fun say(path: String) {
        val r = Api.get("/" + path.trimStart('/'))
        val b = r.body
        if (!r.ok || b == null || hushed) return
        val f = File(app.cacheDir, "answer.audio")
        runCatching {
            f.writeBytes(b)
            var over = false
            val mp = MediaPlayer()
            try {
                mp.setDataSource(f.absolutePath)
                mp.setOnCompletionListener { synchronized(still) { over = true; still.notifyAll() } }
                mp.setOnErrorListener { _, _, _ -> synchronized(still) { over = true; still.notifyAll() }; true }
                mp.prepare()
                mp.start()
                val until = System.currentTimeMillis() + SAY_MOST_MS
                synchronized(still) {
                    while (!over && !hushed) {
                        val left = until - System.currentTimeMillis()
                        if (left <= 0) break
                        still.wait(left)
                    }
                }
                if (!over) runCatching { mp.stop() }
            } finally {
                mp.release()
            }
        }.onFailure { Log.w(TAG, "say", it) }
    }
}
