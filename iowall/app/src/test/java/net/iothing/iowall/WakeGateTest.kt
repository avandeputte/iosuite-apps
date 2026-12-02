package net.iothing.iowall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeGateTest {
    private val easily = WakeGate.RULES[0]
    private val normal = WakeGate.RULES[1]
    private val strict = WakeGate.RULES[2]

    /** A quiet room, then the pieces given as (loudness, score); what the gate said to each of them. */
    private fun heard(rule: WakeGate.Rule, vararg pieces: Pair<Int, Double>, room: Int = 6): List<WakeGate.Verdict> {
        val g = WakeGate()
        repeat(40) { g.feed(room.toFloat(), 0f, rule) }
        return pieces.map { g.feed(it.first.toFloat(), it.second.toFloat(), rule) }
    }

    // the phrase as the model scores it: the score rises as the last word ends and stays up for half a second
    private val phrase = arrayOf(120 to 0.0, 550 to 0.0, 190 to 0.0, 630 to 0.0, 500 to 0.0, 120 to 0.05, 120 to 0.45,
        9 to 0.87, 6 to 0.99, 6 to 0.99, 6 to 0.99, 6 to 0.98, 6 to 0.95, 6 to 0.4, 6 to 0.0)

    private fun List<WakeGate.Verdict>.woke() = indexOfFirst { it is WakeGate.Verdict.Woke }

    @Test fun thePhraseSaidToTheTabletWakesIt() {
        assertEquals(7, heard(easily, *phrase).woke())    // the first piece at the model's own bar
        assertEquals(9, heard(normal, *phrase).woke())    // the third piece at 0.8
        assertEquals(10, heard(strict, *phrase).woke())   // the third piece at 0.9
    }

    @Test fun aScoreThatDoesNotLastDoesNot() {
        val spike = arrayOf(300 to 0.0, 280 to 0.2, 310 to 0.97, 290 to 0.96, 300 to 0.1, 300 to 0.0)
        assertEquals(2, heard(easily, *spike).woke())
        for (rule in listOf(normal, strict)) {
            val said = heard(rule, *spike)
            assertEquals(-1, said.woke())
            val not = said.filterIsInstance<WakeGate.Verdict.Not>().single()
            assertTrue(!not.tooQuiet && not.pieces == 2)
        }
    }

    @Test fun threeOfTheLastFewAreEnough() {
        // a piece between them that dips: the phrase said fast, or with the question straight after it
        val dipped = arrayOf(400 to 0.0, 380 to 0.93, 300 to 0.95, 200 to 0.7, 150 to 0.96, 100 to 0.2)
        assertEquals(4, heard(strict, *dipped).woke())
    }

    @Test fun talkInTheNextRoomDoesNot() {
        // as sure as the phrase, and no louder than five times the room's quiet
        val far = phrase.map { minOf(it.first, 30) to it.second }.toTypedArray()
        for (rule in listOf(normal, strict)) {
            val said = heard(rule, *far)
            assertEquals(-1, said.woke())
            assertTrue(said.filterIsInstance<WakeGate.Verdict.Not>().single().tooQuiet)
        }
        assertEquals(7, heard(easily, *far).woke())
    }

    @Test fun theRoomsQuietIsTheLowestItHasBeen() {
        val g = WakeGate()
        repeat(40) { g.feed(6f, 0f, strict) }
        assertEquals(6f, g.quiet, 0.01f)
        repeat(3000) { g.feed(80f, 0f, strict) }   // four minutes of a loud room: it has hardly crept
        assertTrue(g.quiet < 6.1f)
        repeat(40) { g.feed(4f, 0f, strict) }
        assertEquals(4f, g.quiet, 0.01f)
    }
}
