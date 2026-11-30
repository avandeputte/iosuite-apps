package net.iothing.iowall.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Window
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.iothing.iowall.Prefs
import net.iothing.iowall.WallModel
import net.iothing.iowall.objects
import net.iothing.iowall.str
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import kotlin.math.roundToInt

/* The tablet's room: the things of Home Assistant an admin picked for the room the tablet hangs in (the start page's
 * /api/ha/rooms, iostart/homeassistant in avandeputte/iosuite), each a tile to read and, where the admin lets it, to
 * tap: a light with its brightness, the thermostat, a blind, what plays. A room is made and changed right here, by an
 * admin; every tablet then picks the one it is in. */

/** The kinds a tap can do something to, and those of them a new pick is switched by a tap from the start (a lock, a
 *  garage door, a siren: only when the admin says so). */
private val SWITCHED = setOf("light", "switch", "fan", "input_boolean", "humidifier", "media_player", "scene", "script", "automation",
    "button", "input_button", "lock", "cover", "vacuum", "siren", "climate")
private val SWITCHED_AT_FIRST = SWITCHED - setOf("lock", "cover", "siren", "automation")
private val RUN_ONCE = setOf("scene", "script", "button", "input_button", "automation")
private val LIT = setOf("light", "switch", "fan", "input_boolean", "humidifier", "media_player", "vacuum", "siren")

private val TILE = Color(0xB3141C28)
private val TILE_ON = Color(0xF0FFD36B)
private val INK = Color(0xFF1B1B1B)

private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

private fun JSONObject.dbl(k: String): Double? = (opt(k) as? Number)?.toDouble()

/** What plays in the room, if anything does: the player that plays, or one that is paused with something on it. */
fun playingIn(room: JSONObject?): JSONObject? {
    val players = room?.optJSONArray("items").objects().filter { it.optString("domain") == "media_player" }
    return players.firstOrNull { it.optString("state") == "playing" }
        ?: players.firstOrNull { it.optString("state") == "paused" && it.optJSONObject("media")?.str("title").orEmpty().isNotEmpty() }
}

/** "Lamp" of "Living room lamp", in the living room. */
private fun short(name: String, room: String): String =
    if (room.isNotEmpty() && name.length > room.length + 1 && name.startsWith(room, ignoreCase = true))
        name.substring(room.length).trim().replaceFirstChar { it.uppercase() }
    else name

private fun iconOf(domain: String, kind: String): ImageVector = when (domain) {
    "light" -> Icons.Filled.Lightbulb
    "switch", "input_boolean" -> Icons.Filled.PowerSettingsNew
    "fan" -> Icons.Filled.Air
    "climate" -> Icons.Filled.Thermostat
    "cover" -> Icons.Filled.Window
    "lock" -> Icons.Filled.Lock
    "media_player" -> Icons.Filled.Speaker
    "scene", "script", "automation", "button", "input_button" -> Icons.Filled.AutoAwesome
    "vacuum" -> Icons.Filled.CleaningServices
    "person", "device_tracker" -> Icons.Filled.Person
    "humidifier" -> Icons.Filled.WaterDrop
    "weather" -> Icons.Filled.Cloud
    else -> when (kind) {
        "temperature" -> Icons.Filled.Thermostat
        "humidity", "moisture" -> Icons.Filled.WaterDrop
        "door", "garage_door", "opening" -> Icons.Filled.MeetingRoom
        "window" -> Icons.Filled.Window
        "power", "energy", "battery", "current", "voltage" -> Icons.Filled.Bolt
        "illuminance" -> Icons.Filled.WbSunny
        else -> Icons.Filled.Sensors
    }
}

@Composable
fun HomeView(model: WallModel, now: ZonedDateTime, open: (Open) -> Unit) {
    val room by model.room.collectAsStateWithLifecycle()
    val why by model.roomWhy.collectAsStateWithLifecycle()
    val id by model.roomId.collectAsStateWithLifecycle()
    val r = room
    ViewFrame(r?.str("name").orEmpty().ifEmpty { "Home" }, now, actions = { Tab(if (id.isEmpty()) "Choose the room" else "Room", false) { open(Open.Room) } }) {
        when {
            id.isEmpty() -> Column(Modifier.fillMaxSize().padding(bottom = p(60)), verticalArrangement = Arrangement.spacedBy(p(18), Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Which room is this tablet in?", color = TEXT, fontSize = f(44), fontWeight = FontWeight.Light)
                Text("Choose a room, or make one from what Home Assistant has there: its lights and switches, the thermostat, the blinds, " +
                    "what plays, the sensors.", Modifier.fillMaxWidth(0.62f), color = DIM, fontSize = f(26), lineHeight = f(34), textAlign = TextAlign.Center)
                Btn("Choose the room", on = true) { open(Open.Room) }
            }
            r == null -> Message(why.ifEmpty { "Asking the start page…" })
            else -> RoomBody(model, r, why)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomBody(model: WallModel, r: JSONObject, why: String) {
    val items = r.optJSONArray("items").objects()
    val room = r.str("name")
    if (items.isEmpty()) return Message(why.ifEmpty { "Nothing in this room yet. Tap Room, top left, to add its lights, switches and sensors." })
    val player = playingIn(r)
    val rest = items.filter { it.optString("id") != player?.optString("id") }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(p(28))) {
        if (player != null) PlayerCard(model, player, room, Modifier.width(p(380)).fillMaxHeight())
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(p(12))) {
            if (why.isNotEmpty()) Line(why, 22, RED)
            // four across, three beside what plays
            val width = if (player != null) 249 else 285
            FlowRow(horizontalArrangement = Arrangement.spacedBy(p(14)), verticalArrangement = Arrangement.spacedBy(p(14))) {
                rest.forEach { key(it.optString("id")) { Tile(model, it, room, width) } }
            }
        }
    }
}

/** A slider that shows [value] until a finger moves it, and says where it was let go; it keeps the finger's place
 *  for a few seconds, until the house has caught up. */
@Composable
private fun Slide(value: Float, from: Float, to: Float, modifier: Modifier, onDark: Boolean, onSet: (Int) -> Unit) {
    var mine by remember { mutableStateOf<Float?>(null) }
    var held by remember { mutableStateOf(false) }
    var let by remember { mutableIntStateOf(0) }
    LaunchedEffect(let) {
        if (let > 0) {
            delay(4000)
            if (!held) mine = null
        }
    }
    val main = if (onDark) TEXT else INK
    Slider(
        value = (mine ?: value).coerceIn(from, to),
        onValueChange = { held = true; mine = it },
        onValueChangeFinished = {
            held = false
            mine?.let { onSet(it.roundToInt()) }
            let++
        },
        valueRange = from..to,
        modifier = modifier,
        colors = SliderDefaults.colors(thumbColor = main, activeTrackColor = main, inactiveTrackColor = main.copy(alpha = 0.25f)),
    )
}

@Composable
private fun Mini(text: String, dark: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(p(10))).background(if (dark) Color(0x33FFFFFF) else Color(0x26000000)).clickable(onClick = onClick)
        .padding(horizontal = p(14), vertical = p(7)), contentAlignment = Alignment.Center) {
        Line(text, 22, if (dark) TEXT else INK, weight = FontWeight.Medium)
    }
}

/** One thing of the room: its name, how it is, and what a finger can do to it. */
@Composable
private fun Tile(model: WallModel, it: JSONObject, room: String, width: Int) {
    val id = it.optString("id")
    val domain = it.optString("domain")
    val isOn = it.has("on") && !it.isNull("on") && it.optBoolean("on")
    val gone = it.optString("state") in setOf("unavailable", "missing", "unknown")
    val may = it.optBoolean("control") && !gone
    val lit = isOn && domain in LIT
    val name = short(it.str("name"), room)
    val main = if (lit) INK else TEXT
    val second = when {
        lit -> Color(0xFF3A3A3A)
        isOn -> SUNNY     // a door that is open, a lock that is not locked
        else -> DIM
    }
    val light = it.optJSONObject("light")
    val climate = it.optJSONObject("climate")
    val cover = it.optJSONObject("cover")
    Column(
        Modifier.width(p(width)).height(p(156)).clip(RoundedCornerShape(p(18))).background(if (lit) TILE_ON else TILE)
            .clickable(enabled = may && domain != "climate" && domain != "cover") {
                model.thingAct(id, "toggle")
                if (domain in RUN_ONCE) model.toast.value = name
            }.padding(horizontal = p(16), vertical = p(12)),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
            Icon(iconOf(domain, it.str("class")), null, Modifier.size(p(30)), tint = if (lit) INK else if (isOn) SUNNY else DIM)
            Line(name, 24, main, Modifier.weight(1f), weight = FontWeight.SemiBold)
        }
        Line(it.str("text"), 22, second, Modifier.padding(top = p(4)))
        Box(Modifier.weight(1f))
        when {
            !may -> {}
            domain == "light" && light?.optBoolean("dims") == true ->
                Slide((light?.dbl("brightness") ?: 0.0).toFloat(), 0f, 100f, Modifier.fillMaxWidth().height(p(44)), onDark = !lit) { v ->
                    if (v < 1) model.thingAct(id, "off") else model.thingSet(id, JSONObject().put("brightness", v.coerceIn(1, 100)))
                }
            climate != null -> {
                val target = climate.dbl("target")
                val step = climate.dbl("step") ?: 0.5
                if (target != null) {
                    fun set(t: Double) = model.thingSet(id, JSONObject().put("temperature",
                        t.coerceIn(climate.dbl("min") ?: 7.0, climate.dbl("max") ?: 35.0)))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
                        Mini("−", true) { set(target - step) }
                        Line("%.1f°".format(target).replace(".0°", "°"), 26, modifier = Modifier.weight(1f), align = TextAlign.Center)
                        Mini("+", true) { set(target + step) }
                    }
                }
            }
            cover != null -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(p(8))) {
                if (cover.optBoolean("canOpen")) Mini("Open", true, Modifier.weight(1f)) { model.thingSet(id, JSONObject().put("action", "open")) }
                if (cover.optBoolean("canStop")) Mini("Stop", true, Modifier.weight(1f)) { model.thingSet(id, JSONObject().put("action", "stop")) }
                if (cover.optBoolean("canClose")) Mini("Close", true, Modifier.weight(1f)) { model.thingSet(id, JSONObject().put("action", "close")) }
            }
        }
    }
}

// ------------------------------------------------------------------ what plays

/** Where the track is now, in seconds: where Home Assistant last said it was, and the time since while it plays. */
private fun position(media: JSONObject, playing: Boolean, now: Long): Double? {
    val at = media.dbl("position") ?: return null
    if (!playing) return at
    val said = runCatching { OffsetDateTime.parse(media.str("positionAt")).toInstant().toEpochMilli() }.getOrNull() ?: return at
    return at + (now - said).coerceAtLeast(0) / 1000.0
}

private fun minutes(seconds: Double): String = seconds.toLong().let { "%d:%02d".format(it / 60, it % 60) }

@Composable
private fun Round(icon: ImageVector, what: String, size: Int, filled: Boolean = false, onClick: () -> Unit) {
    Icon(icon, what, Modifier.size(p(size)).clip(CircleShape).background(if (filled) TEXT else Color.Transparent).clickable(onClick = onClick)
        .padding(p(size / 6)), tint = if (filled) INK else TEXT)
}

/** The sleeve, the title, where the track is, and the buttons a player has: what plays in the room. */
@Composable
private fun PlayerCard(model: WallModel, it: JSONObject, room: String, modifier: Modifier) {
    val id = it.optString("id")
    val media = it.optJSONObject("media") ?: JSONObject()
    val may = it.optBoolean("control")
    val playing = it.optString("state") == "playing"
    val address = media.str("picture")
    val sleeve by produceState<ImageBitmap?>(null, address) { value = model.picture(address) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    Column(modifier.clip(RoundedCornerShape(p(24))).background(TILE).padding(p(20)), horizontalAlignment = Alignment.CenterHorizontally) {
        Line(short(it.str("name"), room).uppercase(), 18, DIM, weight = FontWeight.Bold)
        Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = p(12)), contentAlignment = Alignment.Center) {
            val s = sleeve
            if (s != null) {
                Image(s, null, Modifier.aspectRatio(1f).clip(RoundedCornerShape(p(16))), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(p(16))).background(Color(0x33FFFFFF)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.MusicNote, null, Modifier.size(p(96)), tint = DIM)
                }
            }
        }
        Line(media.str("title").ifEmpty { it.str("text") }, 28, weight = FontWeight.SemiBold)
        val by = listOf(media.str("artist"), media.str("album")).filter(String::isNotEmpty).joinToString(" · ")
        if (by.isNotEmpty()) Line(by, 22, DIM)
        val length = media.dbl("duration")
        val at = position(media, playing, now)
        if (length != null && length > 0 && at != null) {
            Row(Modifier.fillMaxWidth().padding(top = p(10)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
                Line(minutes(at.coerceAtMost(length)), 18, DIM)
                Box(Modifier.weight(1f).height(p(6)).clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF))) {
                    Box(Modifier.fillMaxWidth((at / length).toFloat().coerceIn(0f, 1f)).fillMaxHeight().background(TEXT))
                }
                Line(minutes(length), 18, DIM)
            }
        }
        if (may) {
            Row(Modifier.padding(top = p(8)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(18))) {
                if (media.optBoolean("canPrevious")) Round(Icons.Filled.SkipPrevious, "Previous", 60) { model.thingSet(id, JSONObject().put("action", "previous")) }
                when {
                    playing && media.optBoolean("canPause") -> Round(Icons.Filled.Pause, "Pause", 76, true) { model.thingSet(id, JSONObject().put("action", "pause")) }
                    playing && media.optBoolean("canStop") -> Round(Icons.Filled.Stop, "Stop", 76, true) { model.thingSet(id, JSONObject().put("action", "stop")) }
                    !playing && media.optBoolean("canPlay") -> Round(Icons.Filled.PlayArrow, "Play", 76, true) { model.thingSet(id, JSONObject().put("action", "play")) }
                }
                if (media.optBoolean("canNext")) Round(Icons.Filled.SkipNext, "Next", 60) { model.thingSet(id, JSONObject().put("action", "next")) }
            }
            val volume = media.dbl("volume")
            if (media.optBoolean("canVolume") && volume != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(8))) {
                    Icon(Icons.Filled.VolumeUp, null, Modifier.size(p(28)), tint = DIM)
                    Slide(volume.toFloat(), 0f, 100f, Modifier.weight(1f).height(p(44)), onDark = true) { v ->
                        model.thingSet(id, JSONObject().put("volume", v.coerceIn(0, 100)))
                    }
                }
            }
        }
    }
}

/** On the wall itself, while something plays in the room: its sleeve, what it is, and a button to pause it. */
@Composable
fun PlayingStrip(model: WallModel, onOpen: () -> Unit) {
    val room by model.room.collectAsStateWithLifecycle()
    val it = playingIn(room)?.takeIf { p -> p.optString("state") == "playing" } ?: return
    val media = it.optJSONObject("media") ?: return
    val title = media.str("title")
    if (title.isEmpty()) return
    val address = media.str("picture")
    val sleeve by produceState<ImageBitmap?>(null, address) { value = model.picture(address) }
    Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0x8C000000)).clickable(onClick = onOpen).padding(start = p(6), end = p(8), top = p(5), bottom = p(5)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(12))) {
        val s = sleeve
        if (s != null) Image(s, null, Modifier.size(p(44)).clip(CircleShape), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.MusicNote, null, Modifier.size(p(44)).padding(p(8)), tint = DIM)
        Column(Modifier.width(p(330))) {
            Line(title, 22)
            if (media.str("artist").isNotEmpty()) Line(media.str("artist"), 18, DIM)
        }
        if (it.optBoolean("control") && media.optBoolean("canPause")) {
            Round(Icons.Filled.Pause, "Pause", 44) { model.thingSet(it.optString("id"), JSONObject().put("action", "pause")) }
        }
    }
}

// ------------------------------------------------------------------ choosing the room, making one

private data class Pick(val id: String, val name: String, val text: String, val control: Boolean)

/** Which room this tablet is in; and, for an admin, making a room or changing one. */
@Composable
fun RoomPanel(model: WallModel, onClose: () -> Unit) {
    val current by model.roomId.collectAsStateWithLifecycle()
    var rooms by remember { mutableStateOf<List<JSONObject>?>(null) }
    var canEdit by remember { mutableStateOf(false) }
    var why by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<String?>(null) }   // a room's id, "" for a new one, null: the list
    var gate by remember { mutableStateOf<(() -> Unit)?>(null) }
    var asked by remember { mutableIntStateOf(0) }

    /** What changes the rooms asks for the PIN first, when one is set: a room says what a tap may switch. */
    fun guarded(what: () -> Unit) {
        if (Prefs.pin.isEmpty()) what() else gate = what
    }
    LaunchedEffect(asked) {
        val r = model.ask("/api/ha/rooms")
        val o = if (r.status == 200) r.json() else null
        when {
            o == null -> why = if (r.status == 404 || r.status == 405) "The start page has no rooms yet: it needs its update first." else r.why.ifEmpty { "No answer" }
            !o.optBoolean("enabled") -> why = "Home Assistant is not set up on the start page (Settings › Home Assistant)."
            else -> {
                why = ""
                rooms = o.optJSONArray("rooms").objects()
                canEdit = o.optBoolean("canEdit")
            }
        }
    }
    val e = editing
    if (e != null) {
        RoomEditor(model, e) {
            editing = null
            asked++
        }
    } else {
        Panel("This tablet's room", onClose, width = 900) {
            val list = rooms
            if (why.isNotEmpty()) Line(why, 24, RED)
            else if (list == null) Line("Asking the start page…", 24, DIM)
            else if (list.isEmpty()) {
                Text(if (canEdit) "No rooms yet. Make one for the room this tablet hangs in: you pick what of Home Assistant is in it."
                    else "No rooms yet. An admin makes them, on a tablet signed in as one (${Prefs.user} is not).", color = DIM, fontSize = f(24), lineHeight = f(32))
            }
            list.orEmpty().forEach { r ->
                val id = r.optString("id")
                val n = r.optInt("count")
                SetRow(r.str("name"), if (n == 1) "1 thing" else "$n things") {
                    Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                        Btn(if (id == current) "Shown here" else "Show here", on = id == current) {
                            model.useRoom(id)
                            onClose()
                        }
                        if (canEdit) Btn("Change") { guarded { editing = id } }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                if (canEdit) Btn("A new room") { guarded { editing = "" } }
                if (current.isNotEmpty()) Btn("No room on this tablet") { model.useRoom("") }
            }
            if (list != null && !canEdit && list.isNotEmpty()) {
                Text("Rooms are made and changed by an admin, on a tablet signed in as one.", color = DIM, fontSize = f(22))
            }
        }
    }
    PinGate(gate) { gate = null }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomEditor(model: WallModel, id: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var picks by remember { mutableStateOf<List<Pick>>(emptyList()) }
    var ready by remember { mutableStateOf(id.isEmpty()) }
    var status by remember { mutableStateOf("") }
    var areas by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var area by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var finding by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (id.isNotEmpty()) {
            val r = model.ask("/api/ha/rooms/${enc(id)}?edit=1")
            val o = if (r.status == 200) r.json() else null
            if (o != null && !o.has("error") && o.optBoolean("enabled", true)) {
                name = o.str("name")
                picks = o.optJSONArray("items").objects().map { Pick(it.optString("id"), it.str("name"), it.str("text"), it.optBoolean("control")) }
                ready = true
            } else {
                // without the room as it is, saving would empty it: nothing is saved from here
                status = o?.str("error").orEmpty().ifEmpty { r.why.ifEmpty { "The room could not be read" } }
            }
        }
        val a = model.ask("/api/ha/areas")
        if (a.status == 200) areas = a.json()?.optJSONArray("areas").objects().filter { it.optInt("count") > 0 }
    }
    // what Home Assistant has in the area tapped, or by the words typed
    LaunchedEffect(area, query) {
        val q = query.trim()
        if (area.isEmpty() && q.length < 2) {
            found = emptyList()
            return@LaunchedEffect
        }
        delay(350)
        finding = true
        try {
            val r = model.ask("/api/ha/search?n=${if (area.isEmpty()) 50 else 200}&q=${enc(q)}&area=${enc(area)}")
            found = if (r.status == 200) r.json()?.optJSONArray("items").objects() else emptyList()
            if (r.status != 200) status = r.why
        } finally {
            finding = false
        }
    }

    fun save() {
        if (!ready) return
        if (name.isBlank()) {
            status = "A name for the room, please"
            return
        }
        status = "Saving…"
        val body = JSONObject().put("name", name.trim())
            .put("entities", JSONArray(picks.map { JSONObject().put("id", it.id).put("control", it.control) }))
        scope.launch {
            val r = model.saveRoom(id, body)
            val saved = r.json()?.optString("id").orEmpty()
            if (r.ok && saved.isNotEmpty()) {
                // a room made here is this tablet's; one changed here is shown again as it now is
                if (id.isEmpty()) model.useRoom(saved) else if (saved == model.roomId.value) model.loadRoom()
                onBack()
            } else {
                status = r.why.ifEmpty { "It was not saved" }
            }
        }
    }

    Panel(if (id.isEmpty()) "A new room" else "Change the room", onBack, width = 1100) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(12))) {
            Field(name, { name = it.take(40) }, "The room's name, e.g. Living room", Modifier.weight(1f), capitalize = true)
            Btn("Save", on = ready) { save() }
            if (id.isNotEmpty()) {
                Btn(if (sure) "Really remove it" else "Remove the room", color = if (sure) Color(0xFF7A2A22) else null) {
                    if (!sure) sure = true
                    else scope.launch {
                        val r = model.deleteRoom(id)
                        if (r.ok) {
                            if (id == model.roomId.value) model.useRoom("")
                            onBack()
                        } else status = r.why.ifEmpty { "It was not removed" }
                    }
                }
            }
        }
        if (status.isNotEmpty()) Line(status, 22, if (status == "Saving…") DIM else RED)

        Head("IN THIS ROOM")
        if (picks.isEmpty()) Line(if (ready) "Nothing yet: add from below." else "…", 24, DIM)
        picks.forEachIndexed { i, pk ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
                Column(Modifier.weight(1f)) {
                    Line(pk.name, 26)
                    Line(listOf(pk.id, pk.text).filter(String::isNotEmpty).joinToString("  ·  "), 18, DIM)
                }
                if (pk.id.substringBefore('.') in SWITCHED) {
                    Btn(if (pk.control) "A tap switches it" else "Only shown", on = pk.control) {
                        picks = picks.toMutableList().also { l -> l[i] = pk.copy(control = !pk.control) }
                    }
                }
                Btn("↑") { if (i > 0) picks = picks.toMutableList().also { l -> l.add(i - 1, l.removeAt(i)) } }
                Btn("Remove") { picks = picks.filterIndexed { j, _ -> j != i } }
            }
        }

        Head("ADD")
        if (areas.isNotEmpty()) {
            Text("An area of Home Assistant shows what it has there; or search by name.", color = DIM, fontSize = f(22))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(p(8)), verticalArrangement = Arrangement.spacedBy(p(8))) {
                areas.forEach { a ->
                    val aid = a.optString("id")
                    Btn(a.str("name"), on = area == aid) { area = if (area == aid) "" else aid }
                }
            }
        }
        Field(query, { query = it.take(60) }, "Search Home Assistant: lamp, thermostat, door…", Modifier.fillMaxWidth())
        if (finding) Line("Asking Home Assistant…", 22, DIM)
        val fresh = found.filter { f -> picks.none { it.id == f.optString("id") } }
        if (!finding && fresh.isEmpty() && (area.isNotEmpty() || query.trim().length >= 2)) Line("Nothing more there", 22, DIM)
        fresh.forEach { f ->
            val fid = f.optString("id")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
                Column(Modifier.weight(1f)) {
                    Line(f.str("name"), 24)
                    Line(listOf(fid, f.str("text")).filter(String::isNotEmpty).joinToString("  ·  "), 18, DIM)
                }
                Btn("Add") { picks = picks + Pick(fid, f.str("name"), f.str("text"), f.optString("domain") in SWITCHED_AT_FIRST) }
            }
        }
    }
}
