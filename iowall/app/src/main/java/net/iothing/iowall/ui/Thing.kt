package net.iothing.iowall.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import net.iothing.iowall.WallModel
import net.iothing.iowall.objects
import net.iothing.iowall.str
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/* One thing of the Home view, whole: what a tile has no room for. A thermostat's temperature or its range, its mode, fan,
 * preset, swing and humidity; an air purifier's speed, its modes, its swing; a light's white and color; a blind's
 * position and tilt; a player's source and sound; a vacuum; a select, a number. And beside it what else its device
 * has in Home Assistant: the purifier's child lock and display, what is left of its filter. Each control is there
 * because the entity itself offers it (the start page says so, and checks again what it is asked to set). */

private val TOGGLES = setOf("light", "switch", "fan", "input_boolean", "humidifier", "siren", "automation")
private val RUNS = setOf("scene", "script", "button", "input_button")
private val RICH = setOf("climate", "cover", "fan", "humidifier", "vacuum", "media_player", "select", "input_select", "number", "input_number",
    "water_heater")

/** A tap on these does not switch them: there is nothing to switch, only something to choose. */
internal val OPENS = setOf("climate", "cover", "select", "input_select", "number", "input_number", "water_heater")

/** Whether the thing has more to it than its tile shows. */
internal fun hasMore(it: JSONObject): Boolean {
    val light = it.optJSONObject("light")
    return it.optString("domain") in RICH ||
        (light != null && (light.optBoolean("canKelvin") || light.optBoolean("canColor") || light.strings("effects").isNotEmpty()))
}

private fun JSONObject.strings(k: String): List<String> = optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()

/** "heat_cool" as people read it. */
internal fun word(m: String): String = when (m) {
    "heat_cool" -> "Heat · cool"
    "fan_only" -> "Fan only"
    "not_home" -> "Away"
    else -> m.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

private fun degrees(v: Double): String = "%.1f°".format(v).replace(".0°", "°")

private fun plain(v: Double): String = if (v == Math.rint(v)) v.toLong().toString() else "%.2f".format(v).trimEnd('0').trimEnd('.')

/** − value +. A few taps in a row are one change: it is sent when the finger rests, and the value tapped to stays
 *  until the house has caught up. */
@Composable
internal fun Stepped(value: Double, step: Double, min: Double, max: Double, text: (Double) -> String, compact: Boolean = false, onSet: (Double) -> Unit) {
    var mine by remember { mutableStateOf<Double?>(null) }
    var taps by remember { mutableIntStateOf(0) }
    LaunchedEffect(taps) {
        val v = mine ?: return@LaunchedEffect
        delay(600)
        onSet(v)
        delay(5000)
        mine = null
    }
    fun by(d: Double) {
        mine = ((mine ?: value) + d).coerceIn(min, max)
        taps++
    }
    if (compact) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
            Mini("−", true) { by(-step) }
            Line(text(mine ?: value), 26, modifier = Modifier.weight(1f), align = TextAlign.Center)
            Mini("+", true) { by(step) }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(14))) {
            Btn("−") { by(-step) }
            Line(text(mine ?: value), 44, modifier = Modifier.width(p(170)), weight = FontWeight.Light, align = TextAlign.Center)
            Btn("+") { by(step) }
        }
    }
}

/** A row of the panel: what it sets, and what sets it. */
@Composable
private fun Part(name: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = p(4)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(16))) {
        Line(name, 24, DIM, Modifier.width(p(190)))
        Box(Modifier.weight(1f)) { content() }
    }
}

/** One of a few: the entity's own modes, by their own names. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(options: List<String>, now: String, said: (String) -> String = ::word, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(p(8)), verticalArrangement = Arrangement.spacedBy(p(8))) {
        options.forEach { o -> Btn(said(o), on = o == now) { onPick(o) } }
    }
}

/** A slider with what it stands at beside it. */
@Composable
private fun Slid(value: Double?, from: Double, to: Double, text: (Int) -> String, onSet: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(14))) {
        Slide((value ?: from).toFloat(), from.toFloat(), to.toFloat(), Modifier.weight(1f).height(p(52)), onDark = true, onSet = onSet)
        Line(if (value == null) "–" else text(value.roundToInt()), 24, modifier = Modifier.width(p(110)), align = TextAlign.End)
    }
}

private val SWATCHES = listOf(Triple(255, 255, 255), Triple(255, 197, 143), Triple(255, 59, 48), Triple(255, 149, 0), Triple(255, 214, 10),
    Triple(52, 199, 89), Triple(0, 199, 190), Triple(10, 132, 255), Triple(94, 92, 230), Triple(175, 82, 222), Triple(255, 55, 95))

@Composable
fun ThingPanel(model: WallModel, id: String, onClose: () -> Unit) {
    val home by model.home.collectAsStateWithLifecycle()
    val items = home?.optJSONArray("items").objects()
    val it = items.firstOrNull { x -> x.optString("id") == id }
    if (it == null) {   // it is no longer among the tablet's things
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val name = short(it.str("name"), it.str("room"))
    val device = it.optString("device")
    val with = if (device.isEmpty()) emptyList() else items.filter { x -> x.optString("device") == device && x.optString("id") != id }
    Panel(name, onClose, width = 1000) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(14))) {
            Icon(iconOf(it.optString("domain"), it.str("class")), null, Modifier.size(p(40)), tint = DIM)
            Line(it.str("text"), 30, modifier = Modifier.weight(1f))
        }
        val gone = it.optString("state") in setOf("unavailable", "missing")
        if (gone) Line("It does not answer Home Assistant right now.", 24, DIM)
        else if (!it.optBoolean("control")) {
            Readings(it)
            val domain = it.optString("domain")
            // of what could be set, and is not from this wall: why
            if (domain in TOGGLES || domain in RUNS || domain in RICH || domain == "lock") {
                Text("Only shown on this wall. An admin lets a tap in under Home › Choose, with the things of its room.", color = DIM, fontSize = f(22), lineHeight = f(28))
            }
        } else Controls(model, it)
        if (with.isNotEmpty()) {
            Head("ALSO OF THIS DEVICE")
            with.forEach { x -> key(x.optString("id")) { Also(model, x, it.str("name")) } }
        }
    }
}

/** What a thing says of itself when nothing of it is set from here. */
@Composable
private fun Readings(it: JSONObject) {
    val said = ArrayList<String>()
    it.optJSONObject("climate")?.let { c ->
        c.dbl("current")?.let { v -> said += "Now ${degrees(v)}" }
        c.dbl("target")?.let { v -> said += "Set to ${degrees(v)}" }
        c.dbl("humidity")?.let { v -> said += "Humidity ${v.roundToInt()}%" }
        if (c.str("preset").isNotEmpty()) said += word(c.str("preset"))
    }
    it.optJSONObject("fan")?.let { f ->
        f.dbl("speed")?.let { v -> said += "Speed ${v.roundToInt()}%" }
        if (f.str("preset").isNotEmpty()) said += word(f.str("preset"))
    }
    it.optJSONObject("humidifier")?.let { h ->
        h.dbl("current")?.let { v -> said += "Now ${v.roundToInt()}%" }
        h.dbl("target")?.let { v -> said += "Set to ${v.roundToInt()}%" }
    }
    it.optJSONObject("cover")?.dbl("position")?.let { v -> said += "${v.roundToInt()}% open" }
    if (said.isNotEmpty()) Line(said.joinToString("  ·  "), 26)
}

@Composable
private fun ColumnScope.Controls(model: WallModel, it: JSONObject) {
    val id = it.optString("id")
    val domain = it.optString("domain")
    val isOn = it.has("on") && !it.isNull("on") && it.optBoolean("on")
    fun set(k: String, v: Any) = model.thingSet(id, JSONObject().put(k, v))

    when (domain) {
        in TOGGLES -> Part("Power") {
            Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                Btn("On", on = isOn) { model.thingAct(id, "on") }
                Btn("Off", on = !isOn) { model.thingAct(id, "off") }
            }
        }
        in RUNS -> Btn(if (domain == "scene" || domain == "script") "Run it" else "Press it", on = true) {
            model.thingAct(id, "toggle")
            model.toast.value = it.str("name")
        }
        "lock" -> Part("The lock") {
            Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                Btn("Lock", on = !isOn) { model.thingAct(id, "on") }
                Btn("Unlock", on = isOn) { model.thingAct(id, "off") }
            }
        }
    }

    it.optJSONObject("climate")?.let { c ->
        val step = c.dbl("step") ?: 0.5
        val min = c.dbl("min") ?: 7.0
        val max = c.dbl("max") ?: 35.0
        val now = listOfNotNull(c.dbl("current")?.let { v -> "Now ${degrees(v)}" }, c.str("action").takeIf(String::isNotEmpty)?.let(::word),
            c.dbl("humidity")?.let { v -> "humidity ${v.roundToInt()}%" })
        if (now.isNotEmpty()) Line(now.joinToString("  ·  "), 26, DIM)
        val target = c.dbl("target")
        val low = c.dbl("low")
        val high = c.dbl("high")
        if (target != null) Part("Set to") { Stepped(target, step, min, max, ::degrees) { v -> set("temperature", v) } }
        if (low != null && high != null) {
            // a range is set whole: one end moved, the other said again
            Part("Heat to") { Stepped(low, step, min, high, ::degrees) { v -> model.thingSet(id, JSONObject().put("low", v).put("high", high)) } }
            Part("Cool to") { Stepped(high, step, low, max, ::degrees) { v -> model.thingSet(id, JSONObject().put("low", low).put("high", v)) } }
        }
        c.strings("modes").takeIf { m -> m.isNotEmpty() }?.let { m -> Part("Mode") { Chips(m, c.str("mode")) { v -> set("mode", v) } } }
        c.strings("presets").takeIf { m -> m.isNotEmpty() }?.let { m -> Part("Preset") { Chips(m, c.str("preset")) { v -> set("preset", v) } } }
        c.strings("fans").takeIf { m -> m.isNotEmpty() }?.let { m -> Part("Fan") { Chips(m, c.str("fan")) { v -> set("fan", v) } } }
        c.strings("swings").takeIf { m -> m.isNotEmpty() }?.let { m -> Part("Swing") { Chips(m, c.str("swing")) { v -> set("swing", v) } } }
        if (c.optBoolean("canHumidity")) Part("Humidity") {
            Slid(c.dbl("targetHumidity"), c.dbl("minHumidity") ?: 30.0, c.dbl("maxHumidity") ?: 99.0, { v -> "$v%" }) { v -> set("humidity", v) }
        }
    }

    it.optJSONObject("fan")?.let { f ->
        val step = f.dbl("step") ?: 1.0
        val speed = f.dbl("speed")
        if (f.optBoolean("canSpeed")) Part("Speed") {
            val speeds = (100 / step).roundToInt()
            if (speeds in 2..6) {
                // a fan of a few speeds: each its own button
                val at = if (isOn && speed != null) (speed / step).roundToInt() else 0
                Chips((1..speeds).map(Int::toString), at.toString(), { s -> s }) { s -> set("speed", (s.toInt() * step).roundToInt().coerceIn(1, 100)) }
            } else Slid(if (isOn) speed else 0.0, 0.0, 100.0, { v -> "$v%" }) { v -> set("speed", v.coerceIn(0, 100)) }
        }
        f.strings("presets").takeIf { m -> m.isNotEmpty() }?.let { m -> Part("Mode") { Chips(m, f.str("preset")) { v -> set("preset", v) } } }
        if (f.optBoolean("canOscillate")) Part("Swing") {
            val on = f.optBoolean("oscillating")
            Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                Btn("On", on = on) { set("oscillating", true) }
                Btn("Off", on = !on) { set("oscillating", false) }
            }
        }
        if (f.optBoolean("canDirection")) Part("Turns") { Chips(listOf("forward", "reverse"), f.str("direction")) { v -> set("direction", v) } }
    }

    it.optJSONObject("humidifier")?.let { h ->
        h.dbl("current")?.let { v -> Line("Now ${v.roundToInt()}%" + h.str("action").takeIf(String::isNotEmpty)?.let { a -> "  ·  ${word(a)}" }.orEmpty(), 26, DIM) }
        Part("Humidity") { Slid(h.dbl("target"), h.dbl("min") ?: 0.0, h.dbl("max") ?: 100.0, { v -> "$v%" }) { v -> set("humidity", v) } }
        h.strings("modes").takeIf { m -> m.isNotEmpty() }?.let { m -> Part("Mode") { Chips(m, h.str("mode")) { v -> set("mode", v) } } }
    }

    it.optJSONObject("light")?.let { l ->
        if (l.optBoolean("dims")) Part("Brightness") {
            Slid(l.dbl("brightness") ?: 0.0, 0.0, 100.0, { v -> "$v%" }) { v -> if (v < 1) model.thingAct(id, "off") else set("brightness", v.coerceIn(1, 100)) }
        }
        if (l.optBoolean("canKelvin")) Part("White") {
            val min = l.dbl("minKelvin") ?: 2000.0
            val max = l.dbl("maxKelvin") ?: 6500.0
            Slid(l.dbl("kelvin")?.coerceIn(min, max), min, max, { v -> if (v < 3300) "Warm" else if (v < 5000) "Neutral" else "Cold" }) { v -> set("kelvin", v) }
        }
        if (l.optBoolean("canColor")) Part("Color") {
            val now = l.optJSONArray("color")?.let { a -> Triple(a.optInt(0), a.optInt(1), a.optInt(2)) }
            Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                SWATCHES.forEach { c ->
                    val near = now != null && abs(now.first - c.first) + abs(now.second - c.second) + abs(now.third - c.third) < 40
                    Box(Modifier.size(p(54)).clip(CircleShape).background(Color(c.first, c.second, c.third))
                        .border(p(if (near) 5 else 1), if (near) ACCENT else Color(0x66FFFFFF), CircleShape)
                        .clickable { set("color", org.json.JSONArray().put(c.first).put(c.second).put(c.third)) })
                }
            }
        }
        l.strings("effects").takeIf { m -> m.isNotEmpty() }?.let { m -> Part("Effect") { Chips(m.take(16), l.str("effect")) { v -> set("effect", v) } } }
    }

    it.optJSONObject("cover")?.let { c ->
        Part("The cover") {
            Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                if (c.optBoolean("canOpen")) Btn("Open") { set("action", "open") }
                if (c.optBoolean("canStop")) Btn("Stop") { set("action", "stop") }
                if (c.optBoolean("canClose")) Btn("Close") { set("action", "close") }
            }
        }
        if (c.optBoolean("canPosition")) Part("Open by") { Slid(c.dbl("position"), 0.0, 100.0, { v -> "$v%" }) { v -> set("position", v.coerceIn(0, 100)) } }
        if (c.optBoolean("canTilt")) Part("Tilt") { Slid(c.dbl("tilt"), 0.0, 100.0, { v -> "$v%" }) { v -> set("tilt", v.coerceIn(0, 100)) } }
    }

    it.optJSONObject("vacuum")?.let { v ->
        Part("The vacuum") {
            Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                for ((can, action, says) in listOf(Triple("canStart", "start", "Start"), Triple("canPause", "pause", "Pause"), Triple("canStop", "stop", "Stop"),
                    Triple("canDock", "dock", "To its dock"), Triple("canSpot", "spot", "This spot"), Triple("canLocate", "locate", "Find it"))) {
                    if (v.optBoolean(can)) Btn(says) { set("action", action) }
                }
            }
        }
        v.strings("fans").takeIf { m -> m.isNotEmpty() }?.let { m -> Part("Suction") { Chips(m, v.str("fan")) { s -> set("fan", s) } } }
        it.dbl("battery")?.let { b -> Line("Battery ${b.roundToInt()}%", 24, DIM) }
    }

    it.optJSONObject("media")?.let { m ->
        val playing = it.optString("state") == "playing"
        Part("The player") {
            Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                if (m.optBoolean("canPrevious")) Btn("Previous") { set("action", "previous") }
                if (playing && m.optBoolean("canPause")) Btn("Pause", on = true) { set("action", "pause") }
                if (!playing && m.optBoolean("canPlay")) Btn("Play", on = true) { set("action", "play") }
                if (m.optBoolean("canStop")) Btn("Stop") { set("action", "stop") }
                if (m.optBoolean("canNext")) Btn("Next") { set("action", "next") }
                if (m.optBoolean("canOn") && !isOn) Btn("Turn on") { set("action", "on") }
                if (m.optBoolean("canOff") && isOn) Btn("Turn off") { set("action", "off") }
            }
        }
        if (m.optBoolean("canVolume") && m.dbl("volume") != null) Part("Volume") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
                Box(Modifier.weight(1f)) { Slid(m.dbl("volume"), 0.0, 100.0, { v -> "$v%" }) { v -> set("volume", v.coerceIn(0, 100)) } }
                if (m.optBoolean("canMute")) Btn(if (m.optBoolean("muted")) "Muted" else "Mute", on = m.optBoolean("muted")) { set("muted", !m.optBoolean("muted")) }
            }
        }
        m.strings("sources").takeIf { s -> s.isNotEmpty() }?.let { s -> Part("Source") { Chips(s.take(24), m.str("source"), { x -> x }) { v -> set("source", v) } } }
        m.strings("sounds").takeIf { s -> s.isNotEmpty() }?.let { s -> Part("Sound") { Chips(s.take(16), m.str("sound"), { x -> x }) { v -> set("sound", v) } } }
        if (m.optBoolean("canShuffle") || m.optBoolean("canRepeat")) Part("Order") {
            Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                if (m.optBoolean("canShuffle")) Btn("Shuffle", on = m.optBoolean("shuffle")) { set("shuffle", !m.optBoolean("shuffle")) }
                if (m.optBoolean("canRepeat")) {
                    val r = m.str("repeat").ifEmpty { "off" }
                    Btn(when (r) { "all" -> "Repeat all"; "one" -> "Repeat one"; else -> "Repeat" }, on = r != "off") {
                        set("repeat", when (r) { "off" -> "all"; "all" -> "one"; else -> "off" })
                    }
                }
            }
        }
    }

    it.optJSONObject("select")?.let { s -> Chips(s.strings("options"), s.str("option")) { v -> set("option", v) } }

    it.optJSONObject("number")?.let { n -> Numbered(n) { v -> set("value", v) } }

    it.optJSONObject("heater")?.let { h ->
        h.dbl("current")?.let { v -> Line("Now ${degrees(v)}", 26, DIM) }
        h.dbl("target")?.let { t -> Part("Set to") { Stepped(t, h.dbl("step") ?: 1.0, h.dbl("min") ?: 30.0, h.dbl("max") ?: 65.0, ::degrees) { v -> set("temperature", v) } } }
        h.strings("modes").takeIf { m -> m.isNotEmpty() }?.let { m -> Part("Mode") { Chips(m, h.str("mode")) { v -> set("mode", v) } } }
    }
}

/** A number of Home Assistant: − value +, by its own step and between its own ends. */
@Composable
private fun Numbered(n: JSONObject, compact: Boolean = false, onSet: (Double) -> Unit) {
    val min = n.dbl("min") ?: 0.0
    val max = n.dbl("max") ?: 100.0
    val unit = n.str("unit")
    Stepped(n.dbl("value") ?: min, n.dbl("step") ?: 1.0, min, max, { v -> plain(v) + if (unit.isEmpty()) "" else if (unit == "%") "%" else " $unit" }, compact, onSet)
}

/** Something else of the same device: a reading, or a setting of it with what sets it. */
@Composable
private fun Also(model: WallModel, x: JSONObject, of: String) {
    val id = x.optString("id")
    val domain = x.optString("domain")
    val may = x.optBoolean("control") && x.optString("state") !in setOf("unavailable", "missing")
    val isOn = x.has("on") && !x.isNull("on") && x.optBoolean("on")
    val select = x.optJSONObject("select")
    val number = x.optJSONObject("number")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(p(14))).background(Color(0xFF151D29)).padding(horizontal = p(16), vertical = p(10)),
        verticalArrangement = Arrangement.spacedBy(p(8))) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(12))) {
            Icon(iconOf(domain, x.str("class")), null, Modifier.size(p(28)), tint = DIM)
            Line(short(x.str("name"), of), 26, modifier = Modifier.weight(1f))
            when {
                may && domain in TOGGLES -> Btn(if (isOn) "On" else "Off", on = isOn) { model.thingAct(id, "toggle") }
                may && domain in RUNS -> Btn("Press") { model.thingAct(id, "toggle"); model.toast.value = x.str("name") }
                may && number != null -> Box(Modifier.width(p(300))) { Numbered(number, compact = true) { v -> model.thingSet(id, JSONObject().put("value", v)) } }
                may && select != null -> {}
                else -> Line(x.str("text"), 26, DIM)
            }
        }
        if (may && select != null) Chips(select.strings("options"), select.str("option")) { v -> model.thingSet(id, JSONObject().put("option", v)) }
    }
}
