package net.iothing.iowall.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.filled.Checklist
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
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.iothing.iowall.Prefs
import net.iothing.iowall.WallModel
import net.iothing.iowall.objects
import net.iothing.iowall.str
import org.json.JSONObject
import java.net.URLEncoder
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import kotlin.math.roundToInt

/* The tablet's room: what Home Assistant has in the area the tablet hangs in (the start page's /api/ha/rooms,
 * iostart/homeassistant in avandeputte/iosuite), each a tile to read and, where the room lets it, to tap: a light with
 * its brightness, the thermostat, a blind, what plays. The rooms are Home Assistant's own areas; every tablet picks
 * the one it is in, and an admin may change there what a room shows and what a tap switches. */

private val RUN_ONCE = setOf("scene", "script", "button", "input_button", "automation")
private val LIT = setOf("light", "switch", "fan", "input_boolean", "humidifier", "media_player", "vacuum", "siren")

private val GONE = setOf("unavailable", "missing", "unknown")

private const val TILE_LOW = 156     // a tile's height in a full room
private const val TILE_HIGH = 310    // and in a room of a few things
private val TILE = Color(0xB3141C28)
private val TILE_ON = Color(0xF0FFD36B)
internal val INK = Color(0xFF1B1B1B)

private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

internal fun JSONObject.dbl(k: String): Double? = (opt(k) as? Number)?.toDouble()

/** What plays in the room, if anything does: the player that plays, or one that is paused with something on it. */
fun playingIn(room: JSONObject?): JSONObject? {
    val players = room?.optJSONArray("items").objects().filter { it.optString("domain") == "media_player" }
    return players.firstOrNull { it.optString("state") == "playing" }
        ?: players.firstOrNull { it.optString("state") == "paused" && it.optJSONObject("media")?.str("title").orEmpty().isNotEmpty() }
}

/** "Lamp" of "Living room lamp", in the living room. */
internal fun short(name: String, room: String): String =
    if (room.isNotEmpty() && name.length > room.length + 1 && name.startsWith(room, ignoreCase = true))
        name.substring(room.length).trim().replaceFirstChar { it.uppercase() }
    else name

internal fun iconOf(domain: String, kind: String): ImageVector = when (domain) {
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
    "water_heater" -> Icons.Filled.Thermostat
    "select", "input_select" -> Icons.Filled.Checklist
    "number", "input_number" -> Icons.Filled.Speed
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
            else -> RoomBody(model, r, why, open)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomBody(model: WallModel, r: JSONObject, why: String, open: (Open) -> Unit) {
    val all = r.optJSONArray("items").objects()
    // what Home Assistant keeps aside on a device (its settings, its upkeep) is no tile: it is in its device's panel
    val items = all.filter { !it.optBoolean("aside") }
    val devices = all.groupingBy { it.optString("device") }.eachCount()
    val room = r.str("name")
    if (items.isEmpty()) return Message(why.ifEmpty { "Nothing in this room yet. Tap Room, top left, to add its lights, switches and sensors." })
    val player = playingIn(r)
    // what does not answer goes last: it has nothing to say and nothing to tap
    val rest = items.filter { it.optString("id") != player?.optString("id") }.sortedBy { it.optString("state") in GONE }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(p(28))) {
        if (player != null) PlayerCard(model, player, room, Modifier.width(p(380)).fillMaxHeight()) { open(Open.Thing(player.optString("id"))) }
        val scroll = rememberScrollState()
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            // four across, three beside what plays; a room of a few things has them as tall as the screen lets them
            // be (two rows fill it), and a room of many has small ones and scrolls
            val across = if (player != null) 3 else 4
            val width = if (player != null) 249 else 285
            val rows = (rest.size + across - 1) / across
            val room4 = maxHeight.value / LocalUnit.current - (if (why.isNotEmpty()) 40 else 0)
            val height = ((room4 - (rows - 1) * 14) / rows.coerceAtLeast(1)).toInt().coerceIn(TILE_LOW, TILE_HIGH)
            Column(Modifier.fillMaxSize().then(if (scroll.canScrollForward) Modifier.fadeBottom(0.9f) else Modifier).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(p(12))) {
                if (why.isNotEmpty()) Line(why, 22, RED)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(p(14)), verticalArrangement = Arrangement.spacedBy(p(14))) {
                    rest.forEach {
                        val id = it.optString("id")
                        // more than the tile shows: what the thing itself takes, or what else its device has
                        val more = hasMore(it) || (it.optString("device").isNotEmpty() && (devices[it.optString("device")] ?: 0) > 1)
                        key(id) { Tile(model, it, room, width, height, more) { open(Open.Thing(id)) } }
                    }
                }
            }
        }
    }
}

/** A slider that shows [value] until a finger moves it, and says where it was let go; it keeps the finger's place
 *  for a few seconds, until the house has caught up. */
@Composable
internal fun Slide(value: Float, from: Float, to: Float, modifier: Modifier, onDark: Boolean, onSet: (Int) -> Unit) {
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
internal fun Mini(text: String, dark: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(p(10))).background(if (dark) Color(0x33FFFFFF) else Color(0x26000000)).clickable(onClick = onClick)
        .padding(horizontal = p(14), vertical = p(7)), contentAlignment = Alignment.Center) {
        Line(text, 22, if (dark) TEXT else INK, weight = FontWeight.Medium)
    }
}

/** One thing of the room: its name, how it is, and what a finger can do to it. A tap switches it; what has nothing to
 *  switch (a thermostat, a blind, a choice) opens whole instead, as does the corner of a tile that has [more] to it. */
@Composable
private fun Tile(model: WallModel, it: JSONObject, room: String, width: Int, height: Int, more: Boolean, onOpen: () -> Unit) {
    val big = height >= 220   // room for a larger hand: the name on two lines, the state larger
    val id = it.optString("id")
    val domain = it.optString("domain")
    val isOn = it.has("on") && !it.isNull("on") && it.optBoolean("on")
    val gone = it.optString("state") in GONE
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
    val fan = it.optJSONObject("fan")
    val opens = domain in OPENS
    Column(
        Modifier.width(p(width)).height(p(height)).clip(RoundedCornerShape(p(if (big) 22 else 18))).background(if (lit) TILE_ON else TILE)
            .clickable(enabled = (may && !opens) || (more && !gone)) {
                if (!may || opens) onOpen()
                else {
                    model.thingAct(id, "toggle")
                    if (domain in RUN_ONCE) model.toast.value = name
                }
            }.padding(horizontal = p(if (big) 20 else 16), vertical = p(if (big) 16 else 12)),
    ) {
        Row(verticalAlignment = if (big) Alignment.Top else Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
            Icon(iconOf(domain, it.str("class")), null, Modifier.size(p(if (big) 44 else 30)), tint = if (lit) INK else if (isOn) SUNNY else DIM)
            // a tile with nothing to set under its name has room for a name of two lines ("Air quality monitor carbon dioxide")
            val set = may && ((domain == "light" && light?.optBoolean("dims") == true) || climate != null || cover != null || fan?.optBoolean("canSpeed") == true)
            if (!big) Text(name, Modifier.weight(1f), color = if (gone) DIM else main, fontSize = f(24), lineHeight = f(28), fontWeight = FontWeight.SemiBold,
                maxLines = if (set) 1 else 2, overflow = TextOverflow.Ellipsis)
            else Box(Modifier.weight(1f))
            // the whole of it: its modes, its settings, what else its device has
            if (more && !gone) Icon(Icons.Filled.Tune, "All of it", Modifier.size(p(if (big) 48 else 40)).clip(CircleShape).clickable(onClick = onOpen).padding(p(5)),
                tint = if (lit) INK else DIM)
        }
        // a tall tile has its name under its icon, whole
        if (big) Text(name, Modifier.padding(top = p(10)), color = if (gone) DIM else main, fontSize = f(28), lineHeight = f(33), fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Line(it.str("text"), if (big) 25 else 22, second, Modifier.padding(top = p(4)))
        Box(Modifier.weight(1f))
        when {
            !may -> {}
            domain == "light" && light?.optBoolean("dims") == true ->
                Slide((light?.dbl("brightness") ?: 0.0).toFloat(), 0f, 100f, Modifier.fillMaxWidth().height(p(44)), onDark = !lit) { v ->
                    if (v < 1) model.thingAct(id, "off") else model.thingSet(id, JSONObject().put("brightness", v.coerceIn(1, 100)))
                }
            fan?.optBoolean("canSpeed") == true ->
                Slide(if (isOn) (fan.dbl("speed") ?: 0.0).toFloat() else 0f, 0f, 100f, Modifier.fillMaxWidth().height(p(44)), onDark = !lit) { v ->
                    model.thingSet(id, JSONObject().put("speed", v.coerceIn(0, 100)))
                }
            climate != null -> climate.dbl("target")?.let { target ->
                Stepped(target, climate.dbl("step") ?: 0.5, climate.dbl("min") ?: 7.0, climate.dbl("max") ?: 35.0,
                    { t -> "%.1f°".format(t).replace(".0°", "°") }, compact = true) { t -> model.thingSet(id, JSONObject().put("temperature", t)) }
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
private fun PlayerCard(model: WallModel, it: JSONObject, room: String, modifier: Modifier, onOpen: () -> Unit) {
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(p(40)))
            Line(short(it.str("name"), room).uppercase(), 18, DIM, Modifier.weight(1f), weight = FontWeight.Bold, align = TextAlign.Center)
            // its source, its sound, shuffle and repeat
            Icon(Icons.Filled.Tune, "All of it", Modifier.size(p(40)).clip(CircleShape).clickable(onClick = onOpen).padding(p(5)), tint = DIM)
        }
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

// ------------------------------------------------------------------ choosing the room, changing what it shows

/** An entity in the room as the admin's picker has it: how the room has it (tap, show, hide), and whether a tap could
 *  switch it at all. */
private data class Pick(val id: String, val name: String, val text: String, val how: String, val taps: Boolean, val aside: Boolean)

/** The tablet's room: one of Home Assistant's own areas, with what Home Assistant has in it. There is no list of rooms
 *  to keep here: a room made, renamed or filled in Home Assistant is the same room on the wall. An admin picking a
 *  room for a tablet is what lets the tablets switch in it. */
@Composable
fun RoomPanel(model: WallModel, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val current by model.roomId.collectAsStateWithLifecycle()
    var rooms by remember { mutableStateOf<List<JSONObject>?>(null) }
    var canEdit by remember { mutableStateOf(false) }
    var why by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<String?>(null) }   // a room's id, null: the list
    var gate by remember { mutableStateOf<(() -> Unit)?>(null) }
    var asked by remember { mutableIntStateOf(0) }

    /** What says what a tap may switch asks for the PIN first, when one is set. */
    fun guarded(what: () -> Unit) {
        if (Prefs.pin.isEmpty()) what() else gate = what
    }
    LaunchedEffect(asked) {
        val r = model.ask("/api/ha/rooms")
        val o = if (r.status == 200) r.json() else null
        when {
            o == null -> why = if (r.status == 404 || r.status == 405) "The start page needs its update first." else r.why.ifEmpty { "No answer" }
            !o.optBoolean("enabled") -> why = "Home Assistant is not set up on the start page (Settings › Home Assistant)."
            else -> {
                why = ""
                // the rooms with something to show first; an empty area of Home Assistant is no use on a wall
                // this tablet's room first (it is the one to change), then the others as Home Assistant names them
                rooms = o.optJSONArray("rooms").objects().filter { it.optInt("count") > 0 || it.optString("id") == current }
                    .sortedBy { it.optString("id") != current }
                canEdit = o.optBoolean("canEdit")
            }
        }
    }
    /** This tablet shows the room; an admin's choice also puts the room on the displays, so that a tap switches in it. */
    fun show(r: JSONObject) {
        val id = r.optString("id")
        if (r.optBoolean("on") || !canEdit) {
            model.useRoom(id)
            onClose()
        } else guarded {
            scope.launch {
                val put = model.saveRoom(id, JSONObject())
                if (put.ok) {
                    model.useRoom(id)
                    onClose()
                } else why = put.why.ifEmpty { "The room could not be put on this tablet" }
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
            else if (list == null) Line("Asking Home Assistant…", 24, DIM)
            else if (list.isEmpty()) {
                Text("Home Assistant has no areas with anything in them yet. Make the rooms there (Settings › Areas) and give its devices one: they show up here by themselves.",
                    color = DIM, fontSize = f(24), lineHeight = f(32))
            } else {
                Text("The rooms are Home Assistant's own areas, with what it has in each.", color = DIM, fontSize = f(22))
            }
            list.orEmpty().forEach { r ->
                val id = r.optString("id")
                val n = r.optInt("count")
                val note = (if (n == 1) "1 thing" else "$n things") + if (!r.optBoolean("on") && !canEdit) "  ·  shown only: an admin has not put it on a display" else ""
                SetRow(r.str("name"), note) {
                    Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                        Btn(if (id == current) "Shown here" else "Show here", on = id == current) { show(r) }
                        if (canEdit && r.optBoolean("on")) Btn("Choose what it shows") { guarded { editing = id } }
                    }
                }
            }
            if (current.isNotEmpty()) Btn("No room on this tablet") { model.useRoom("") }
        }
    }
    PinGate(gate) { gate = null }
}

/** What the room shows of its area and what a tap switches there, for an admin to change: the room does well by
 *  itself (Home Assistant's diagnostic and configuration entities are left out, a lock is only shown), and this is
 *  for the rest. */
@Composable
private fun RoomEditor(model: WallModel, id: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var picks by remember { mutableStateOf<List<Pick>>(emptyList()) }
    var ready by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var sure by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val r = model.ask("/api/ha/rooms/${enc(id)}?edit=1")
        val o = if (r.status == 200) r.json() else null
        if (o != null && !o.has("error") && o.optBoolean("enabled", true)) {
            name = o.str("name")
            picks = o.optJSONArray("items").objects().map { Pick(it.optString("id"), it.str("name"), it.str("text"), it.optString("how"), it.optBoolean("taps"), it.optBoolean("aside")) }
            ready = true
        } else {
            // without the room as it is, saving would undo what was chosen: nothing is saved from here
            status = o?.str("error").orEmpty().ifEmpty { r.why.ifEmpty { "The room could not be read" } }
        }
    }

    fun save() {
        if (!ready) return
        status = "Saving…"
        val said = JSONObject()
        picks.forEach { said.put(it.id, it.how) }
        scope.launch {
            val r = model.saveRoom(id, JSONObject().put("entities", said))
            if (r.ok) {
                if (id == model.roomId.value) model.loadRoom()
                onBack()
            } else {
                status = r.why.ifEmpty { "It was not saved" }
            }
        }
    }
    fun set(pk: Pick, how: String) {
        picks = picks.map { if (it.id == pk.id) it.copy(how = how) else it }
    }

    Panel(name.ifEmpty { "The room" }, onBack, width = 1100) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(12))) {
            Text("What Home Assistant has in this room. To add or move a device, give it this area in Home Assistant.", Modifier.weight(1f),
                color = DIM, fontSize = f(22), lineHeight = f(28))
            Btn("Save", on = ready) { save() }
            Btn(if (sure) "Really take it off" else "Off the displays", color = if (sure) Color(0xFF7A2A22) else null) {
                if (!sure) sure = true
                else scope.launch {
                    val r = model.deleteRoom(id)
                    if (r.ok) {
                        if (id == model.roomId.value) model.useRoom("")
                        onBack()
                    } else status = r.why.ifEmpty { "It was not taken off" }
                }
            }
        }
        if (status.isNotEmpty()) Line(status, 22, if (status == "Saving…") DIM else RED)
        if (!ready && status.isEmpty()) Line("Asking Home Assistant…", 24, DIM)
        // the room's own tiles; then what is shown with its device (its settings, its upkeep); then what is left out
        for (place in 0..2) {
            val shown = place < 2
            val part = picks.filter { if (shown) it.how != "hide" && it.aside == (place == 1) else it.how == "hide" }
            if (part.isEmpty()) continue
            Head(when (place) { 0 -> "IN THIS ROOM"; 1 -> "WITH THEIR DEVICE"; else -> "LEFT OUT" })
            if (place == 1) Text("A device's own settings and upkeep (a child lock, a display, a filter). They are no tiles: they open with their device, " +
                "from the corner of its tile, and are only shown there until a tap is let in here.", color = DIM, fontSize = f(20), lineHeight = f(26))
            part.forEach { pk ->
                key(pk.id) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(8))) {
                        Column(Modifier.weight(1f)) {
                            Line(pk.name, 26, if (shown) TEXT else DIM)
                            Line(listOf(pk.id, pk.text).filter(String::isNotEmpty).joinToString("  ·  "), 18, DIM)
                        }
                        if (pk.taps) Btn("A tap switches it", on = pk.how == "tap") { set(pk, "tap") }
                        Btn("Only shown", on = pk.how == "show") { set(pk, "show") }
                        Btn("Left out", on = pk.how == "hide") { set(pk, "hide") }
                    }
                }
            }
        }
    }
}
