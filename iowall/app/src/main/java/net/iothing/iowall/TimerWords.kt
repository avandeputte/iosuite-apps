package net.iothing.iowall

/** What a question asks of the timers. */
sealed interface TimerAsk {
    /** A timer of [seconds], called [label] ("" for none). */
    data class Start(val seconds: Int, val label: String) : TimerAsk

    /** The timer that runs (or rings) is to stop. */
    data object Cancel : TimerAsk

    /** What rings is to be quiet for a while and ring again. */
    data object Snooze : TimerAsk

    /** A timer, but the words do not say how long. */
    data object HowLong : TimerAsk
}

/**
 * Timers by voice, understood on the tablet: Home Assistant runs its own timers only for a voice satellite it knows,
 * and answers anything else with "timers are not supported on this device". So the words it heard are read here, and a
 * timer asked for is the family's (the start page's), which this wall rings.
 *
 * Speech to text writes a number either way ("5", "five") and puts it either side of the word ("a timer for five
 * minutes", "a five minute timer"), and hears "time" for "timer" often enough.
 */
object TimerWords {
    internal val ONES = mapOf("zero" to 0, "a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14,
        "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19)
    internal val TENS = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80,
        "ninety" to 90)
    private val UNIT = mapOf("second" to 1, "seconds" to 1, "sec" to 1, "secs" to 1, "minute" to 60, "minutes" to 60, "min" to 60,
        "mins" to 60, "hour" to 3600, "hours" to 3600, "hr" to 3600, "hrs" to 3600)
    internal val STOP = setOf("cancel", "stop", "clear", "delete", "remove", "dismiss", "end", "kill")
    // while something rings, fewer words are needed, and none of them "timer": "stop", "that's enough", "okay, thanks"
    private val HUSH = STOP + setOf("off", "quiet", "enough", "silence", "hush", "okay", "ok", "thanks", "thank", "shut", "done")
    private val AGAIN_LATER = setOf("snooze", "later")
    // "cancel the alarm" while none rings is about an alarm that is set (AlarmWords), not about the timer that runs
    private val WHAT_RINGS = setOf("timer", "timers", "time", "countdown", "it", "that")
    private val NAMES = setOf("for", "called", "named", "labeled", "labelled")
    private val FILLER = setOf("set", "start", "a", "an", "the", "new", "my", "please", "can", "could", "would", "you", "me", "create",
        "add", "make", "begin", "put", "on", "for", "of", "hey", "jarvis", "with", "and", "to", "another", "one", "up", "us", "timer", "timers")
    private val NOT_WORDS = Regex("""[^a-z0-9.' ]+""")
    private val DIGIT_THEN_LETTER = Regex("""(?<=\d)(?=[a-z])""")

    /** The words, lower case: "Set a 5-minute timer." → set, a, 5, minute, timer. */
    fun words(heard: String): List<String> =
        heard.lowercase().replace(NOT_WORDS, " ").replace(DIGIT_THEN_LETTER, " ").split(' ').map { it.trim('.', '\'') }.filter { it.isNotEmpty() }

    /** The number that ends just before word [i], and where it starts: (5, 3) of "for five minutes", (45, 2) of "forty
     *  five", (0.5, 1) of "half an hour", (1.5, 1) of "one and a half hours". */
    private fun amount(w: List<String>, i: Int): Pair<Double, Int>? {
        val j = i - 1
        if (j < 0) return null
        val word = w[j]
        if ((word == "a" || word == "an") && w.getOrNull(j - 1) == "half") return 0.5 to j - 1
        if (word == "half") {
            if (w.getOrNull(j - 1) == "a" && w.getOrNull(j - 2) == "and") {
                val before = amount(w, j - 2) ?: return 0.5 to j
                return before.first + 0.5 to before.second
            }
            return 0.5 to if (w.getOrNull(j - 1) == "a") j - 1 else j
        }
        if (word == "of" && w.getOrNull(j - 1) == "couple") return 2.0 to j - 1
        if (word == "couple") return 2.0 to j
        word.toDoubleOrNull()?.let { return it to j }
        ONES[word]?.let { one ->
            val ten = w.getOrNull(j - 1)?.let { TENS[it] }
            return if (ten != null && one in 1..9 && word != "a" && word != "an") (ten + one).toDouble() to j - 1 else one.toDouble() to j
        }
        TENS[word]?.let { return it.toDouble() to j }
        return null
    }

    /** How long the words say ("an hour and a half": 5400), the last word of it, and which words it took. */
    internal fun length(w: List<String>): Triple<Int, Int, BooleanArray> {
        var total = 0.0
        var last = -1
        val used = BooleanArray(w.size)
        for (i in w.indices) {
            val unit = UNIT[w[i]] ?: continue
            val (n, from) = amount(w, i) ?: continue
            var v = n
            var to = i
            if (w.getOrNull(i + 1) == "and" && w.getOrNull(i + 2) == "a" && w.getOrNull(i + 3) == "half") {   // "an hour and a half"
                v += 0.5
                to = i + 3
            }
            total += v * unit
            for (k in from..to) used[k] = true
            last = maxOf(last, to)
        }
        return Triple(Math.round(total).toInt(), last, used)
    }

    /** What the words ask of the timers, or null when they are about something else. [ringing]: a timer or an alarm
     *  rings now, so a bare "stop" is for it; [running]: a timer runs, so "stop it" and "cancel the time" are for it. */
    fun ask(heard: String, ringing: Boolean = false, running: Boolean = false): TimerAsk? {
        val w = words(heard)
        val starts = w.any { it == "set" || it == "start" }
        if (ringing && !starts) {
            if (w.any { it in AGAIN_LATER }) return TimerAsk.Snooze
            if (w.any { it in HUSH }) return TimerAsk.Cancel
        }
        if (running && !starts && w.any { it in STOP } && w.any { it in WHAT_RINGS }) return TimerAsk.Cancel
        val timer = w.indexOfFirst { it == "timer" || it == "timers" }
        // "set a time for five minutes", "start a countdown of ten minutes"
        val meant = timer >= 0 || w.contains("countdown") ||
            w.indices.any { i -> w[i] == "time" && w.getOrNull(i + 1).let { it == "for" || it == "of" } && w.take(i).any { it == "set" || it == "start" } }
        if (!meant) return null
        val (seconds, last, used) = length(w)
        if (seconds <= 0) return if (timer >= 0 && w.any { it in STOP }) TimerAsk.Cancel else if (timer >= 0 && w.any { it == "set" || it == "start" }) TimerAsk.HowLong else null
        if (seconds > 24 * 3600) return TimerAsk.HowLong
        // what it is for: "… for the pasta", or "a pasta timer"
        var label = emptyList<String>()
        val named = listOf(last + 1, timer + 1).firstOrNull { it > last && it < w.size && w[it] in NAMES }
        if (named != null) label = w.drop(named + 1).dropWhile { it == "the" || it == "my" || it == "a" }
        if (label.isEmpty() && timer > 0) {
            var k = timer - 1
            val before = ArrayList<String>()
            while (k >= 0 && !used[k] && w[k] !in FILLER && before.size < 3) before.add(0, w[k--])
            label = before
        }
        label = label.filter { it != "timer" && it != "timers" }.take(4)
        return TimerAsk.Start(seconds, label.joinToString(" ").replaceFirstChar { it.uppercase() })
    }

    /** "5 minutes", "1 hour 30 minutes", "90 seconds": how a timer just started is said. */
    fun said(seconds: Int): String {
        val h = seconds / 3600
        val m = seconds % 3600 / 60
        val s = seconds % 60
        fun n(v: Int, unit: String) = if (v == 0) null else "$v $unit${if (v == 1) "" else "s"}"
        return if (h == 0 && seconds < 120 && s != 0) "$seconds seconds" else listOfNotNull(n(h, "hour"), n(m, "minute"), n(s, "second")).joinToString(" ")
    }
}
