package net.iothing.iowall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class AlarmWordsTest {
    // a Monday, at 2:30 in the afternoon
    private val now = LocalDateTime.of(2026, 11, 30, 14, 30, 20)
    private val today: LocalDate = now.toLocalDate()

    private fun set(heard: String, at: LocalDateTime = now) = AlarmWords.ask(heard, at) as? AlarmAsk.Set
    private fun at(heard: String, at: LocalDateTime = now) = set(heard, at)?.let { "%d:%02d".format(it.hour, it.minute) }

    @Test
    fun times() {
        val cases = mapOf(
            "Set an alarm for 7 a.m." to "7:00",
            "Set an alarm for 7 AM" to "7:00",
            "set an alarm for 7am" to "7:00",
            "Set an alarm for 7:30 a.m." to "7:30",
            "Set an alarm for 7:30 PM." to "19:30",
            "set an alarm for seven thirty in the morning" to "7:30",
            "set an alarm for seven thirty p m" to "19:30",
            "set an alarm for six forty five a.m." to "6:45",
            "Set an alarm for 6.30 am" to "6:30",
            "set an alarm for 630 am" to "6:30",
            "Set an alarm for 19:45" to "19:45",
            "wake me up at half past six in the morning" to "6:30",
            "Wake me up at a quarter to eight tomorrow." to "7:45",
            "wake us at ten past seven tomorrow" to "7:10",
            "set an alarm for seven o'clock tomorrow" to "7:00",
            "set an alarm for seven oh five am" to "7:05",
            "Set an alarm for noon." to "12:00",
            "set an alarm for midnight" to "0:00",
            "set an alarm for 12 am" to "0:00",
            "set an alarm for 12 pm" to "12:00",
            "set a 6 am alarm" to "6:00",
            "alarm at 8 tonight" to "20:00",
            // no morning or evening said: the next time the clock shows it (it is 2:30 PM)
            "set an alarm for 7" to "19:00",
            "set an alarm for five" to "17:00",
            "set an alarm for 2" to "2:00",
            "set an alarm for 2 45" to "14:45",
            // with a day and none said: the morning from six, the afternoon before
            "set an alarm for 7 tomorrow" to "7:00",
            "set an alarm for 3 tomorrow" to "15:00",
            "alarm on weekdays at 6 30" to "6:30",
            // in so long
            "set an alarm in 20 minutes" to "14:51",
            "wake me up in an hour and a half" to "16:01",
        )
        for ((heard, time) in cases) assertEquals(heard, time, at(heard))
        assertEquals("7:00", at("set an alarm for 7", LocalDateTime.of(2026, 11, 30, 21, 0)))
        assertEquals("23:30", at("set an alarm for 11 30", LocalDateTime.of(2026, 11, 30, 23, 0)))
    }

    @Test
    fun days() {
        fun days(heard: String) = set(heard)?.days
        fun day(heard: String) = set(heard)?.day
        assertEquals(AlarmWords.WEEKDAYS, days("set an alarm for 7 am on weekdays"))
        assertEquals(AlarmWords.WEEKDAYS, days("Set a weekday alarm for 6:30 AM."))
        assertEquals(AlarmWords.WEEKENDS, days("set an alarm for 9 am on weekends"))
        assertEquals(AlarmWords.EVERY_DAY, days("set an alarm for 7 am every day"))
        assertEquals(AlarmWords.EVERY_DAY, days("wake me up every morning at 6"))
        assertEquals(6, set("wake me up every morning at 6")?.hour)
        assertEquals(0b0000010, days("set an alarm for 7 am every Monday"))
        assertEquals(0b0001010, days("set an alarm for 7 am on Mondays and Wednesdays"))
        assertEquals(0b0101000, days("alarm at 8 am Wednesday and Friday"))
        // once
        assertEquals(0, days("set an alarm for 7 am"))
        assertEquals(today.plusDays(1), day("set an alarm for 7 am"))
        assertEquals(today, day("set an alarm for 7 pm"))
        assertEquals(today, day("set an alarm for 7"))
        assertEquals(today.plusDays(1), day("set an alarm for 7 pm tomorrow"))
        assertEquals(0, days("set an alarm for 7 am on Friday"))
        assertEquals(today.plusDays(4), day("set an alarm for 7 am on Friday"))
        assertEquals(today.plusDays(7), day("set an alarm for 7 am on Monday"))   // this Monday's seven is past
        assertEquals(today, day("set an alarm for 7 pm on Monday"))
        assertEquals(today, day("set an alarm in 20 minutes"))
        assertEquals(today.plusDays(1), day("wake me up in 12 hours"))
        assertNull(day("set an alarm for 7 am on weekdays"))
    }

    @Test
    fun labels() {
        assertEquals("School", set("set a school alarm for 7 am")?.label)
        assertEquals("Swim practice", set("set an alarm for 6 am called swim practice")?.label)
        assertEquals("", set("set an alarm for 7 am")?.label)
        assertEquals("", set("set a 7 am alarm on weekdays")?.label)
        assertEquals("", set("wake me up at 7 tomorrow morning")?.label)
    }

    @Test
    fun theRest() {
        fun ask(heard: String) = AlarmWords.ask(heard, now)
        assertEquals(AlarmAsk.Cancel(null, 0, false, false), ask("Cancel the alarm."))
        assertEquals(AlarmAsk.Cancel(null, 0, false, true), ask("cancel all alarms"))
        assertEquals(AlarmAsk.Cancel(7, 0, true, false), ask("cancel the 7 am alarm"))
        assertEquals(AlarmAsk.Cancel(19, 30, true, false), ask("delete the alarm at 7:30 pm"))
        assertEquals(AlarmAsk.Cancel(7, 0, false, false), ask("remove the seven o'clock alarm"))
        assertEquals(AlarmAsk.Cancel(0, 0, false, false), ask("cancel the 12 o'clock alarm"))
        assertEquals(AlarmAsk.Cancel(6, 30, true, false), ask("turn off the 6:30 am alarm"))
        assertEquals(AlarmAsk.Tell, ask("What alarms are set?"))
        assertEquals(AlarmAsk.Tell, ask("do I have any alarms"))
        assertEquals(AlarmAsk.Tell, ask("when is my alarm"))
        assertEquals(AlarmAsk.Tell, ask("is there an alarm at 7"))
        assertEquals(AlarmAsk.ForWhen, ask("set an alarm"))
        assertEquals(AlarmAsk.ForWhen, ask("set an alarm for tomorrow morning"))
        assertEquals(AlarmAsk.ForWhen, ask("wake me up tomorrow"))
        // not this tablet's alarms
        assertNull(ask("turn on the kitchen light"))
        assertNull(ask("arm the alarm"))
        assertNull(ask("disarm the alarm at 7"))
        assertNull(ask("is the security alarm on"))
        assertNull(ask("turn off the alarm"))
        assertNull(ask("what time is it"))
        assertNull(ask("set a timer for 5 minutes"))
        // and an alarm is not a timer
        assertNull(TimerWords.ask("set an alarm for 5 minutes"))
        assertNull(TimerWords.ask("cancel the alarm", running = true))
        assertEquals(TimerAsk.Cancel, TimerWords.ask("cancel the alarm", ringing = true))
    }

    @Test
    fun said() {
        assertEquals("7:00 AM", AlarmWords.time(7, 0, false))
        assertEquals("12:05 AM", AlarmWords.time(0, 5, false))
        assertEquals("12:00 PM", AlarmWords.time(12, 0, false))
        assertEquals("19:05", AlarmWords.time(19, 5, true))
        assertEquals("on weekdays", AlarmWords.days(AlarmWords.WEEKDAYS, null, today))
        assertEquals("every day", AlarmWords.days(AlarmWords.EVERY_DAY, null, today))
        assertEquals("on Mondays and Wednesdays", AlarmWords.days(0b0001010, null, today))
        assertEquals("on Mondays", AlarmWords.days(0b0000010, null, today))
        assertEquals("today", AlarmWords.days(0, today, today))
        assertEquals("tomorrow", AlarmWords.days(0, today.plusDays(1), today))
        assertEquals("on Friday", AlarmWords.days(0, today.plusDays(4), today))
        assertEquals("", AlarmWords.days(0, null, today))
        // under the clock of a dark room
        assertEquals("", AlarmWords.daysShort(AlarmWords.EVERY_DAY, null, today))
        assertEquals("weekdays", AlarmWords.daysShort(AlarmWords.WEEKDAYS, null, today))
        assertEquals("weekends", AlarmWords.daysShort(AlarmWords.WEEKENDS, null, today))
        assertEquals("Mon Wed Fri", AlarmWords.daysShort(0b0101010, null, today))
        assertEquals("today", AlarmWords.daysShort(0, today, today))
        assertEquals("tomorrow", AlarmWords.daysShort(0, today.plusDays(1), today))
        assertEquals("Fri", AlarmWords.daysShort(0, today.plusDays(4), today))
        assertEquals("", AlarmWords.daysShort(0, null, today))
    }
}
