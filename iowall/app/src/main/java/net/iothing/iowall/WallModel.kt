package net.iothing.iowall

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The photo on screen and what it is. */
data class Shown(val photo: Photo, val image: ImageBitmap, val favorite: Boolean = false,
                 /** How bright the photo is behind the text, 0…1: its top third and its lower half. */
                 val top: Float = 0.5f, val bottom: Float = 0.5f)

/** The views beside the wall (the start page's TRMNL screens), in their order, as the firmware's ui_views.c, but for
 *  money and health: a wall is read by whoever walks by, so the household's bills and accounts and a person's steps,
 *  sleep and medicines are never on it, not even as a view to switch on. */
data class ViewKind(val key: String, val name: String)

val VIEW_KINDS = listOf(
    ViewKind("home", "Home"), ViewKind("calendar", "Calendar"), ViewKind("tasks", "Tasks"), ViewKind("docs", "Documents"),
    ViewKind("weather", "Weather"), ViewKind("news", "Headlines"),
)

/** How many days a month's grid has: six weeks. */
const val GRID_DAYS = 42

/**
 * What the wall shows and does, off the screen's thread: the feed every minute (as feed.c), the photos one after
 * another, the views' data while one is on screen, and the taps that change something.
 */
class WallModel(app: Application) : AndroidViewModel(app) {
    private val _signedIn = MutableStateFlow(Prefs.token.isNotEmpty() && Prefs.server.isNotEmpty())
    val signedIn: StateFlow<Boolean> = _signedIn

    /** Why the tablet is setting up again, in the start page's words. */
    val setupWhy = MutableStateFlow("")

    private val _feed = MutableStateFlow<Feed?>(null)
    val feed: StateFlow<Feed?> = _feed

    /** Why the feed on screen is old (or "" when it is fresh). */
    val feedWhy = MutableStateFlow("")

    private val _photo = MutableStateFlow<Shown?>(null)
    val photo: StateFlow<Shown?> = _photo

    /** The views the start page has for this person (keys). */
    val views = MutableStateFlow<List<String>>(emptyList())
    val viewData = MutableStateFlow<Map<String, JSONObject>>(emptyMap())
    val viewWhy = MutableStateFlow<Map<String, String>>(emptyMap())
    private val viewAt = mutableMapOf<String, Long>()
    private var listedAt = 0L

    /** A short word at the bottom of the screen ("Added to ioTask"). */
    val toast = MutableStateFlow("")

    /** Tasks ticked here; the next feed leaves them out. */
    val ticked = MutableStateFlow<Set<String>>(emptySet())

    /** The screen's size in pixels, for the photos. */
    var screenW = 1280
    var screenH = 800

    /** This tablet's Home view (the start page's /api/ha/display): the Home Assistant things chosen for it, with their state. */
    val home = MutableStateFlow<JSONObject?>(null)
    val homeWhy = MutableStateFlow("")

    /** What is chosen for it: as the start page keeps it, and as it is changed here (HomePanel) a moment before. */
    val choice = MutableStateFlow(HomeChoice())
    val choiceWhy = MutableStateFlow("")
    private var wanted: HomeChoice? = null   // a choice made here that the start page has yet to be told
    private var choosing = false

    /** The Home view is on screen: its things are asked for every two seconds, not every eight. */
    @Volatile var homeShown = false
    private var homeHold = 0L   // a tap's answer is on screen: an older copy does not replace it until then
    private var homeOff = false   // nothing to ask for (Home Assistant not set up, a start page before its update): asked once a minute

    /** The calendar by day, for each month's grid asked for (keyed by the grid's first day). */
    val months = MutableStateFlow<Map<String, Map<String, List<WallEvent>>>>(emptyMap())
    private val monthAt = mutableMapOf<String, Long>()

    /** The start page's weather in full (/api/weather), for the Weather view. */
    val weather = MutableStateFlow<JSONObject?>(null)
    private var weatherAt = 0L
    val radar = MutableStateFlow<Radar?>(null)
    private var radarAt = 0L

    /** The newest articles of the person's feeds. */
    val news = MutableStateFlow<List<JSONObject>>(emptyList())
    val newsWhy = MutableStateFlow("")
    private var newsAt = 0L

    private val pictures = LinkedHashMap<String, ImageBitmap>()

    private var feedJob: Job? = null
    private var photoJob: Job? = null
    private var liveJob: Job? = null
    private var homeJob: Job? = null
    private var photoIndex = -1
    private val skipNow = MutableStateFlow(0)

    init {
        if (_signedIn.value) start()
    }

    fun signedIn(server: String, token: String, user: String) {
        Prefs.server = server
        Prefs.token = token
        Prefs.user = user
        setupWhy.value = ""
        _signedIn.value = true
        start()
        Music.sync(getApplication<Application>())
    }

    fun signOut(why: String = "") {
        Prefs.forgetSignIn()
        feedJob?.cancel()
        photoJob?.cancel()
        liveJob?.cancel()
        homeJob?.cancel()
        Music.sync(getApplication<Application>())
        home.value = null
        choice.value = HomeChoice()
        _feed.value = null
        _photo.value = null
        views.value = emptyList()
        viewData.value = emptyMap()
        setupWhy.value = why
        _signedIn.value = false
    }

    private fun start() {
        feedJob?.cancel()
        feedJob = viewModelScope.launch {
            while (true) {
                loadFeed()
                if (!_signedIn.value) break
                listViews()
                delay(60_000)
            }
        }
        photoJob?.cancel()
        photoJob = viewModelScope.launch { photos() }
        liveJob?.cancel()
        liveJob = viewModelScope.launch(Dispatchers.IO) { live() }
        homeJob?.cancel()
        homeJob = viewModelScope.launch {
            while (true) {
                loadHome()
                delay(if (homeOff) 60_000 else if (homeShown) 2_000 else 8_000)
            }
        }
    }

    // ------------------------------------------------------------------ the tablet's Home view

    suspend fun loadHome() {
        val asked = System.currentTimeMillis()
        val r = withContext(Dispatchers.IO) { Api.get("/api/ha/display") }
        val o = if (r.status == 200) r.json() else null
        if (o == null) {
            homeOff = r.status == 404 || r.status == 405
            homeWhy.value = if (homeOff) "The start page needs its update first: it keeps what this tablet shows." else r.why.ifEmpty { "No answer" }
            if (r.status in 400..499) home.value = null
            return
        }
        homeOff = !o.optBoolean("enabled", true)
        homeWhy.value = if (homeOff) "Home Assistant is not set up on the start page (Settings › Home Assistant)." else o.str("error")
        if (asked <= homeHold) return
        if (o.toString() != home.value?.toString()) home.value = o
        if (!choosing) choice.value = HomeChoice.of(o)
    }

    /** What this tablet shows from now on: so here at once, and told to the start page a moment later, the last of a
     *  few taps alone. Its answer is the Home view as it is then. */
    fun choose(c: HomeChoice) {
        choice.value = c
        wanted = c
        if (choosing) return
        choosing = true
        viewModelScope.launch {
            delay(350)
            while (true) {
                val now = wanted ?: break
                wanted = null
                val r = withContext(Dispatchers.IO) { Api.request("PUT", "/api/ha/display", now.json().toString()) }
                val o = if (r.ok) r.json() else null
                if (o == null) {
                    choiceWhy.value = r.why.ifEmpty { "It was not saved" }
                    continue
                }
                choiceWhy.value = ""
                homeHold = System.currentTimeMillis() + 1500
                home.value = o
                homeWhy.value = o.str("error")
                if (wanted == null) choice.value = HomeChoice.of(o)   // as the start page keeps it
            }
            choosing = false
        }
    }

    /** An admin's word on whether a tap switches the thing, where an admin chose it for a display. */
    suspend fun tapWord(id: String, on: Boolean): Reply {
        val r = withContext(Dispatchers.IO) { Api.request("PUT", "/api/ha/taps", JSONObject().put(id, on).toString()) }
        if (r.ok) {
            homeHold = 0
            loadHome()
        }
        return r
    }

    /** One thing of the Home view made over on screen: [change] gets a copy to change. */
    private fun thing(id: String, change: (JSONObject) -> JSONObject?) {
        home.update { cur ->
            cur ?: return@update null
            val out = JSONObject(cur.toString())
            val items = org.json.JSONArray()
            out.optJSONArray("items").objects().forEach { items.put(if (it.optString("id") == id) change(it) ?: it else it) }
            out.put("items", items)
        }
    }

    /** What the start page answers after a tap: the thing's state right after, with what the Home view said of it. */
    private fun answered(id: String, r: Reply) {
        val o = r.json()
        if (!r.ok || o == null) {
            toast.value = r.why.ifEmpty { "It was not done" }
            homeHold = 0
            viewModelScope.launch { loadHome() }
            return
        }
        if (!o.has("state")) return
        homeHold = System.currentTimeMillis() + 1500
        thing(id) { old ->
            // what the Home view said of it stays: its name there, its room, whether a tap is let in, its device
            o.put("name", old.str("name")).put("control", old.optBoolean("control")).put("room", old.str("room")).put("area", old.optString("area"))
            if (old.has("device")) o.put("device", old.optString("device"))
            if (old.optBoolean("aside")) o.put("aside", true)
            o
        }
    }

    /** toggle | on | off; a switchable thing shows the other state at once, and the start page's answer after. */
    fun thingAct(id: String, action: String) {
        homeHold = System.currentTimeMillis() + 4000
        if (action == "toggle") thing(id) { if (it.has("on") && !it.isNull("on")) it.put("on", !it.optBoolean("on")) else null }
        viewModelScope.launch { answered(id, withContext(Dispatchers.IO) { Api.post("/api/ha/$id/$action") }) }
    }

    /** A brightness, a temperature, open / close / stop, play / pause / next, a volume. */
    fun thingSet(id: String, body: JSONObject) {
        homeHold = System.currentTimeMillis() + 4000
        viewModelScope.launch { answered(id, withContext(Dispatchers.IO) { Api.post("/api/ha/$id/set", body) }) }
    }

    // what the Home view's panel asks: Home Assistant's areas as rooms, and what one of them has
    suspend fun ask(path: String): Reply = withContext(Dispatchers.IO) { Api.get(path) }

    /** A picture a media player shows of what it plays: the start page's own address for it, or one anyone may fetch. */
    suspend fun picture(address: String): ImageBitmap? {
        if (address.isEmpty()) return null
        synchronized(pictures) { pictures[address] }?.let { return it }
        val bytes = withContext(Dispatchers.IO) {
            if (address.startsWith("http://") || address.startsWith("https://")) Net.get(address) else Api.get("/$address").let { if (it.status == 200) it.body else null }
        } ?: return null
        val img = withContext(Dispatchers.Default) { small(bytes) } ?: return null
        synchronized(pictures) {
            pictures[address] = img
            while (pictures.size > 30) pictures.remove(pictures.keys.first())
        }
        return img
    }

    /** A picture no larger than the screen needs it (a sleeve, a headline's photo): about 700 across at most. */
    private fun small(bytes: ByteArray): ImageBitmap? = runCatching {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        var by = 1
        while (maxOf(size.outWidth, size.outHeight) / by > 1400) by *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = by })?.asImageBitmap()
    }.getOrNull()

    // ------------------------------------------------------------------ a month of the calendar

    /** The six weeks from [start], by day: asked again when older than five minutes, or when [again]. */
    fun loadMonth(start: LocalDate, again: Boolean = false) {
        val key = start.toString()
        val now = System.currentTimeMillis()
        if (!again && now - (monthAt[key] ?: 0L) < 5 * 60_000L) return
        monthAt[key] = now
        viewModelScope.launch {
            val tz = Prefs.tz.ifEmpty { ZoneId.systemDefault().id }
            val r = withContext(Dispatchers.IO) { Api.get("/api/wall/days?start=$key&days=$GRID_DAYS&tz=" + URLEncoder.encode(tz, "UTF-8")) }
            val o = if (r.status == 200) r.json() else null
            if (o == null) {
                monthAt[key] = now - 4 * 60_000L   // again in a minute
                return@launch
            }
            val by = HashMap<String, MutableList<WallEvent>>()
            val end = start.plusDays(GRID_DAYS.toLong())
            o.optJSONArray("days").objects().forEach { d ->
                d.optJSONArray("items").objects().map { Feed.event(it) }.forEach { ev ->
                    val first = runCatching { LocalDate.parse(ev.day) }.getOrNull()
                    val last = runCatching { LocalDate.parse(ev.endDay) }.getOrNull()
                    if (ev.allDay && first != null && last != null && last.isAfter(first.plusDays(1))) {
                        // an event of several days is on each of them (its last day is the one before endDay)
                        var day: LocalDate = if (first.isBefore(start)) start else first
                        while (day.isBefore(last) && day.isBefore(end)) {
                            by.getOrPut(day.toString()) { ArrayList() }.add(ev)
                            day = day.plusDays(1)
                        }
                    } else {
                        by.getOrPut(d.optString("date")) { ArrayList() }.add(ev)
                    }
                }
            }
            val kept = months.value.filterKeys { it != key }.entries.toList().takeLast(3).associate { it.key to it.value }
            months.value = kept + (key to by)
        }
    }

    /** After something was added: the months are asked for again. */
    fun forgetMonths() {
        monthAt.clear()
    }

    // ------------------------------------------------------------------ the weather in full, the rain map

    fun loadWeather() {
        val now = System.currentTimeMillis()
        if (now - weatherAt >= 10 * 60_000L) {
            weatherAt = now
            viewModelScope.launch {
                val r = withContext(Dispatchers.IO) { Api.get("/api/weather") }
                val o = if (r.status == 200) r.json() else null
                if (o != null && o.optJSONObject("current") != null) weather.value = o else weatherAt = now - 9 * 60_000L
            }
        }
        val w = _feed.value?.weather
        val lat = w?.lat
        val lon = w?.lon
        if (lat != null && lon != null && now - radarAt >= 10 * 60_000L) {
            radarAt = now
            viewModelScope.launch {
                val got = withContext(Dispatchers.IO) { runCatching { RainMap.build(lat, lon) }.onFailure { Log.w(TAG, "rain map: ${it.message}") }.getOrNull() }
                Log.i(TAG, if (got != null) "rain map: ${got.frames.size} pictures" else "rain map: none (RainViewer or the map's tiles did not come)")
                if (got != null) radar.value = got else radarAt = now - 8 * 60_000L
            }
        }
    }

    // ------------------------------------------------------------------ headlines

    fun loadNews() {
        val now = System.currentTimeMillis()
        if (now - newsAt < 5 * 60_000L) return
        newsAt = now
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { Api.get("/api/news/items?show=all&limit=40") }
            val o = if (r.status == 200) r.json() else null
            if (o != null) {
                news.value = o.optJSONArray("items").objects()
                newsWhy.value = ""
            } else {
                newsWhy.value = r.why.ifEmpty { "No answer" }
                newsAt = now - 4 * 60_000L
            }
        }
    }

    // ------------------------------------------------------------------ the house, as it changes

    /** Home Assistant's tiles follow the house within a second (the start page's /api/ha/events), not at the next
     *  feed: a light switched at the wall, or anywhere else, shows at once. */
    private suspend fun live() {
        while (currentCoroutineContext().isActive) {
            if (_feed.value?.home == null) {
                delay(30_000)
                continue
            }
            val ctx = currentCoroutineContext()
            runCatching {
                Api.events("/api/ha/events", { ctx.isActive && _signedIn.value }) { data ->
                    runCatching { JSONObject(data) }.getOrNull()?.let(::house)
                }
            }
            delay(10_000)
        }
    }

    private fun house(o: JSONObject) {
        val by = o.optJSONArray("items").objects().associateBy { it.optString("id") }
        _feed.update { f ->
            val h = f?.home ?: return@update f
            f.copy(home = h.copy(items = h.items.map { it ->
                val n = by[it.id] ?: return@map it
                it.copy(text = n.str("text").ifEmpty { n.str("state") }, on = if (n.has("on") && !n.isNull("on")) n.optBoolean("on") else null)
            }))
        }
    }

    fun refresh() {
        viewModelScope.launch { loadFeed() }
    }

    private suspend fun loadFeed() {
        val tz = Prefs.tz.ifEmpty { ZoneId.systemDefault().id }
        val r = withContext(Dispatchers.IO) { Api.get("/api/wall/feed?tz=" + URLEncoder.encode(tz, "UTF-8")) }
        if (r.status == 401) {
            signOut("The start page at ${Prefs.server} did not take this tablet's sign-in (${r.why}). Sign in again.")
            return
        }
        val o = if (r.status == 200) r.json() else null
        if (o == null) {
            feedWhy.value = r.why.ifEmpty { "The start page's answer could not be read" }
            return
        }
        val f = runCatching { Feed.parse(o, System.currentTimeMillis() / 1000) }.getOrNull()
        if (f == null) {
            feedWhy.value = "The start page's answer could not be read"
            return
        }
        val still = f.tasks?.map { it.id }?.toSet() ?: emptySet()
        ticked.value = ticked.value intersect still
        _feed.value = f
        feedWhy.value = ""
    }

    // ------------------------------------------------------------------ the photos

    private suspend fun photos() {
        while (true) {
            val f = _feed.value
            if (f == null || f.bg != "photos" || f.photos.isEmpty()) {
                if (f != null && f.bg != "photos") _photo.value = null
                delay(2_000)
                continue
            }
            val list = f.photos
            var tries = 0
            while (tries < list.size) {
                photoIndex = (photoIndex + 1) % list.size
                val p = list[photoIndex]
                val got = withContext(Dispatchers.IO) { fetchPhoto(p) }
                if (got != null) {
                    _photo.value = got
                    break
                }
                tries++  // a photo that failed is skipped at once
            }
            val wait = (_feed.value?.every ?: 60) * 1000L
            val asked = skipNow.value
            val until = System.currentTimeMillis() + wait
            while (System.currentTimeMillis() < until && skipNow.value == asked) delay(250)
        }
    }

    private fun fetchPhoto(p: Photo): Shown? {
        val w = screenW.coerceIn(64, 1920)
        val h = screenH.coerceIn(64, 1200)
        val r = Api.get("/api/wall/photo/${p.id}.jpg?w=$w&h=$h")
        val b = r.body ?: return null
        if (r.status != 200) return null
        return runCatching {
            val bm = BitmapFactory.decodeByteArray(b, 0, b.size) ?: return null
            Shown(p, bm.asImageBitmap(), top = brightness(bm, 0f, 0.36f), bottom = brightness(bm, 0.5f, 1f))
        }.getOrNull()
    }

    /** The mean brightness (0…1) of a band of the photo, from a pixel in every sixteen each way: the shade behind the
     *  wall's text is as dark as the photo there is bright, as the firmware's shades_for. */
    private fun brightness(bm: Bitmap, from: Float, to: Float): Float {
        var sum = 0L
        var n = 0
        var y = (bm.height * from).toInt()
        val end = (bm.height * to).toInt().coerceAtMost(bm.height)
        while (y < end) {
            var x = 0
            while (x < bm.width) {
                val c = bm.getPixel(x, y)
                sum += (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                n++
                x += 16
            }
            y += 16
        }
        return if (n == 0) 0.5f else sum / (n * 255f)
    }

    fun nextPhoto() {
        skipNow.value++
    }

    fun favorite() {
        val s = _photo.value ?: return
        val on = !s.favorite
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { Api.post("/api/wall/photos/${s.photo.id}/favorite", JSONObject().put("on", on)) }
            if (r.ok) {
                if (_photo.value?.photo?.id == s.photo.id) _photo.value = _photo.value?.copy(favorite = on)
                toast.value = if (on) "A favorite in ioPix" else "No longer a favorite"
            } else {
                toast.value = r.why
            }
        }
    }

    // ------------------------------------------------------------------ the taps that change something

    fun taskDone(t: WallTask) {
        ticked.value = ticked.value + t.id
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { Api.post("/api/wall/tasks/${t.id}/done") }
            if (!r.ok) {
                ticked.value = ticked.value - t.id
                toast.value = r.why
            }
        }
    }

    fun haTap(item: HaItem) {
        if (item.tap.isEmpty()) return
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { Api.post("/api/ha/${item.id}/${item.tap}") }
            if (!r.ok) toast.value = r.why
            delay(800)
            loadFeed()
        }
    }

    /** Adds an event (minutes < 0: all day) or a task (day < 0: no due date), as ui_panels.c's add_call. */
    fun add(event: Boolean, title: String, day: Int, minutes: Int, on: LocalDate? = null, done: (String?) -> Unit) {
        val zone = _feed.value?.zone?.ifEmpty { null } ?: ZoneId.systemDefault().id
        val date = on ?: LocalDate.now(ZoneId.of(zone)).plusDays(day.coerceAtLeast(0).toLong())
        val o = JSONObject().put("title", title).put("timezone", zone)
        val path: String
        if (event) {
            path = "/api/widgets/iocalendar/events"
            if (minutes < 0) {
                o.put("start", date.toString()).put("allDay", true)
            } else {
                val f = DateTimeFormatter.ofPattern("HH:mm:ss")
                o.put("start", "${date}T${LocalTime.of(minutes / 60, minutes % 60).format(f)}").put("allDay", false)
                val end = minutes + 60
                if (end < 24 * 60) o.put("end", "${date}T${LocalTime.of(end / 60, end % 60).format(f)}")
            }
        } else {
            path = "/api/widgets/iotask/tasks"
            if (day >= 0) o.put("due", date.toString())
        }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { Api.post(path, o) }
            if (r.ok) {
                toast.value = if (event) "Added to ioCalendar" else "Added to ioTask"
                forgetMonths()
                done(null)
                loadFeed()
            } else {
                done(r.why.ifEmpty { "It was not added" })
            }
        }
    }

    // ------------------------------------------------------------------ the views beside the wall

    private suspend fun listViews() {
        val now = System.currentTimeMillis()
        if (now - listedAt < 30 * 60_000L && views.value.isNotEmpty()) return
        val r = withContext(Dispatchers.IO) { Api.get("/api/trmnl") }
        val o = (if (r.status == 200) r.json() else null) ?: return
        val keys = o.optJSONArray("screens").objects().map { it.optString("key") }.toMutableSet()
        // the views that are the tablet's own: its Home view (Home Assistant set up) and the headlines (feeds followed)
        val rooms = withContext(Dispatchers.IO) { Api.get("/api/ha/rooms") }
        if (_feed.value?.home != null || (rooms.status == 200 && rooms.json()?.optBoolean("enabled") == true)) keys.add("home")
        val feeds = withContext(Dispatchers.IO) { Api.get("/api/news") }
        if (feeds.status == 200 && (feeds.json()?.optJSONArray("feeds")?.length() ?: 0) > 0) keys.add("news")
        views.value = VIEW_KINDS.map { it.key }.filter { it in keys }
        listedAt = now
    }

    /** The view's data, asked again when it is older than 55 seconds. */
    fun loadView(key: String) {
        val at = viewAt[key] ?: 0L
        if (System.currentTimeMillis() - at < 55_000) return
        viewAt[key] = System.currentTimeMillis()
        viewModelScope.launch {
            val tz = Prefs.tz.ifEmpty { ZoneId.systemDefault().id }
            val r = withContext(Dispatchers.IO) {
                Api.get("/api/trmnl/$key?clock=${if (Prefs.clock24) 24 else 12}&tz=" + URLEncoder.encode(tz, "UTF-8"))
            }
            val o = if (r.status == 200) r.json() else null
            if (o != null) {
                viewData.value = viewData.value + (key to o)
                viewWhy.value = viewWhy.value - key
            } else {
                viewWhy.value = viewWhy.value + (key to r.why.ifEmpty { "No answer" })
                viewAt[key] = 0L
            }
        }
    }
}
