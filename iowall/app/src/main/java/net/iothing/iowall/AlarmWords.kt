package net.iothing.iowall

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** What a question asks of the alarms. */
sealed interface AlarmAsk {
    /** An alarm at [hour]:[minute] on [days] (bit 0 Sunday … bit 6 Saturday), or once on [day] when [days] is 0. */
    data class Set(val hour: Int, val minute: Int, val days: Int, val day: LocalDate?, val label: String) : AlarmAsk

    /** An alarm is to go: the one at [hour]:[minute] ([sure]: morning or evening was said; else either fits), the only
     *  one when no time was said ([hour] null), or [all] of them. */
    data class Cancel(val hour: Int?, val minute: Int, val sure: Boolean, val all: Boolean) : AlarmAsk

    /** Which alarms are set? */
    data object Tell : AlarmAsk

    /** An alarm, but the words do not say for when. */
    data object ForWhen : AlarmAsk
}

/**
 * Alarms by voice, understood on the tablet as the timers are ([TimerWords]): the alarms are this tablet's own, and
 * Home Assistant knows none of them. Read from the words speech to text heard: "set an alarm for 7 a.m.", "wake me up
 * at half past six", "an alarm at 6:45 on weekdays", "an alarm in twenty minutes", "cancel the seven o'clock alarm".
 *
 * A time without morning or evening ("an alarm for seven") is the next time the clock shows it; with a day ("tomorrow
 * at seven", "on weekdays at seven") it is the morning from six to eleven, and the afternoon from one to five.
 */
object AlarmWords {
    private val HOURS = mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8,
        "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12)
    private val DAY = listOf("sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday")
    private val AFTER = setOf("past", "after")
    private val BEFORE = setOf("to", "till", "til", "until", "before", "of")
    private val AM = setOf("am", "a.m")
    private val PM = setOf("pm", "p.m")
    private val MORNING = setOf("morning", "mornings")
    private val EVENING = setOf("afternoon", "afternoons", "evening", "evenings", "tonight", "night", "nights")
    private val EVERY = setOf("every", "each")
    private val MAKES = setOf("set", "start", "create", "add", "make", "new", "wake", "put", "need", "want")
    private val ASKS = setOf("what", "which", "when", "any", "list", "is", "are", "do", "does", "have", "show", "tell")
    private val NAMES = setOf("called", "named", "labeled", "labelled")
    // the house's own alarm (Home Assistant's alarm panel) is not this one
    private val THE_HOUSE = setOf("arm", "armed", "disarm", "disarmed", "security", "burglar", "smoke", "fire", "siren")
    private val FILLER = setOf("set", "start", "a", "an", "the", "new", "my", "please", "can", "could", "would", "you", "me", "create", "add",
        "make", "put", "on", "for", "of", "hey", "jarvis", "with", "and", "to", "another", "one", "up", "us", "at", "in", "this", "that",
        "alarm", "alarms", "cancel", "stop", "clear", "delete", "remove", "dismiss", "off", "turn", "switch", "disable")
    private val HHMM = Regex("""\d{3,4}""")
    private val DOTTED = Regex("""(\d{1,2})\.(\d{2})""")
    const val EVERY_DAY = 0b1111111
    const val WEEKDAYS = 0b0111110
    const val WEEKENDS = 0b1000001

    /** A time as the words gave it; [sure]: morning or evening is known (else [hour] is 1 to 12 of either). */
    private class Clock(val hour: Int, val minute: Int, val sure: Boolean, val from: Int, val to: Int)

    /** "thirty", "forty five", "15", "oh five" from word [i]: the minutes and the word after them. */
    private fun minutes(w: List<String>, i: Int): Pair<Int, Int>? {
        val word = w.getOrNull(i) ?: return null
        if (word == "o'clock" || word == "oclock") return 0 to i + 1
        if (word == "o" && w.getOrNull(i + 1) == "clock") return 0 to i + 2
        if (word == "hundred") return 0 to if (w.getOrNull(i + 1) == "hours") i + 2 else i + 1
        if (word == "oh" || word == "o") {
            val one = w.getOrNull(i + 1)?.let { TimerWords.ONES[it] ?: it.toIntOrNull() }
            return if (one != null && one in 1..9) one to i + 2 else null
        }
        if (word.length == 2 && word.all(Char::isDigit)) return word.toInt().takeIf { it <= 59 }?.let { it to i + 1 }
        TimerWords.TENS[word]?.takeIf { it <= 50 }?.let { ten ->
            val one = w.getOrNull(i + 1)?.let { TimerWords.ONES[it] }?.takeIf { it in 1..9 && w[i + 1] != "a" && w[i + 1] != "an" }
            return if (one != null) ten + one to i + 2 else ten to i + 1
        }
        TimerWords.ONES[word]?.takeIf { it in 10..19 }?.let { return it to i + 1 }
        return null
    }

    /** The hour word [i] names, 0 to 23, or null. */
    private fun hour(w: List<String>, i: Int): Int? {
        val word = w.getOrNull(i) ?: return null
        HOURS[word]?.let { return it }
        return if (word.length <= 2 && word.all(Char::isDigit)) word.toInt().takeIf { it <= 23 } else null
    }

    /** A number of minutes before "past" or "to": "ten", "twenty five", "5". */
    private fun few(w: List<String>, i: Int): Pair<Int, Int>? {
        val word = w.getOrNull(i) ?: return null
        if (word == "quarter") return 15 to i + 1
        if (word == "half") return 30 to i + 1
        val got = minutes(w, i)?.takeIf { it.first > 0 }
            ?: (TimerWords.ONES[word]?.takeIf { it in 1..9 && word != "a" && word != "an" } ?: word.toIntOrNull()?.takeIf { it in 1..59 })?.let { it to i + 1 }
            ?: return null
        return if (w.getOrNull(got.second) == "minutes" || w.getOrNull(got.second) == "minute") got.first to got.second + 1 else got
    }

    private fun clock(w: List<String>, taken: BooleanArray): Clock? {
        for (i in w.indices) {
            if (taken[i]) continue
            val word = w[i]
            if (word == "noon" || word == "midday") return Clock(12, 0, true, i, i)
            if (word == "midnight") return Clock(0, 0, true, i, i)
            // "half past six", "a quarter to eight", "ten past seven"
            few(w, i)?.let { (n, j) ->
                val h = hour(w, j + 1)
                val way = w.getOrNull(j)
                if (h != null && h in 1..12 && (way in AFTER || way in BEFORE)) {
                    return if (way in AFTER) Clock(h, n, false, i, j + 1)
                    else Clock(if (h == 1) 12 else h - 1, 60 - n, false, i, j + 1)
                }
            }
            DOTTED.matchEntire(word)?.let { m ->   // "6.30"
                val h = m.groupValues[1].toInt()
                val min = m.groupValues[2].toInt()
                if (h <= 23 && min <= 59) return Clock(h, min, h == 0 || h > 12, i, i)
            }
            if (HHMM.matches(word)) {              // "630", "1945"
                val v = word.toInt()
                if (v / 100 <= 23 && v % 100 <= 59) return Clock(v / 100, v % 100, v / 100 == 0 || v / 100 > 12 || word.startsWith("0"), i, i)
                continue
            }
            val h = hour(w, i) ?: continue
            val next = w.getOrNull(i + 1)
            if (next == "alarm" || next == "alarms") continue   // "one alarm", "two alarms"
            val m = minutes(w, i + 1)
            return Clock(h, m?.first ?: 0, h == 0 || h > 12, i, (m?.second ?: (i + 1)) - 1)
        }
        return null
    }

    /** What the words ask of the alarms at [now], or null when they are about something else. */
    fun ask(heard: String, now: LocalDateTime): AlarmAsk? {
        val w = TimerWords.words(heard)
        val alarm = w.indexOfFirst { it == "alarm" || it == "alarms" }
        val wake = w.contains("wake") && (w.contains("me") || w.contains("us"))
        if (alarm < 0 && !wake) return null
        if (w.any { it in THE_HOUSE }) return null
        val stops = w.any { it in TimerWords.STOP }
        val first = w.firstOrNull { it != "hey" && it != "jarvis" && it != "please" && it != "ok" && it != "okay" }
        val used = BooleanArray(w.size)

        // in so long: "an alarm in twenty minutes", "wake me in an hour"
        val (seconds, _, long) = TimerWords.length(w)
        if (seconds > 0 && !stops) {
            if (seconds > 24 * 3600) return AlarmAsk.ForWhen
            val at = now.plusSeconds(seconds.toLong()).let { if (it.second > 0 || it.nano > 0) it.withSecond(0).withNano(0).plusMinutes(1) else it }
            return AlarmAsk.Set(at.hour, at.minute, 0, at.toLocalDate(), label(w, alarm, long))
        }

        // the days: "on weekdays", "every monday", "tomorrow"
        var days = 0
        var once = -1          // one day named once: "on monday"
        var named = 0
        var tomorrow = false
        var repeats = false
        for (i in w.indices) {
            val word = w[i]
            val before = w.getOrNull(i - 1)
            val day = DAY.indexOf(word.removeSuffix("s"))
            when {
                day >= 0 -> {
                    used[i] = true
                    named++
                    days = days or (1 shl day)
                    if (word.endsWith("s") || before in EVERY) repeats = true else once = day
                }
                word == "weekdays" || word == "weekday" || (word == "week" && w.getOrNull(i + 1).let { it == "days" || it == "day" }) -> {
                    used[i] = true
                    days = days or WEEKDAYS
                    repeats = true
                }
                word == "weekends" || word == "weekend" -> { used[i] = true; days = days or WEEKENDS; repeats = true }
                word == "daily" || word == "everyday" || (word in EVERY && w.getOrNull(i + 1).let { it == "day" || it in MORNING || it in EVENING }) -> {
                    used[i] = true
                    days = EVERY_DAY
                    repeats = true
                }
                word == "tomorrow" -> { used[i] = true; tomorrow = true }
                word == "today" || word == "day" || word == "days" || word in EVERY -> used[i] = true
            }
        }
        if (named > 1) repeats = true
        if (!repeats) days = 0

        val c = clock(w, used)
        var morning: Boolean? = null
        if (c != null) {
            for (k in c.from..c.to) used[k] = true
            val after = w.getOrNull(c.to + 1)
            when {
                after in AM -> { morning = true; used[c.to + 1] = true }
                after in PM -> { morning = false; used[c.to + 1] = true }
                (after == "a" || after == "p") && w.getOrNull(c.to + 2) == "m" -> { morning = after == "a"; used[c.to + 1] = true; used[c.to + 2] = true }
            }
        }
        for (i in w.indices) if (w[i] in MORNING || w[i] in EVENING) {
            used[i] = true
            if (morning == null) morning = w[i] in MORNING
        }

        if (c == null) {
            if (stops) return AlarmAsk.Cancel(null, 0, false, w.contains("all") || w.contains("every") || w.contains("alarms"))
            if (alarm >= 0 && (first in ASKS || w.any { it == "what" || it == "which" || it == "when" || it == "any" || it == "list" })) return AlarmAsk.Tell
            return if (w.any { it in MAKES }) AlarmAsk.ForWhen else null
        }

        var hour = c.hour
        var sure = c.sure
        if (!sure && morning != null) {
            hour = if (morning) hour % 12 else hour % 12 + 12
            sure = true
        }
        if (stops || (w.contains("off") && (w.contains("turn") || w.contains("switch")))) return AlarmAsk.Cancel(if (sure) hour else hour % 12, c.minute, sure, false)
        if (alarm >= 0 && first in ASKS) return AlarmAsk.Tell

        val today = now.toLocalDate()
        val told = tomorrow || once >= 0 || repeats
        if (!sure) {
            hour = if (told) {
                // a day was said and no half of it: the morning from six, the afternoon before
                if (hour == 12) 12 else if (hour < 6) hour + 12 else hour
            } else {
                // the next time the clock shows it
                val first = LocalTime.of(hour % 12, c.minute)
                val second = LocalTime.of(hour % 12 + 12, c.minute)
                val t = now.toLocalTime()
                if (first > t) first.hour else if (second > t) second.hour else first.hour
            }
        }
        val at = LocalTime.of(hour, c.minute)
        val day = when {
            repeats -> null
            tomorrow -> today.plusDays(1)
            once >= 0 -> {
                var d = today
                while (d.dayOfWeek.value % 7 != once || (d == today && at <= now.toLocalTime())) d = d.plusDays(1)
                d
            }
            else -> if (at > now.toLocalTime()) today else today.plusDays(1)
        }
        return AlarmAsk.Set(hour, c.minute, days, day, label(w, alarm, used))
    }

    /** What the alarm is for: "… called school", or "a school alarm". */
    private fun label(w: List<String>, alarm: Int, used: BooleanArray): String {
        var label = emptyList<String>()
        val named = w.indexOfFirst { it in NAMES }
        if (named >= 0) label = w.drop(named + 1).dropWhile { it == "the" || it == "my" || it == "a" }.filter { it != "alarm" }
        if (label.isEmpty() && alarm > 0) {
            var k = alarm - 1
            val before = ArrayList<String>()
            while (k >= 0 && !used[k] && w[k] !in FILLER && before.size < 3) before.add(0, w[k--])
            label = before
        }
        return label.take(4).joinToString(" ").replaceFirstChar { it.uppercase() }
    }

    /** "7:00 AM", or "19:05" on a 24-hour clock. */
    fun time(hour: Int, minute: Int, clock24: Boolean): String =
        if (clock24) "%d:%02d".format(hour, minute) else "%d:%02d %s".format(if (hour % 12 == 0) 12 else hour % 12, minute, if (hour < 12) "AM" else "PM")

    /** "on weekdays", "every day", "on Mondays and Wednesdays", "tomorrow", "on Friday": when an alarm rings. */
    fun days(days: Int, day: LocalDate?, today: LocalDate): String = when {
        days == EVERY_DAY -> "every day"
        days == WEEKDAYS -> "on weekdays"
        days == WEEKENDS -> "on weekends"
        days != 0 -> {
            val names = DAY.indices.filter { days shr it and 1 == 1 }.map { DAY[it].replaceFirstChar(Char::uppercase) + "s" }
            "on " + if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString(", ") + " and " + names.last()
        }
        day == null -> ""
        day == today -> "today"
        day == today.plusDays(1) -> "tomorrow"
        else -> "on " + DAY[day.dayOfWeek.value % 7].replaceFirstChar(Char::uppercase)
    }

    /** The same in a word or two, for under the clock of a dark room: "weekdays", "Mon Wed Fri", "tomorrow", "Fri";
     *  nothing for every day. */
    fun daysShort(days: Int, day: LocalDate?, today: LocalDate): String {
        fun short(i: Int) = DAY[i].take(3).replaceFirstChar(Char::uppercase)
        return when {
            days == EVERY_DAY -> ""
            days == WEEKDAYS -> "weekdays"
            days == WEEKENDS -> "weekends"
            days != 0 -> DAY.indices.filter { days shr it and 1 == 1 }.joinToString(" ") { short(it) }
            day == null -> ""
            day == today -> "today"
            day == today.plusDays(1) -> "tomorrow"
            else -> short(day.dayOfWeek.value % 7)
        }
    }
}
