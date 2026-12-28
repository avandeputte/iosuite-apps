package net.iothing.iowall

import org.json.JSONArray
import org.json.JSONObject

/** What this tablet's Home view shows, as the start page keeps it for the tablet (/api/ha/display, iostart/homeassistant
 *  in avandeputte/iosuite): the rooms it shows whole, which go on following Home Assistant; single things from any
 *  room, or from none; and what it leaves out of a whole room, or of a device's own settings. A tablet that hangs
 *  between two rooms has things of both. */
data class HomeChoice(val rooms: List<String> = emptyList(), val things: List<String> = emptyList(), val not: List<String> = emptyList()) {
    val isEmpty get() = rooms.isEmpty() && things.isEmpty()

    /** Whether a thing is shown. [room]: the room it is in; [own]: that room shows it by itself. */
    fun shows(id: String, room: String, own: Boolean): Boolean = id in things || (own && room in rooms && id !in not)

    /** The thing shown, or not, from now on. What its whole room shows anyway is no single thing: it is left out, or
     *  no longer. */
    fun show(id: String, room: String, own: Boolean, on: Boolean): HomeChoice {
        val byRoom = own && room in rooms
        return copy(things = if (on && !byRoom) things - id + id else things - id, not = if (!on && byRoom) not - id + id else not - id)
    }

    /** The room whole, or no longer. */
    fun whole(room: String, on: Boolean): HomeChoice = copy(rooms = if (on) rooms - room + room else rooms - room)

    /** What Home Assistant keeps aside on a device (its settings, its upkeep) is no tile: it comes with its device.
     *  Whether this one does: by itself when a room shows it ([own]), until it is left out; else only when picked. */
    fun comes(id: String, own: Boolean): Boolean = if (own) id !in not else id in things

    fun come(id: String, own: Boolean, on: Boolean): HomeChoice =
        if (own) copy(not = if (on) not - id else not - id + id) else copy(things = if (on) things - id + id else things - id)

    fun json(): JSONObject = JSONObject().put("rooms", JSONArray(rooms)).put("things", JSONArray(things)).put("not", JSONArray(not))

    companion object {
        /** The NO_ROOM of the start page: what Home Assistant has in no area, as one more room to pick from. */
        const val NO_ROOM = "-"

        private fun JSONObject.ids(k: String): List<String> = optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()

        fun of(o: JSONObject?): HomeChoice = if (o == null) HomeChoice() else HomeChoice(o.ids("rooms"), o.ids("things"), o.ids("not"))
    }
}
