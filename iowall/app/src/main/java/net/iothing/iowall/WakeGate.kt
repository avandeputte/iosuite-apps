package net.iothing.iowall

/**
 * Whether "Hey Jarvis" was said to this tablet. The wake word's model gives each 80 ms of sound a score between 0 and
 * 1, and a high score alone is not enough: it is as sure of talk that only sounds alike as of the phrase itself, and
 * it does not hear how far away a voice is. What tells the two apart (measured with the phrase and with household talk
 * in fifty voices, see the README):
 *  - the phrase keeps the score high for half a second and more, what sounds alike mostly for one piece or two;
 *    asking for three high pieces out of four or five lets through a quarter to a tenth of the mistakes and nine in
 *    ten of the phrases;
 *  - the phrase is said to the tablet, so it is far louder than the room's own quiet, and talk in the next room is not.
 */
class WakeGate {
    /** A score of [bar] or more in [pieces] of the last [of] pieces, by a voice [near] times as loud as the room's quiet. */
    data class Rule(val bar: Float, val pieces: Int, val of: Int, val near: Float)

    sealed interface Verdict {
        /** Nothing to say. */
        data object No : Verdict
        data class Woke(val score: Float, val pieces: Int, val loud: Float, val needs: Float) : Verdict
        /** The score rose and it did not wake: for the log and the settings, to set the rules by. */
        data class Not(val score: Float, val pieces: Int, val loud: Float, val needs: Float, val tooQuiet: Boolean) : Verdict
    }

    private val levels = FloatArray(25)   // the loudness (RMS of 16-bit samples) of the last two seconds' pieces
    private var at = 0
    /** The microphone's quiet: the lowest the room has been, creeping up so slowly that a night resets it. */
    var quiet = 0f
        private set
    private val hits = BooleanArray(MOST)   // whether each of the last pieces was at the bar
    private var hat = 0
    private var rise = 0       // pieces in a row that scored NEARLY or more
    private var peak = 0f
    private var best = 0       // the most pieces at the bar this rise had within the rule's span
    private var refused = false

    /** The room's own level: the quietest piece of the last two seconds (a voice has gaps; the room's hum has none). */
    fun room(): Float {
        var low = 0f
        for (l in levels) if (l > 0f && (low == 0f || l < low)) low = l
        return low
    }

    /** The loudest piece of the time the phrase takes. */
    private fun loud(): Float {
        var top = 0f
        for (i in 1..PHRASE) top = maxOf(top, levels[(at - i + levels.size * 2) % levels.size])
        return top
    }

    /** One piece: how loud it was and what the model made of it. */
    fun feed(level: Float, score: Float, rule: Rule): Verdict {
        levels[at] = level
        at = (at + 1) % levels.size
        val room = room()
        if (room > 0f) quiet = if (quiet == 0f) room else minOf(room, quiet * CREEP).coerceAtLeast(1f)

        if (score >= NEARLY) {
            rise++
            peak = maxOf(peak, score)
        }
        hits[hat] = score >= rule.bar
        hat = (hat + 1) % MOST
        var had = 0
        for (i in 1..rule.of.coerceIn(1, MOST)) if (hits[(hat - i + MOST) % MOST]) had++
        best = maxOf(best, had)
        val needs = rule.near * quiet
        if (score >= rule.bar && had >= rule.pieces && !refused) {
            val loud = loud()
            if (loud >= needs) return Verdict.Woke(peak, had, loud, needs).also { reset() }
            refused = true   // said once for this rise
            return Verdict.Not(peak, had, loud, needs, tooQuiet = true)
        }
        if (score < NEARLY && rise > 0) {
            val v = if (refused) Verdict.No else Verdict.Not(peak, best, loud(), needs, tooQuiet = false)
            reset()
            return v
        }
        return Verdict.No
    }

    /** Forget the rise under way (after a wake, and after an answer: its own voice must not wake it). */
    fun reset() {
        hits.fill(false)
        rise = 0
        peak = 0f
        best = 0
        refused = false
    }

    companion object {
        const val NEARLY = 0.3f     // a score from here on is a rise worth a line in the log
        const val PHRASE = 15       // pieces: the 1.2 s in which the phrase was said
        const val CREEP = 1.0000026f // doubles in six hours of pieces

        /** By Prefs.wakeSure: easily, normal, strict. */
        val RULES = listOf(Rule(0.5f, 1, 1, 0f), Rule(0.8f, 3, 4, 6f), Rule(0.9f, 3, 5, 12f))
        private const val MOST = 6
    }
}
