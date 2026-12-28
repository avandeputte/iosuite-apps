package net.iothing.iowall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeChoiceTest {
    @Test fun aWholeRoomShowsWhatItShowsByItself() {
        val c = HomeChoice().whole("kitchen", true)
        assertTrue(c.shows("light.kitchen", "kitchen", own = true))
        assertFalse(c.shows("sensor.kitchen_power", "kitchen", own = false))   // what the room leaves out, until it is picked
        assertFalse(c.shows("light.hall", "hall", own = true))                 // another room
        assertEquals(HomeChoice(), c.whole("kitchen", false))
        assertEquals(listOf("kitchen"), c.whole("kitchen", true).rooms)        // once
    }

    @Test fun aThingOfAWholeRoomIsLeftOutAndTakenBackIn() {
        val c = HomeChoice(rooms = listOf("kitchen"))
        val less = c.show("light.kitchen", "kitchen", own = true, on = false)
        assertEquals(HomeChoice(rooms = listOf("kitchen"), not = listOf("light.kitchen")), less)
        assertFalse(less.shows("light.kitchen", "kitchen", own = true))
        assertEquals(c, less.show("light.kitchen", "kitchen", own = true, on = true))   // no single thing: its room shows it
    }

    @Test fun singleThingsComeFromAnyRoomAndFromNone() {
        var c = HomeChoice(rooms = listOf("kitchen"))
        c = c.show("light.sofa", "living_room", own = true, on = true)
        c = c.show("scene.good_night", HomeChoice.NO_ROOM, own = true, on = true)
        c = c.show("sensor.kitchen_power", "kitchen", own = false, on = true)   // what its whole room leaves out
        assertEquals(listOf("light.sofa", "scene.good_night", "sensor.kitchen_power"), c.things)
        assertTrue(c.shows("light.sofa", "living_room", true) && c.shows("scene.good_night", HomeChoice.NO_ROOM, true) && c.shows("sensor.kitchen_power", "kitchen", false))
        assertFalse(c.shows("light.tv", "living_room", own = true))
        c = c.show("light.sofa", "living_room", own = true, on = false)
        assertEquals(listOf("scene.good_night", "sensor.kitchen_power"), c.things)
        assertTrue(c.not.isEmpty())   // a single thing is taken off; only a whole room's thing is left out
        assertFalse(c.isEmpty)
        assertTrue(HomeChoice(not = listOf("light.x")).isEmpty)
    }

    @Test fun aDevicesOwnSettingsComeWithIt() {
        val c = HomeChoice(things = listOf("fan.purifier"))
        assertTrue(c.comes("switch.purifier_child_lock", own = true))
        assertFalse(c.comes("sensor.purifier_signal", own = false))
        val less = c.come("switch.purifier_child_lock", own = true, on = false)
        assertEquals(listOf("switch.purifier_child_lock"), less.not)
        assertFalse(less.comes("switch.purifier_child_lock", own = true))
        assertEquals(c, less.come("switch.purifier_child_lock", own = true, on = true))
        val more = c.come("sensor.purifier_signal", own = false, on = true)
        assertEquals(listOf("fan.purifier", "sensor.purifier_signal"), more.things)
        assertEquals(c, more.come("sensor.purifier_signal", own = false, on = false))
    }
}
