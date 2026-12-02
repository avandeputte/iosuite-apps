package net.iothing.iowall

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** An alarm: at hour:minute on the days in [days] (bit 0 Sunday … bit 6 Saturday; 0: once, the next time it comes).
 *  [after]: one that rings once does not ring before this moment (ms; "tomorrow at seven", asked at six). */
data class WallAlarm(
    val hour: Int = 7,
    val minute: Int = 0,
    val days: Int = 0b0111110,
    val on: Boolean = true,
    val label: String = "",
    val after: Long = 0,
) {
    fun json(): JSONObject = JSONObject().put("h", hour).put("m", minute).put("d", days).put("on", on).put("l", label).put("after", after)

    companion object {
        fun of(o: JSONObject) = WallAlarm(o.optInt("h", 7), o.optInt("m"), o.optInt("d"), o.optBoolean("on", true), o.optString("l"), o.optLong("after"))
    }
}

/** What is kept across restarts, as the firmware's settings.c keeps it: the start page's address and the tablet's app
 *  password, the clock, the night, the alarms, the views not swiped to. */
object Prefs {
    private lateinit var p: SharedPreferences

    fun init(c: Context) {
        p = c.getSharedPreferences("wall", Context.MODE_PRIVATE)
    }

    private fun str(k: String, v: String) = p.edit().putString(k, v).apply()
    private fun int(k: String, v: Int) = p.edit().putInt(k, v).apply()
    private fun bool(k: String, v: Boolean) = p.edit().putBoolean(k, v).apply()

    /** "http://192.168.1.20:8600" */
    var server: String
        get() = p.getString("server", "") ?: ""
        set(v) = str("server", v)

    /** The tablet's ioStart app password. */
    var token: String
        get() = p.getString("token", "") ?: ""
        set(v) = str("token", v)

    /** Whose it is. */
    var user: String
        get() = p.getString("user", "") ?: ""
        set(v) = str("user", v)

    /** The time zone asked of the start page; "" the tablet's own. */
    var tz: String
        get() = p.getString("tz", "") ?: ""
        set(v) = str("tz", v)

    var clock24: Boolean
        get() = p.getBoolean("clock24", false)
        set(v) = bool("clock24", v)

    /** Hours; the same: no night. */
    var nightFrom: Int
        get() = p.getInt("nightFrom", 22)
        set(v) = int("nightFrom", v)
    var nightTo: Int
        get() = p.getInt("nightTo", 6)
        set(v) = int("nightTo", v)

    /** Percent; night 0: the screen goes black. */
    var dayBright: Int
        get() = p.getInt("dayBright", 100)
        set(v) = int("dayBright", v)
    var nightBright: Int
        get() = p.getInt("nightBright", 10)
        set(v) = int("nightBright", v)

    /** What a dark room makes of the wall (MainActivity.night): nothing, a faint clock on black, or the screen off. */
    const val DARK_NOTHING = 0
    const val DARK_CLOCK = 1
    const val DARK_OFF = 2
    var inDark: Int
        get() = p.getInt("inDark", DARK_CLOCK)
        set(v) = int("inDark", v)

    /** By day the brightness follows the room's light (the tablet's light sensor), up to dayBright. */
    var autoBright: Boolean
        get() = p.getBoolean("autoBright", true)
        set(v) = bool("autoBright", v)

    /** Percent of the alarm stream. */
    var volume: Int
        get() = p.getInt("volume", 70)
        set(v) = int("volume", v)

    var autoUpdate: Boolean
        get() = p.getBoolean("autoUpdate", true)
        set(v) = bool("autoUpdate", v)

    var snoozeMin: Int
        get() = p.getInt("snooze", 9)
        set(v) = int("snooze", v)

    /** The views (VIEW_KINDS keys) not swiped to. */
    var viewsOff: Set<String>
        get() = p.getStringSet("viewsOff", emptySet()) ?: emptySet()
        set(v) = p.edit().putStringSet("viewsOff", v).apply()

    /** The PIN that guards leaving the wall and giving the tablet back; "" none. */
    var pin: String
        get() = p.getString("pin", "") ?: ""
        set(v) = str("pin", v)

    /** Listens for "Hey Jarvis" (Voice.kt). */
    var listen: Boolean
        get() = p.getBoolean("listen", false)
        set(v) = bool("listen", v)

    /** How sure the tablet must be that "Hey Jarvis" was said: 0 easily woken, 1 as a rule, 2 strict (Voice.BARS). */
    var wakeSure: Int
        get() = p.getInt("wakeSure", 1).coerceIn(0, 2)
        set(v) = int("wakeSure", v)

    /** The assistant's answer is said aloud as well as shown. */
    var speak: Boolean
        get() = p.getBoolean("speak", true)
        set(v) = bool("speak", v)

    /** The room the tablet hangs in: one of the start page's Home Assistant rooms (its id), "" none yet. */
    /** The tablet was given for a while (Kiosk.tablet): the tablet's count of starts when it was, -1 when it is not. */
    var awayBoot: Int
        get() = p.getInt("awayBoot", -1)
        set(v) = int("awayBoot", v)

    var room: String
        get() = p.getString("room", "") ?: ""
        set(v) = str("room", v)

    /** Minutes the wall is left alone before it shows the photo alone, with a small clock; 0: never. */
    var frameAfter: Int
        get() = p.getInt("frameAfter", 10)
        set(v) = int("frameAfter", v)

    /** The tablet is a player of Music Assistant (Music.kt). */
    var music: Boolean
        get() = p.getBoolean("music", true)
        set(v) = bool("music", v)

    /** Where Music Assistant is; "": found by a broadcast on the network. */
    var musicServer: String
        get() = p.getString("musicServer", "") ?: ""
        set(v) = str("musicServer", v)

    /** What Music Assistant calls the tablet. */
    var musicName: String
        get() = (p.getString("musicName", "") ?: "").ifEmpty { "ioWall" }
        set(v) = str("musicName", v)

    /** The player's address as Music Assistant knows it (twelve hex digits), made at the first start. */
    var musicId: String
        get() = p.getString("musicId", "") ?: ""
        set(v) = str("musicId", v)

    var alarms: List<WallAlarm>
        get() {
            val a = runCatching { JSONArray(p.getString("alarms", "[]")) }.getOrNull() ?: JSONArray()
            return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(WallAlarm::of) }
        }
        set(v) = str("alarms", JSONArray(v.map { it.json() }).toString())

    fun forgetSignIn() {
        p.edit().remove("token").remove("user").apply()
    }

    fun reset() {
        p.edit().clear().apply()
    }
}
