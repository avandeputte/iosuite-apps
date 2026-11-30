package net.iothing.iowall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimerWordsTest {
    private fun start(heard: String) = TimerWords.ask(heard) as? TimerAsk.Start

    @Test
    fun durations() {
        val cases = mapOf(
            "Set a timer for 5 minutes." to 300,
            "Set a timer for five minutes." to 300,
            "set a time for 5 minutes" to 300,
            "Set a time for five minutes" to 300,
            "Set a 5 minute timer" to 300,
            "Set a 5-minute timer." to 300,
            "start a five minute timer" to 300,
            "timer for 5 min" to 300,
            "timer 5min" to 300,
            "Set a timer for forty-five minutes" to 2700,
            "set a timer for forty five minutes" to 2700,
            "Set a timer for twenty minutes." to 1200,
            "Timer for 90 seconds" to 90,
            "Set a timer for an hour" to 3600,
            "set a timer for one hour and thirty minutes" to 5400,
            "set a timer for 1 hour 30 minutes" to 5400,
            "set a timer for an hour and a half" to 5400,
            "set a timer for one and a half hours" to 5400,
            "set a timer for half an hour" to 1800,
            "set a timer for a minute and 30 seconds" to 90,
            "Set a timer for 1.5 hours" to 5400,
            "set a timer for a couple of minutes" to 120,
            "Start a countdown of ten minutes" to 600,
        )
        for ((heard, seconds) in cases) assertEquals(heard, seconds, start(heard)?.seconds)
    }

    @Test
    fun labels() {
        assertEquals("", start("Set a timer for five minutes.")?.label)
        assertEquals("", start("Set a 5 minute timer")?.label)
        assertEquals("Pasta", start("Set a timer for 10 minutes for the pasta")?.label)
        assertEquals("Pasta", start("set a pasta timer for ten minutes")?.label)
        assertEquals("Tea", start("Start a 3 minute timer called tea.")?.label)
        assertEquals("Pizza", start("Set a 12 minute pizza timer")?.label)
    }

    @Test
    fun theRest() {
        assertEquals(TimerAsk.Cancel, TimerWords.ask("Cancel the timer."))
        assertEquals(TimerAsk.Cancel, TimerWords.ask("stop the timer"))
        assertEquals(TimerAsk.HowLong, TimerWords.ask("Set a timer"))
        assertNull(TimerWords.ask("What time is it?"))
        assertNull(TimerWords.ask("Turn off the kitchen light in five minutes"))
        assertNull(TimerWords.ask("How long is left on the timer?"))
        // while it rings a word is enough, and none of them "timer"
        for (heard in listOf("Stop.", "stop it", "Cancel", "That's enough", "okay, thanks", "dismiss", "Turn it off", "be quiet")) {
            assertEquals(heard, TimerAsk.Cancel, TimerWords.ask(heard, ringing = true))
        }
        assertEquals(TimerAsk.Snooze, TimerWords.ask("Snooze", ringing = true))
        assertEquals(300, (TimerWords.ask("Set a timer for five minutes", ringing = true) as? TimerAsk.Start)?.seconds)
        assertNull(TimerWords.ask("What's the weather tomorrow?", ringing = true))
        // nothing rings: the same words are not about a timer
        assertNull(TimerWords.ask("Stop."))
        assertNull(TimerWords.ask("Turn it off"))
        assertNull(TimerWords.ask("okay, thanks", running = true))
        // a timer runs: what stops "it", or "the time" as speech to text hears "the timer"
        assertEquals(TimerAsk.Cancel, TimerWords.ask("Stop the time.", running = true))
        assertEquals(TimerAsk.Cancel, TimerWords.ask("cancel it", running = true))
        assertEquals(TimerAsk.Cancel, TimerWords.ask("dismiss the countdown", running = true))
        assertNull(TimerWords.ask("Stop the music", running = true))
        assertEquals("5 minutes", TimerWords.said(300))
        assertEquals("1 hour 30 minutes", TimerWords.said(5400))
        assertEquals("90 seconds", TimerWords.said(90))
        assertEquals("1 minute", TimerWords.said(60))
    }
}
