package net.iothing.iowall.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.iothing.iowall.Alarms
import net.iothing.iowall.BuildConfig
import net.iothing.iowall.Feed
import net.iothing.iowall.Kiosk
import net.iothing.iowall.MainActivity
import net.iothing.iowall.Music
import net.iothing.iowall.Prefs
import net.iothing.iowall.Updater
import net.iothing.iowall.VIEW_KINDS
import net.iothing.iowall.Voice
import net.iothing.iowall.WallAlarm
import net.iothing.iowall.WallEvent
import net.iothing.iowall.WallModel
import net.iothing.iowall.objects
import net.iothing.iowall.str
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/* The panels that open over the wall, as the firmware's ui_panels.c: an event's details, adding a task or an event,
 * the timers, the alarms, Settings. */

// ------------------------------------------------------------------ an event

@Composable
private fun Detail(name: String, text: String) {
    if (text.isEmpty()) return
    Column {
        Line(name, 22, DIM)
        Text(text, color = TEXT, fontSize = f(28), lineHeight = f(36))
    }
}

@Composable
fun EventPanel(ev: WallEvent, onClose: () -> Unit) {
    Panel(ev.title, onClose) {
        val whenText = if (ev.allDay) {
            // the calendar's end of an all-day event is the day after its last one
            val last = runCatching { LocalDate.parse(ev.endDay).minusDays(1) }.getOrNull()
            val to = if (last != null && last.toString() > ev.day) " to ${dayHead(last.toString())}" else ""
            "${dayHead(ev.day)}$to · all day"
        } else {
            val day = java.time.Instant.ofEpochSecond(ev.start).atZone(zone()).toLocalDate().toString()
            "${dayHead(day)} · ${timeText(ev.start)}" + if (ev.end > ev.start) " to ${timeText(ev.end)}" else ""
        }
        Line(whenText, 30, SUNNY)
        if (ev.who.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                ev.who.forEach { w ->
                    Row(Modifier.clip(RoundedCornerShape(50)).background(CARD2).padding(horizontal = p(16), vertical = p(8)),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
                        Box(Modifier.size(p(16)).clip(CircleShape).background(w.color?.let { Color(it) } ?: ACCENT))
                        Line(w.name, 26)
                    }
                }
            }
        }
        Detail("With", ev.people)
        Detail("Where", ev.location.ifEmpty { ev.place })
        Detail("Notes", ev.notes)
        val foot = listOf(ev.calendar, if (ev.recurring) "Repeats" else "").filter(String::isNotEmpty).joinToString("  ·  ")
        if (foot.isNotEmpty()) Line(foot, 22, DIM)
    }
}

// ------------------------------------------------------------------ adding a task or an event

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddPanel(model: WallModel, feed: Feed?, on: LocalDate?, asEvent: Boolean?, onClose: () -> Unit) {
    val canTask = feed?.can?.addTask == true
    val canEvent = feed?.can?.addEvent == true
    var event by remember { mutableStateOf(if (asEvent != null) (asEvent && canEvent) || !canTask else !canTask) }
    var title by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(on) }   // the day it was opened for (the month's), until another is tapped
    var day by remember { mutableIntStateOf(0) }
    var minutes by remember { mutableIntStateOf(-1) }   // an event's start; -1: all day
    var status by remember { mutableStateOf("") }
    fun add() {
        if (title.isBlank()) {
            status = "What is it?"
            return
        }
        status = "Adding…"
        model.add(event, title.trim(), if (date != null || (event && day < 0)) 0 else day, minutes, date) { why -> if (why == null) onClose() else status = why }
    }
    Panel("Add", onClose, width = 1120) {
        Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
            if (canTask) Btn("A task", on = !event) { event = false }
            if (canEvent) Btn("An event", on = event) { event = true; if (day < 0) day = 0 }
        }
        Field(title, { title = it }, "What? e.g. Buy milk, Dentist", Modifier.fillMaxWidth(), capitalize = true, onDone = ::add)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(p(10)), verticalArrangement = Arrangement.spacedBy(p(10))) {
            if (on != null) Btn(on.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)), on = date != null) { date = on }
            if (!event) Btn("No date", on = date == null && day == -1) { date = null; day = -1 }
            for (d in 0..6) {
                val name = when (d) {
                    0 -> "Today"
                    1 -> "Tomorrow"
                    else -> LocalDate.now(zone()).plusDays(d.toLong()).format(DateTimeFormatter.ofPattern("EEE d", Locale.US))
                }
                Btn(name, on = date == null && day == d) { date = null; day = d }
            }
        }
        if (event) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(p(10)), verticalArrangement = Arrangement.spacedBy(p(10))) {
                Btn("All day", on = minutes < 0) { minutes = -1 }
                for (h in 7..21) Btn(clockText(h, 0), on = minutes == h * 60) { minutes = h * 60 }
            }
            if (minutes >= 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                    for (m in listOf(0, 15, 30, 45)) {
                        Btn(":%02d".format(m), on = minutes % 60 == m) { minutes = minutes / 60 * 60 + m }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(16))) {
            Btn("Add", on = true, onClick = ::add)
            Line(status, 24, if (status == "Adding…") DIM else RED)
        }
    }
}

// ------------------------------------------------------------------ timers

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimersPanel(onClose: () -> Unit) {
    val timers by Alarms.timers.collectAsStateWithLifecycle()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(500)
        }
    }
    var label by remember { mutableStateOf("") }
    Panel("Timers", onClose, width = 900) {
        if (timers.isEmpty()) Line("No timer running. Tap a time to start one.", 28, DIM)
        timers.forEach { t ->
            val left = (t.endsAt - now) / 1000
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(12))) {
                Text(if (left > 0) countdown(left) else "Done", color = if (left > 0) TEXT else SUNNY, fontSize = f(64), fontWeight = FontWeight.Light)
                Column(Modifier.weight(1f).padding(start = p(8))) {
                    Line(t.name, 26)
                    if (t.by.isNotEmpty()) Line("started by ${t.by}", 20, DIM)
                }
                Btn("+1 min") { Alarms.more(t) }
                Btn(if (left > 0) "Cancel" else "Dismiss") { Alarms.cancelTimer(t) }
            }
        }
        Text("A timer is the family's: it counts down on every start page too, and rings here whoever started it.", color = DIM, fontSize = f(22))
        Field(label, { label = it.take(40) }, "What for? (optional) e.g. Pasta", Modifier.fillMaxWidth(), capitalize = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(p(10)), verticalArrangement = Arrangement.spacedBy(p(10))) {
            for (m in listOf(1, 2, 3, 5, 8, 10, 12, 15, 20, 25, 30, 45, 60, 90)) Btn("$m min") { Alarms.startTimer(m, label.trim()); label = "" }
        }
    }
}

// ------------------------------------------------------------------ alarms

private val DAYS = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

@Composable
fun AlarmsPanel(onClose: () -> Unit) {
    val changed by Alarms.alarmsChanged.collectAsStateWithLifecycle()   // one set by voice while this is open
    var list by remember(changed) { mutableStateOf(Prefs.alarms) }
    fun save(l: List<WallAlarm>) {
        list = l
        Prefs.alarms = l
    }
    fun set(i: Int, a: WallAlarm) = save(list.toMutableList().also { it[i] = a })
    Panel("Alarms", onClose, width = 1100) {
        list.forEachIndexed { i, a ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(p(16))).background(Color(0xFF151D29)).padding(p(16)),
                verticalArrangement = Arrangement.spacedBy(p(10))) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
                    Btn("−") { set(i, a.copy(hour = (a.hour + 23) % 24)) }
                    Text(clockText(a.hour, a.minute), Modifier.padding(horizontal = p(8)), color = if (a.on) TEXT else DIM, fontSize = f(52), fontWeight = FontWeight.Light)
                    Btn("+") { set(i, a.copy(hour = (a.hour + 1) % 24)) }
                    Btn("−5") { set(i, a.copy(minute = (a.minute + 55) % 60)) }
                    Btn("+5") { set(i, a.copy(minute = (a.minute + 5) % 60)) }
                    Box(Modifier.weight(1f))
                    Btn(if (a.on) "On" else "Off", on = a.on) { set(i, a.copy(on = !a.on)) }
                    Btn("Remove") { save(list.filterIndexed { j, _ -> j != i }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(p(8))) {
                    DAYS.forEachIndexed { d, name ->
                        Btn(name, on = (a.days shr d and 1) == 1) { set(i, a.copy(days = a.days xor (1 shl d))) }
                    }
                }
            }
        }
        if (list.size < Alarms.ALARMS) Btn("Add an alarm") { save(list + WallAlarm()) }
        if (list.isEmpty()) Line("No alarm on this tablet yet", 26, DIM)
        else Text("No day picked: the alarm rings once, the next time it comes. It rings until you tap Stop or Snooze, or say “Hey Jarvis, stop”.", color = DIM, fontSize = f(22))
        Text("By voice: “Hey Jarvis, set an alarm for 7 AM on weekdays”, “wake me up at half past six”, “cancel the 7 AM alarm”.", color = DIM, fontSize = f(22))
    }
}

// ------------------------------------------------------------------ settings

/** Asks for the PIN before [then], when one is set. */
@Composable
fun PinGate(ask: (() -> Unit)?, onDone: () -> Unit) {
    if (ask == null) return
    var typed by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    Panel("PIN", onDone, width = 520) {
        Field(typed, { typed = it.filter(Char::isDigit).take(8); wrong = false }, "PIN", Modifier.fillMaxWidth(), password = true,
            keyboard = KeyboardType.NumberPassword, onDone = { if (typed == Prefs.pin) { onDone(); ask() } else wrong = true })
        if (wrong) Line("That is not the PIN", 24, RED)
        Btn("Continue", on = true) { if (typed == Prefs.pin) { onDone(); ask() } else wrong = true }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPanel(model: WallModel, activity: MainActivity, available: List<String>, onViews: () -> Unit, onHome: () -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val home by model.home.collectAsStateWithLifecycle()
    val music by Music.now.collectAsStateWithLifecycle()
    var playerName by remember { mutableStateOf(Prefs.musicName) }
    var playerServer by remember { mutableStateOf(Prefs.musicServer) }
    var tick by remember { mutableIntStateOf(0) }   // a setting changed: read them again
    var update by remember { mutableStateOf(Updater.last) }
    var gate by remember { mutableStateOf<(() -> Unit)?>(null) }
    var newPin by remember { mutableStateOf("") }
    val changed = { tick++ }
    /** Runs [what] at once, or after the PIN when one is set. */
    fun guarded(what: () -> Unit) {
        if (Prefs.pin.isEmpty()) what() else gate = what
    }
    Panel("Settings", onClose, width = 1100) {
        tick.let { }   // read here, so a change draws the rows again
        SetRow("Signed in", "${Prefs.user} at ${Prefs.server}") {
            Btn("Sign out") { guarded { onClose(); model.signOut() } }
        }
        SetRow("Brightness") {
            Stepper("${Prefs.dayBright}%", { Prefs.dayBright = (Prefs.dayBright - 10).coerceAtLeast(10); changed() },
                { Prefs.dayBright = (Prefs.dayBright + 10).coerceAtMost(100); changed() })
        }
        SetRow("Follow the room's light", "By day the screen is as bright as the room, up to the brightness above. " + activity.roomNow()) {
            Btn(if (Prefs.autoBright) "On" else "Off", on = Prefs.autoBright) { Prefs.autoBright = !Prefs.autoBright; changed() }
        }
        SetRow("Night", if (Prefs.nightFrom == Prefs.nightTo) "The same hour twice: no night." else "The screen is dimmed between these two hours.") {
            Row(horizontalArrangement = Arrangement.spacedBy(p(16))) {
                Stepper(clockText(Prefs.nightFrom, 0), { Prefs.nightFrom = (Prefs.nightFrom + 23) % 24; changed() }, { Prefs.nightFrom = (Prefs.nightFrom + 1) % 24; changed() })
                Stepper(clockText(Prefs.nightTo, 0), { Prefs.nightTo = (Prefs.nightTo + 23) % 24; changed() }, { Prefs.nightTo = (Prefs.nightTo + 1) % 24; changed() })
            }
        }
        SetRow("Brightness at night", "At night the screen dims and a touch lights it for half a minute. Lowest is as dim as this screen goes; under it the screen is off, or shows the clock of a dark room when that is chosen below.") {
            // under 5% it goes by one: Lowest (1) is the least light the screen gives; 0 is none (off, or the clock)
            Stepper(when (Prefs.nightBright) { 0 -> if (Prefs.inDark == Prefs.DARK_CLOCK) "Clock" else "Off"; 1 -> "Lowest"; else -> "${Prefs.nightBright}%" },
                { Prefs.nightBright = Prefs.nightBright.let { if (it > 5) it - 5 else it - 1 }.coerceAtLeast(0); changed() },
                { Prefs.nightBright = Prefs.nightBright.let { if (it < 5) it + 1 else it + 5 }.coerceAtMost(100); changed() })
        }
        SetRow("In the dark", when (Prefs.inDark) {
            Prefs.DARK_CLOCK -> "When the room is dark the wall gives way to a faint clock on black, and a touch brings it back for half a minute."
            Prefs.DARK_OFF -> "When the room is dark the screen turns off. A screen that is off feels no touch: the tablet's own button turns it on, and so do “Hey Jarvis”, what rings, and " +
                (if (activity.seesLight()) "the light." else "the morning.") + if (Kiosk.isOwner(activity)) "" else " This tablet is not locked to the wall, so Android's own screen timeout is what turns it off."
            else -> "The wall stays as it is when the room is dark."
        } + if (activity.seesLight() || Prefs.inDark == Prefs.DARK_NOTHING) "" else " This tablet has no light sensor: it does so in the night's hours.") {
            Btn(when (Prefs.inDark) { Prefs.DARK_CLOCK -> "A clock"; Prefs.DARK_OFF -> "Screen off"; else -> "Nothing" }, on = Prefs.inDark != Prefs.DARK_NOTHING) {
                Prefs.inDark = when (Prefs.inDark) { Prefs.DARK_CLOCK -> Prefs.DARK_OFF; Prefs.DARK_OFF -> Prefs.DARK_NOTHING; else -> Prefs.DARK_CLOCK }
                changed()
            }
        }
        SetRow("Volume", "Of timers and alarms.") {
            Stepper("${Prefs.volume}%", { Prefs.volume = (Prefs.volume - 10).coerceAtLeast(10); changed(); Alarms.beep() },
                { Prefs.volume = (Prefs.volume + 10).coerceAtMost(100); changed(); Alarms.beep() })
        }
        SetRow("24-hour clock") { Btn(if (Prefs.clock24) "On" else "Off", on = Prefs.clock24) { Prefs.clock24 = !Prefs.clock24; changed() } }
        SetRow("Views", "The ones a swipe goes to.") {
            if (available.isEmpty()) Line("None yet: the start page has not said which there are", 24, DIM)
            FlowRow(Modifier.width(p(680)), horizontalArrangement = Arrangement.spacedBy(p(8)), verticalArrangement = Arrangement.spacedBy(p(8))) {
                VIEW_KINDS.filter { it.key in available }.forEach { k ->
                    val off = k.key in Prefs.viewsOff
                    Btn(k.name, on = !off) {
                        Prefs.viewsOff = if (off) Prefs.viewsOff - k.key else Prefs.viewsOff + k.key
                        changed(); onViews()
                    }
                }
            }
        }
        // whose things the Home view has: the rooms' names, the house for what is in no room
        val of = home?.optJSONArray("items").objects().filter { !it.optBoolean("aside") }.map { it.str("room").ifEmpty { "the house" } }.distinct()
        SetRow("The Home view", if (of.isEmpty()) "Nothing yet. It shows whole rooms of Home Assistant, or single things from any of them." else "Things of " + of.joinToString(", ") + ".") {
            Btn(if (of.isEmpty()) "Choose" else "Change") { onHome() }
        }
        // off, or on after so many minutes: a switch of its own, so that turning it off is not a matter of finding "Never"
        val frame = Prefs.frameAfter
        SetRow("Photo frame", if (frame > 0) "The wall left alone for $frame minutes shows the photo by itself, with a small clock; a touch brings the wall back."
            else "Off. The wall stays as it is, however long it is left alone.") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
                if (frame > 0) {
                    val steps = listOf(2, 5, 10, 20, 30, 60)
                    val at = steps.indexOf(frame).coerceAtLeast(0)
                    Stepper("${steps[at]} min", { Prefs.frameAfter = steps[(at - 1).coerceAtLeast(0)]; changed() },
                        { Prefs.frameAfter = steps[(at + 1).coerceAtMost(steps.size - 1)]; changed() })
                }
                Btn(if (frame > 0) "On" else "Off", on = frame > 0) { Prefs.frameAfter = if (frame > 0) 0 else 10; changed() }
            }
        }
        SetRow("Music Assistant player", music.let { Music.status() }) {
            Btn(if (Prefs.music) "On" else "Off", on = Prefs.music) {
                Prefs.music = !Prefs.music
                Music.sync(activity)
                changed()
            }
        }
        if (Prefs.music) {
            SetRow("The player's name", "What Music Assistant and Home Assistant call this tablet.") {
                Row(horizontalArrangement = Arrangement.spacedBy(p(10)), verticalAlignment = Alignment.CenterVertically) {
                    Field(playerName, { playerName = it.take(40) }, "ioWall", Modifier.width(p(300)), capitalize = true)
                    Btn("Set") {
                        Prefs.musicName = playerName.trim()
                        Music.restart(activity)
                        changed()
                    }
                }
            }
            SetRow("Music Assistant's address", "Empty: found by itself on the home's network. Otherwise where it runs, as 192.168.1.10.") {
                Row(horizontalArrangement = Arrangement.spacedBy(p(10)), verticalAlignment = Alignment.CenterVertically) {
                    Field(playerServer, { playerServer = it.trim().take(80) }, "Found by itself", Modifier.width(p(300)), keyboard = KeyboardType.Uri)
                    Btn("Set") {
                        Prefs.musicServer = playerServer.removePrefix("http://").removePrefix("https://").trimEnd('/')
                        Music.restart(activity)
                        changed()
                    }
                }
            }
        }
        SetRow("Listen for “Hey Jarvis”", Voice.status()) {
            Btn(if (Prefs.listen) "On" else "Off", on = Prefs.listen) {
                Prefs.listen = !Prefs.listen
                activity.voiceChanged()
                changed()
            }
        }
        if (Prefs.listen) SetRow("How easily it wakes", when (Prefs.wakeSure) {
            0 -> "Easily: anything that sounds like it, from anywhere; the television and talk nearby wake it too."
            1 -> "Normal: “Hey Jarvis” said in this room. What follows is asked only when “Jarvis” is among the words Home Assistant hears."
            else -> "Strict: said clearly, towards the tablet. Talk in the next room does not wake it, and what follows is asked only when “Jarvis” is among the words Home Assistant hears."
        } + if (Voice.last.isEmpty()) "" else "\nLast: ${Voice.last}") {
            Row(horizontalArrangement = Arrangement.spacedBy(p(8))) {
                Voice.SURE.forEachIndexed { i, name -> Btn(name, on = Prefs.wakeSure == i) { Prefs.wakeSure = i; changed() } }
            }
        }
        SetRow("Say the answer aloud") { Btn(if (Prefs.speak) "On" else "Off", on = Prefs.speak) { Prefs.speak = !Prefs.speak; changed() } }
        SetRow("Version ${BuildConfig.VERSION_NAME}", update) {
            Btn("Check and update") {
                update = "Checking…"
                scope.launch { update = Updater.checkAndUpdate(activity) }
            }
        }
        SetRow("Update by itself", "At 3 AM, when a new version is on GitHub.") {
            Btn(if (Prefs.autoUpdate) "On" else "Off", on = Prefs.autoUpdate) { Prefs.autoUpdate = !Prefs.autoUpdate; changed() }
        }
        val owner = Kiosk.isOwner(activity)
        SetRow("This tablet", if (owner) "Locked to the wall: no Home, no other app, back here after a restart."
            else "Not locked: the wall is only an app here. Make it the device owner from a computer (README) to lock the tablet to it.") {
            Btn("Android settings") { guarded { onClose(); Kiosk.leave(activity) } }
        }
        SetRow("Leave the wall", "A browser opens on the start page, and Home brings the wall back. The tablet: its own home screen and all its apps, until ioWall is opened there again.") {
            Row(horizontalArrangement = Arrangement.spacedBy(p(10))) {
                Btn("A browser") { guarded { onClose(); if (!Kiosk.browser(activity)) model.toast.value = "This tablet has no browser" } }
                Btn("The tablet") { guarded { onClose(); if (!Kiosk.tablet(activity)) model.toast.value = "This tablet has no home screen of its own" } }
            }
        }
        SetRow("PIN", if (Prefs.pin.isEmpty()) "None: anyone at the tablet can sign out, leave the wall or unlock it. Type one to ask for it first."
            else "Asked before signing out, leaving the wall, Android's settings and unlocking.") {
            Row(horizontalArrangement = Arrangement.spacedBy(p(10)), verticalAlignment = Alignment.CenterVertically) {
                if (Prefs.pin.isEmpty()) {
                    Field(newPin, { newPin = it.filter(Char::isDigit).take(8) }, "New PIN", Modifier.width(p(220)),
                        password = true, keyboard = KeyboardType.NumberPassword)
                    Btn("Set") { if (newPin.length >= 4) { Prefs.pin = newPin; newPin = ""; changed() } }
                } else {
                    Btn("Remove the PIN") { guarded { Prefs.pin = ""; changed() } }
                }
            }
        }
        if (owner) {
            SetRow("Give the tablet back", "The wall stops being the device owner: the tablet is an ordinary one again and the app can be removed.") {
                Btn("Unlock for good", color = Color(0xFF7A2A22)) { guarded { onClose(); Kiosk.release(activity) } }
            }
        }
    }
    PinGate(gate) { gate = null }
}
