package net.iothing.iowall

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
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
 *  money: a wall is read by whoever walks by, so the household's bills and accounts are never on it. */
data class ViewKind(val key: String, val name: String)

val VIEW_KINDS = listOf(
    ViewKind("calendar", "Calendar"), ViewKind("tasks", "Tasks"), ViewKind("health", "Health"),
    ViewKind("docs", "Documents"), ViewKind("weather", "Weather"),
)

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

    private var feedJob: Job? = null
    private var photoJob: Job? = null
    private var liveJob: Job? = null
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
    }

    fun signOut(why: String = "") {
        Prefs.forgetSignIn()
        feedJob?.cancel()
        photoJob?.cancel()
        liveJob?.cancel()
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
    fun add(event: Boolean, title: String, day: Int, minutes: Int, done: (String?) -> Unit) {
        val zone = _feed.value?.zone?.ifEmpty { null } ?: ZoneId.systemDefault().id
        val date = LocalDate.now(ZoneId.of(zone)).plusDays(day.coerceAtLeast(0).toLong())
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
        val keys = o.optJSONArray("screens").objects().map { it.optString("key") }.toSet()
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
