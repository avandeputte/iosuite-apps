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
import net.iothing.iowall.HomeChoice
import net.iothing.iowall.Prefs
import net.iothing.iowall.WallModel
import net.iothing.iowall.objects
import net.iothing.iowall.str
import org.json.JSONObject
import java.net.URLEncoder
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import kotlin.math.roundToInt

/* The tablet's Home view: the Home Assistant things chosen for it (the start page's /api/ha/display, iostart/homeassistant
 * in avandeputte/iosuite), each a tile to read and, where an admin let a tap in, to tap: a light with its brightness, the
 * thermostat, a blind, what plays. Every tablet has its own choice: rooms whole, which are Home Assistant's own areas
 * and go on following them, and single things from any other room or from none, so a tablet that hangs between two
 * rooms has things of both. */

private val RUN_ONCE = setOf("scene", "script", "button", "input_button", "automation")
private val LIT = setOf("light", "switch", "fan", "input_boolean", "humidifier", "media_player", "vacuum", "siren")

private val GONE = setOf("unavailable", "missing", "unknown")

private const val TILE_LOW = 156     // a tile's height in a full room
private const val TILE_HIGH = 310    // and in a room of a few things
private const val ROOM_HEAD = 48     // a room's name over its tiles, with the gap under it
private const val LIST_MOST = 120    // the things of one kind the picker lists at once
private val TILE = Color(0xB3141C28)
private val TILE_ON = Color(0xF0FFD36B)
internal val INK = Color(0xFF1B1B1B)

private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

internal fun JSONObject.dbl(k: String): Double? = (opt(k) as? Number)?.toDouble()

/** What plays among the tablet's things, if anything does: the player that plays, or one that is paused with something on it. */
fun playingIn(home: JSONObject?): JSONObject? {
    val players = home?.optJSONArray("items").objects().filter { it.optString("domain") == "media_player" }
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
    val home by model.home.collectAsStateWithLifecycle()
    val why by model.homeWhy.collectAsStateWithLifecycle()
    val h = home
    // what Home Assistant keeps aside on a device (its settings, its upkeep) is no tile: it is in its device's panel
    val tiles = h?.optJSONArray("items").objects().filter { !it.optBoolean("aside") }
    // a tablet with the things of one room is that room's
    val one = tiles.map { it.str("room") }.distinct().singleOrNull().orEmpty()
    ViewFrame(one.ifEmpty { "Home" }, now, actions = { if (tiles.isNotEmpty()) Tab("Choose", false) { open(Open.Home) } }) {
        when {
            h == null || !h.optBoolean("enabled", true) -> Message(why.ifEmpty { "Asking the start page…" })
            tiles.isEmpty() -> Column(Modifier.fillMaxSize().padding(bottom = p(60)), verticalArrangement = Arrangement.spacedBy(p(18), Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("What should this tablet show?", color = TEXT, fontSize = f(44), fontWeight = FontWeight.Light)
                Text("Choose whole rooms of Home Assistant, or single things from any of them: lights and switches, the thermostat, the blinds, " +
                    "what plays, the sensors.", Modifier.fillMaxWidth(0.62f), color = DIM, fontSize = f(26), lineHeight = f(34), textAlign = TextAlign.Center)
                if (why.isNotEmpty()) Line(why, 22, RED)
                Btn("Choose what it shows", on = true) { open(Open.Home) }
            }
            else -> HomeBody(model, h, tiles, why, open)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeBody(model: WallModel, h: JSONObject, tiles: List<JSONObject>, why: String, open: (Open) -> Unit) {
    val devices = h.optJSONArray("items").objects().groupingBy { it.optString("device") }.eachCount()
    val player = playingIn(h)
    // room by room, in the order they were chosen (the start page's); in a room, what does not answer goes last: it has
    // nothing to say and nothing to tap
    val rooms = tiles.filter { it.optString("id") != player?.optString("id") }.groupBy { it.optString("area") }.values
        .map { of -> of.sortedBy { it.optString("state") in GONE } }
    val named = rooms.size > 1   // things of one room need no name over them: the view has it
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(p(28))) {
        if (player != null) PlayerCard(model, player, player.str("room"), Modifier.width(p(380)).fillMaxHeight()) { open(Open.Thing(player.optString("id"))) }
        val scroll = rememberScrollState()
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            // four across, three beside what plays; a few things have their tiles as tall as the screen lets them be
            // (two rows fill it), and many have small ones and scroll
            val across = if (player != null) 3 else 4
            val width = if (player != null) 249 else 285
            val rows = rooms.sumOf { (it.size + across - 1) / across }
            // what is between the rows: the gaps in a room, the rooms' names, the gaps between the rooms
            val between = (rows - rooms.size) * 14 + (if (named) rooms.size * ROOM_HEAD else 0) + (rooms.size - 1).coerceAtLeast(0) * 12
            val room4 = maxHeight.value / LocalUnit.current - (if (why.isNotEmpty()) 40 else 0)
            val height = ((room4 - between) / rows.coerceAtLeast(1)).toInt().coerceIn(TILE_LOW, TILE_HIGH)
            Column(Modifier.fillMaxSize().then(if (scroll.canScrollForward) Modifier.fadeBottom(0.9f) else Modifier).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(p(12))) {
                if (why.isNotEmpty()) Line(why, 22, RED)
                rooms.forEach { of ->
                    val room = of.first().str("room")
                    if (named) Head(room.ifEmpty { "The house" }.uppercase())   // what is in no room is the house's
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(p(14)), verticalArrangement = Arrangement.spacedBy(p(14))) {
                        of.forEach {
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

/** One thing of the Home view: its name, how it is, and what a finger can do to it. A tap switches it; what has nothing to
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

/** The sleeve, the title, where the track is, and the buttons a player has: what plays among the tablet's things. */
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

/** On the wall itself, while one of the tablet's players plays: its sleeve, what it is, and a button to pause it. */
@Composable
fun PlayingStrip(model: WallModel, onOpen: () -> Unit) {
    val home by model.home.collectAsStateWithLifecycle()
    val it = playingIn(home)?.takeIf { p -> p.optString("state") == "playing" } ?: return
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

// ------------------------------------------------------------------ choosing what the tablet shows

/** A thing of a room as the picker has it: whether the room shows it by itself, whether Home Assistant keeps it aside
 *  on its device, whether a tap could switch it at all, and whether one does (the admin's word, else by its kind). */
private data class Pick(val id: String, val name: String, val text: String, val own: Boolean, val aside: Boolean, val canTap: Boolean, val tap: Boolean)

private fun things(n: Int): String = if (n == 1) "1 thing" else "$n things"

/** What this tablet's Home view shows: rooms whole, and single things from any room. The rooms are Home Assistant's
 *  own areas, with what it has in each: there is no list of rooms to keep here, and a room made, renamed or filled in
 *  Home Assistant is the same room on the wall. An admin choosing here is what lets the tablets switch what is chosen,
 *  so a PIN, when one is set, is asked first. */
@Composable
fun HomePanel(model: WallModel, onClose: () -> Unit) {
    val home by model.home.collectAsStateWithLifecycle()
    val choice by model.choice.collectAsStateWithLifecycle()
    val unsaved by model.choiceWhy.collectAsStateWithLifecycle()
    var rooms by remember { mutableStateOf<List<JSONObject>?>(null) }
    var canEdit by remember { mutableStateOf(false) }
    var why by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf<Pair<String, String>?>(null) }   // a room's id and its name; null: the list
    var sure by remember { mutableStateOf(false) }
    var passed by remember { mutableStateOf(Prefs.pin.isEmpty()) }
    var gate by remember { mutableStateOf<(() -> Unit)?>(if (Prefs.pin.isEmpty()) null else ({ passed = true })) }

    if (!passed) {
        if (gate == null) LaunchedEffect(Unit) { onClose() }   // the PIN was not given
        PinGate(gate) { gate = null }
        return
    }
    LaunchedEffect(Unit) {
        val r = model.ask("/api/ha/rooms")
        val o = if (r.status == 200) r.json() else null
        when {
            o == null -> why = if (r.status == 404 || r.status == 405) "The start page needs its update first." else r.why.ifEmpty { "No answer" }
            !o.optBoolean("enabled") -> why = "Home Assistant is not set up on the start page (Settings › Home Assistant)."
            else -> {
                // the rooms this tablet has things of first (they are the ones to change), then the others as Home
                // Assistant names them; an empty area of Home Assistant is no use on a wall
                val has = model.home.value?.optJSONArray("items").objects().map { it.optString("area") }.toSet() + model.choice.value.rooms
                rooms = o.optJSONArray("rooms").objects().filter { it.optInt("count") > 0 || it.optString("id") in has }.sortedBy { it.optString("id") !in has }
                canEdit = o.optBoolean("canEdit")
            }
        }
    }
    val pk = picking
    if (pk != null) {
        RoomThings(model, pk.first, pk.second, canEdit) { picking = null }
        return
    }
    Panel("What this tablet shows", onClose, width = 1000) {
        val list = rooms
        if (why.isNotEmpty()) Line(why, 24, RED)
        else if (list == null) Line("Asking Home Assistant…", 24, DIM)
        else if (list.isEmpty()) {
            Text("Home Assistant has no areas with anything in them yet. Make the rooms there (Settings › Areas) and give its devices one: they show up here by themselves.",
                color = DIM, fontSize = f(24), lineHeight = f(32))
        } else {
            Text("A whole room goes on following Home Assistant: what is added to it there shows up here by itself. Single things come from any room, " +
                "so a tablet between two rooms has things of both.", color = DIM, fontSize = f(22), lineHeight = f(28))
        }
        if (unsaved.isNotEmpty()) Line(unsaved, 22, RED)
        // how many things of each room are on the tablet now, once the start page has the choice as it is here
        val settled = HomeChoice.of(home) == choice
        val here = home?.optJSONArray("items").objects().filter { !it.optBoolean("aside") }.groupingBy { it.optString("area") }.eachCount()
        list.orEmpty().forEach { r ->
            val id = r.optString("id")
            val n = r.optInt("count")
            val whole = id in choice.rooms
            val shown = here[id] ?: 0
            val note = when {
                !settled -> if (whole) "The whole room" else things(n)
                whole && shown < n -> "The whole room, but ${n - shown} left out"
                whole && shown > n -> "The whole room, and ${shown - n} more"
                whole -> "The whole room: ${things(n)}"
                shown > 0 -> if (shown < n) "$shown of ${things(n)}" else things(shown)
                else -> things(n)
            }
            key(id) {
                SetRow(r.str("name"), note) {
                    Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                        Btn("Whole room", on = whole) { model.choose(choice.whole(id, !whole)) }
                        Btn("Single things", on = settled && !whole && shown > 0) { picking = id to r.str("name") }
                    }
                }
            }
        }
        val nowhere = here[HomeChoice.NO_ROOM] ?: 0
        if (list != null && canEdit) {
            SetRow("In no room", "Scenes, scripts, helpers and what else Home Assistant has in no area" + if (settled && nowhere > 0) ": ${things(nowhere)} here" else "") {
                Btn("Single things", on = settled && nowhere > 0) { picking = HomeChoice.NO_ROOM to "In no room" }
            }
        }
        if (!choice.isEmpty) Btn(if (sure) "Really take everything off" else "Nothing on this tablet", color = if (sure) Color(0xFF7A2A22) else null) {
            if (sure) model.choose(HomeChoice())
            sure = !sure
        }
    }
}

/** What a room has, to pick from for this tablet: the room whole, or its things one by one. An admin sees what the
 *  room leaves out by itself too (Home Assistant's diagnostic and configuration entities, the sensors that say nothing
 *  of a room), and says here what a tap switches: a light does by itself, a lock, a cover or a script on that word. */
@Composable
private fun RoomThings(model: WallModel, id: String, name: String, canEdit: Boolean, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val choice by model.choice.collectAsStateWithLifecycle()
    val unsaved by model.choiceWhy.collectAsStateWithLifecycle()
    var picks by remember { mutableStateOf<List<Pick>?>(null) }
    var status by remember { mutableStateOf("") }
    var every by remember { mutableStateOf(false) }   // what a room leaves out by itself is listed too
    var find by remember { mutableStateOf("") }
    val nowhere = id == HomeChoice.NO_ROOM

    LaunchedEffect(Unit) {
        val r = model.ask("/api/ha/rooms/${enc(id)}" + if (canEdit) "?edit=1" else "")
        val o = if (r.status == 200) r.json() else null
        if (o != null && !o.has("error") && o.optBoolean("enabled", true)) {
            picks = o.optJSONArray("items").objects().map {
                Pick(it.optString("id"), it.str("name"), it.str("text"), it.optBoolean("own"), it.optBoolean("aside"), it.optBoolean("canTap"), it.optBoolean("tap"))
            }
        } else status = o?.str("error").orEmpty().ifEmpty { r.why.ifEmpty { "The room could not be read" } }
    }

    /** The admin's word, shown at once and taken back when the start page does not keep it. */
    fun word(pk: Pick, on: Boolean) {
        picks = picks?.map { if (it.id == pk.id) it.copy(tap = on) else it }
        scope.launch {
            val r = model.tapWord(pk.id, on)
            status = if (r.ok) "" else r.why.ifEmpty { "It was not saved" }
            if (!r.ok) picks = picks?.map { if (it.id == pk.id) it.copy(tap = !on) else it }
        }
    }

    Panel(name, onBack, width = 1100) {
        val whole = id in choice.rooms
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(12))) {
            Text(if (nowhere) "What Home Assistant has in no room. Pick the things this tablet shows."
                else "The whole room, as Home Assistant has it now and later, or its things one by one. To move a device to this room, give it this area in Home Assistant.",
                Modifier.weight(1f), color = DIM, fontSize = f(22), lineHeight = f(28))
            if (!nowhere) Btn("Whole room", on = whole) { model.choose(choice.whole(id, !whole)) }
            Btn("Done", on = true) { onBack() }
        }
        listOf(status, unsaved).filter(String::isNotEmpty).forEach { Line(it, 22, RED) }
        val list = picks
        if (list == null && status.isEmpty()) Line("Asking Home Assistant…", 24, DIM)
        // a house has hundreds of things in no room: a name, or a part of one, finds among them
        if (list.orEmpty().size > LIST_MOST / 4) Field(find, { find = it }, "Find by name", Modifier.fillMaxWidth())
        val words = find.lowercase().split(' ').filter(String::isNotEmpty)
        val found = list.orEmpty().filter { pk -> words.all { w -> w in pk.name.lowercase() || w in pk.id } }
        // the room's own tiles; then what is shown with its device (its settings, its upkeep); then what a room leaves
        // out. Of what is in no room, what a tap runs is first too (a script, a button): that is what is picked there.
        fun first(pk: Pick) = pk.own || (nowhere && pk.canTap)
        for (place in 0..2) {
            val part = found.filter { when (place) { 0 -> first(it) && !it.aside; 1 -> first(it) && it.aside; else -> !first(it) } }
            if (part.isEmpty()) continue
            if (place == 2 && !every && words.isEmpty()) {
                Btn("And ${things(part.size)} " + if (nowhere) "of other kinds" else "the room leaves out by itself") { every = true }
                continue
            }
            Head(when (place) { 0 -> if (nowhere) "IN NO ROOM" else "IN THIS ROOM"; 1 -> "WITH THEIR DEVICE"; else -> if (nowhere) "OF OTHER KINDS" else "LEFT OUT BY THE ROOM ITSELF" })
            if (place == 1) Text("A device's own settings and upkeep (a child lock, a display, a filter). They are no tiles: they open with their device, " +
                "from the corner of its tile, and are only shown there until a tap is let in here.", color = DIM, fontSize = f(20), lineHeight = f(26))
            if (part.size > LIST_MOST) Line("The first $LIST_MOST of ${part.size}. A name above finds the others.", 20, DIM)
            part.take(LIST_MOST).forEach { pk ->
                val on = if (pk.aside) choice.comes(pk.id, pk.own) else choice.shows(pk.id, id, pk.own)
                key(pk.id) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(8))) {
                        Column(Modifier.weight(1f)) {
                            Line(pk.name, 26, if (on) TEXT else DIM)
                            Line(listOf(pk.id, pk.text).filter(String::isNotEmpty).joinToString("  ·  "), 18, DIM)
                        }
                        if (canEdit && pk.canTap) Btn("A tap switches it", on = pk.tap) { word(pk, !pk.tap) }
                        if (pk.aside) Btn("With its device", on = on) { model.choose(choice.come(pk.id, pk.own, !on)) }
                        else Btn("On this tablet", on = on) { model.choose(choice.show(pk.id, id, pk.own, !on)) }
                    }
                }
            }
        }
    }
}
