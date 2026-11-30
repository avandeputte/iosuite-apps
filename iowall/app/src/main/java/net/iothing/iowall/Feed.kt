package net.iothing.iowall

import org.json.JSONArray
import org.json.JSONObject

/* The start page's wall feed (GET /api/wall/feed, iostart/wall.py in avandeputte/iosuite), read as the firmware's
 * feed.c reads it. Each part is null when its app is not there or did not answer, so one app down never blanks the
 * wall. */

data class Who(val name: String, val color: Long?)

data class WallEvent(
    val title: String,
    val place: String,
    val location: String,
    val allDay: Boolean,
    val start: Long,          // epoch seconds; 0 for an all-day one
    val end: Long,
    val day: String,          // YYYY-MM-DD
    val endDay: String,
    val color: Long?,
    val who: List<Who>,
    val people: String,
    val calendar: String,
    val notes: String,
    val recurring: Boolean,
)

data class WallDay(val date: String, val events: List<WallEvent>)
data class WallTask(val id: String, val title: String, val late: Boolean, val color: Long?)
data class HaItem(val id: String, val name: String, val text: String, val domain: String, val tap: String, val on: Boolean?)
data class Hour(val t: Long, val temp: Int?, val icon: Int, val rain: Int, val wet: Boolean)
data class WeatherDay(val date: String, val max: Int?, val min: Int?, val icon: Int, val rain: Int)
data class Birthday(val name: String, val inDays: Int, val label: String, val turns: Int)
data class Photo(val id: String, val year: Int, val yearsAgo: Int)

data class Rain(val what: String, val from: Long?, val until: Long?)

data class Weather(
    val temp: Int?,
    val text: String,
    val icon: Int,
    val day: Boolean,
    val place: String,
    val rain: Rain?,
    val hours: List<Hour>,
    val days: List<WeatherDay>,
    /** Where it is for (a rain map centres on it), when the start page says. */
    val lat: Double? = null,
    val lon: Double? = null,
)

data class Home(val items: List<HaItem>, val alerts: List<String>)

data class Can(val addTask: Boolean, val addEvent: Boolean, val favorite: Boolean, val home: Boolean)

data class Feed(
    val fetched: Long,
    val zone: String,
    val imperial: Boolean,
    val bg: String,           // photos | sky | black
    val every: Int,           // seconds per photo
    val user: String,
    val role: String,
    val weather: Weather?,
    val home: Home?,
    val birthdays: List<Birthday>,
    val today: List<WallEvent>?,
    val todayMore: Int,
    val next: WallEvent?,
    val days: List<WallDay>?,
    val tasks: List<WallTask>?,
    val tasksMore: Int,
    val overdue: Int,
    val photos: List<Photo>,
    val can: Can,
) {
    companion object {
        fun parse(o: JSONObject, now: Long): Feed {
            val w = o.optJSONObject("weather")
            val home = o.optJSONObject("home")
            val tasks = o.optJSONObject("tasks")
            val can = o.optJSONObject("can") ?: JSONObject()
            return Feed(
                fetched = now,
                zone = o.optJSONObject("zone")?.optString("name").orEmpty(),
                imperial = o.optString("units") == "imperial",
                bg = o.optString("bg", "sky").ifEmpty { "sky" },
                every = o.optInt("every", 60).coerceAtLeast(10),
                user = o.optJSONObject("user")?.optString("name").orEmpty(),
                role = o.optJSONObject("user")?.optString("role").orEmpty(),
                weather = w?.let { weather(it) },
                home = home?.let {
                    Home(
                        it.optJSONArray("items").objects().map { x ->
                            HaItem(x.optString("id"), x.optString("name"), x.str("text"), x.optString("domain"), x.str("tap"),
                                if (x.has("on") && !x.isNull("on")) x.optBoolean("on") else null)
                        },
                        it.optJSONArray("alerts").objects().map { a ->
                            listOf(a.str("name"), a.str("text")).filter(String::isNotEmpty).joinToString(": ")
                        },
                    )
                },
                birthdays = o.optJSONArray("birthdays").objects().map {
                    Birthday(it.optString("name"), it.optInt("in"), it.str("label").ifEmpty { "birthday" }, it.optInt("turns"))
                },
                today = o.optJSONArray("today")?.objects()?.map(::event),
                todayMore = o.optInt("todayMore"),
                next = o.optJSONObject("next")?.let(::event),
                days = o.optJSONArray("days")?.objects()?.map { WallDay(it.optString("date"), it.optJSONArray("items").objects().map(::event)) },
                tasks = tasks?.optJSONArray("items")?.objects()?.map {
                    WallTask(it.optString("id"), it.optString("title"), it.optBoolean("late"), color(it, "color"))
                },
                tasksMore = tasks?.optInt("more") ?: 0,
                overdue = tasks?.optInt("overdue") ?: 0,
                photos = o.optJSONArray("photos").objects().map { Photo(it.optString("id"), it.optInt("year"), it.optInt("yearsAgo")) },
                can = Can(can.optBoolean("addTask"), can.optBoolean("addEvent"), can.optBoolean("favorite"), can.optBoolean("home")),
            )
        }

        private fun weather(w: JSONObject): Weather {
            val rain = w.optJSONObject("rain")?.let {
                Rain(it.optString("what"), if (it.has("from")) it.optLong("from") else null,
                    if (it.opt("until") is Number) it.optLong("until") else null)
            }
            return Weather(
                temp = w.num("temp"),
                text = w.str("text"),
                icon = w.optInt("icon"),
                day = w.opt("day") != false,
                place = w.str("place"),
                rain = rain,
                hours = w.optJSONArray("hours").objects().take(12).map {
                    Hour(it.optLong("t"), it.num("temp"), it.optInt("icon"), it.optInt("rain"), it.optBoolean("wet"))
                },
                days = w.optJSONArray("days").objects().take(5).map {
                    WeatherDay(it.optString("date"), it.num("max"), it.num("min"), it.optInt("icon"), it.optInt("rain"))
                },
                lat = (w.optJSONObject("at")?.opt("lat") as? Number)?.toDouble(),
                lon = (w.optJSONObject("at")?.opt("lon") as? Number)?.toDouble(),
            )
        }

        fun event(o: JSONObject) = WallEvent(
            title = o.str("title"),
            place = o.str("place"),
            location = o.str("location"),
            allDay = o.optBoolean("allDay"),
            start = o.optLong("s"),
            end = o.optLong("e"),
            day = o.str("day"),
            endDay = o.str("endDay"),
            color = color(o, "color"),
            who = o.optJSONArray("who").objects().map { Who(it.optString("name"), color(it, "color")) }.filter { it.name.isNotEmpty() },
            people = o.optJSONArray("people")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotEmpty) } }
                ?.joinToString(", ").orEmpty(),
            calendar = o.str("calendar"),
            notes = o.str("notes"),
            recurring = o.optBoolean("recurring"),
        )

        /** "#rrggbb" or "#rgb" as 0xAARRGGBB, or null. */
        fun color(o: JSONObject, k: String): Long? {
            val s = o.str(k)
            if (!s.startsWith("#")) return null
            val h = s.substring(1)
            val full = when (h.length) {
                6 -> h
                3 -> h.map { "$it$it" }.joinToString("")
                else -> return null
            }
            return full.toLongOrNull(16)?.let { 0xFF000000L or it }
        }
    }
}

/** A string, "" for null or missing (optString gives "null" for a JSON null). */
fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k)

fun JSONObject.num(k: String): Int? = (opt(k) as? Number)?.let { Math.round(it.toDouble()).toInt() }

fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
