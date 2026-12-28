package net.iothing.iowall.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.iothing.iowall.Alarms
import net.iothing.iowall.Feed
import net.iothing.iowall.HaItem
import net.iothing.iowall.MainActivity
import net.iothing.iowall.Photo
import net.iothing.iowall.Prefs
import net.iothing.iowall.Shown
import net.iothing.iowall.VIEW_KINDS
import net.iothing.iowall.Voice
import net.iothing.iowall.VoiceState
import net.iothing.iowall.WallEvent
import net.iothing.iowall.WallModel
import net.iothing.iowall.WallTask
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What is open over the wall. */
sealed interface Open {
    data object None : Open
    data class Event(val ev: WallEvent) : Open
    /** [on]: for that day; [event]: an event (or a task) from the start. */
    data class Add(val on: LocalDate? = null, val event: Boolean? = null) : Open
    data object Timers : Open
    data object AlarmList : Open
    data object Settings : Open
    data object Home : Open
    /** One thing of the Home view, whole: all it takes, and what else its device has. */
    data class Thing(val id: String) : Open
    data class Article(val item: JSONObject) : Open
    data class Web(val address: String, val from: JSONObject) : Open
}

private const val BACK_AFTER_MS = 180_000L   // a view left alone this long: the wall again
private const val BAR_MS = 12_000L

/** The wall, the views a swipe away from it, and the panels that open over them. */
@Composable
fun WallScreen(model: WallModel, activity: MainActivity) {
    val feed by model.feed.collectAsStateWithLifecycle()
    val shown by model.photo.collectAsStateWithLifecycle()
    val available by model.views.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf<Open>(Open.None) }
    var barUntil by remember { mutableLongStateOf(0L) }
    var touched by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var now by remember { mutableStateOf(ZonedDateTime.now(zone())) }
    var viewsOff by remember { mutableStateOf(Prefs.viewsOff) }
    val timers by Alarms.timers.collectAsStateWithLifecycle()
    val voice by Voice.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        while (true) {
            now = ZonedDateTime.now(zone())
            delay(1000)
        }
    }

    val pages = remember(available, viewsOff) { available.filter { it !in viewsOff } }
    val pager = rememberPagerState { pages.size + 1 }

    // a view left alone goes back to the wall by itself
    LaunchedEffect(pager.currentPage, touched) {
        if (pager.currentPage != 0) {
            delay(BACK_AFTER_MS)
            if (open == Open.None) pager.animateScrollToPage(0)
        }
    }
    // the view on screen has its data asked for, and again every minute while it stays
    LaunchedEffect(pager.currentPage, pages) {
        val key = pages.getOrNull(pager.currentPage - 1)
        model.homeShown = key == "home"   // its things are asked for by themselves, more often while they are looked at
        if (key == null) return@LaunchedEffect
        while (true) {
            when (key) {
                "home", "calendar" -> {}   // the calendar asks for the month it shows
                "weather" -> model.loadWeather()
                "news" -> model.loadNews()
                else -> model.loadView(key)
            }
            delay(20_000)
        }
    }

    // the wall left alone becomes a photo frame: the photo by itself, with a small clock, until a touch. Not while
    // something counts down, the house has something to say, or the assistant is spoken to.
    val after = Prefs.frameAfter
    val frame = after > 0 && pager.currentPage == 0 && open == Open.None && feed?.bg == "photos" && shown != null && timers.isEmpty() &&
        feed?.home?.alerts.isNullOrEmpty() && voice == VoiceState.Idle && now.toInstant().toEpochMilli() - touched > after * 60_000L
    val wallAlpha by animateFloatAsState(if (frame) 0f else 1f, tween(if (frame) 2500 else 400), label = "frame")

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.changes.any { it.changedToDown() }) touched = System.currentTimeMillis()
                }
            }
        },
    ) {
        Backdrop(feed, shown, now.hour, dimmed = pager.currentPage != 0, frame = frame)
        // the bar shows on a tap of the background, and goes by itself; while it is there the wall's lower half moves
        // up to make room for it
        val barOn = now.toInstant().toEpochMilli() < barUntil && open == Open.None && pager.currentPage == 0
        val lift by animateDpAsState(if (barOn) p(112) else p(0), label = "lift")

        HorizontalPager(pager, Modifier.fillMaxSize().graphicsLayer { alpha = wallAlpha }, beyondViewportPageCount = 1) { page ->
            if (page == 0) {
                WallPage(model, feed, shown, now, lift,
                    onBackground = {
                        if (System.currentTimeMillis() < barUntil) model.nextPhoto()
                        barUntil = System.currentTimeMillis() + BAR_MS
                    },
                    onEvent = { open = Open.Event(it) },
                    onTimers = { open = Open.Timers },
                    onAlarms = { open = Open.AlarmList },
                    onPlaying = {
                        val at = pages.indexOf("home")
                        if (at >= 0) scope.launch { pager.animateScrollToPage(at + 1) }
                    })
            } else {
                val key = pages.getOrNull(page - 1)
                if (key != null) ViewPage(model, key, now, feed) { open = it }
            }
        }

        // where the swipe is: a dot for the wall and one for each view
        if (pages.isNotEmpty()) {
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = p(16)).graphicsLayer { alpha = wallAlpha }, horizontalArrangement = Arrangement.spacedBy(p(12))) {
                repeat(pages.size + 1) { i ->
                    Box(Modifier.size(p(10)).clip(CircleShape).background(if (i == pager.currentPage) TEXT else Color(0x66FFFFFF)))
                }
            }
        }

        AnimatedVisibility(barOn, Modifier.align(Alignment.BottomCenter).padding(bottom = p(40)), enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(Color(0xE61B2533)).padding(horizontal = p(18), vertical = p(10)),
                horizontalArrangement = Arrangement.spacedBy(p(8)),
            ) {
                val f = feed
                if (f?.can?.favorite == true && shown != null) {
                    val fav = shown?.favorite == true
                    BarButton(if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Favorite", if (fav) RED else TEXT) {
                        model.favorite(); barUntil = System.currentTimeMillis() + BAR_MS
                    }
                }
                if (f?.can?.addTask == true || f?.can?.addEvent == true) BarButton(Icons.Filled.Add, "Add") { open = Open.Add() }
                BarButton(Icons.Filled.Timer, "Timers") { open = Open.Timers }
                BarButton(Icons.Filled.Alarm, "Alarms") { open = Open.AlarmList }
                BarButton(Icons.Filled.Mic, "Ask") { Voice.askNow(); barUntil = 0 }
                BarButton(Icons.Filled.Refresh, "Refresh") { model.refresh(); barUntil = 0 }
                BarButton(Icons.Filled.Settings, "Settings") { open = Open.Settings }
            }
        }

        // the photo frame: the first touch only brings the wall back
        AnimatedVisibility(frame, enter = fadeIn(tween(2500)), exit = fadeOut(tween(300))) {
            Box(Modifier.fillMaxSize().clickable(indication = null, interactionSource = null) {}.padding(horizontal = p(48), vertical = p(36))) {
                Column(Modifier.align(Alignment.BottomStart)) {
                    Text(clockText(now.hour, now.minute), color = TEXT, fontSize = f(84), fontWeight = FontWeight.Light, lineHeight = f(88), style = TextStyle(shadow = SHADE))
                    Line(now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)), 28)
                }
                Column(Modifier.align(Alignment.BottomEnd), horizontalAlignment = Alignment.End) {
                    feed?.weather?.let { w ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
                            WxIcon(wxOfAccu(w.icon, w.day), 40)
                            Line(tempText(w.temp), 36)
                        }
                    }
                    shown?.photo?.let { photoCaption(it) }?.takeIf(String::isNotEmpty)?.let { Line(it, 24, DIM) }
                }
            }
        }

        VoiceOverlay()

        val close = { open = Open.None }
        when (val o = open) {
            Open.None -> {}
            is Open.Event -> EventPanel(o.ev, close)
            is Open.Add -> AddPanel(model, feed, o.on, o.event, close)
            Open.Timers -> TimersPanel(close)
            Open.AlarmList -> AlarmsPanel(close)
            Open.Settings -> SettingsPanel(model, activity, available, onViews = { viewsOff = Prefs.viewsOff }, onHome = { open = Open.Home }, onClose = close)
            Open.Home -> HomePanel(model, close)
            is Open.Thing -> ThingPanel(model, o.id, close)
            is Open.Article -> ArticlePanel(model, o.item, onRead = { open = Open.Web(it, o.item) }, onClose = close)
            // the article's own page; closing it goes back to the article it was opened from
            is Open.Web -> WebPanel(o.address) { open = Open.Article(o.from) }
        }
    }
}

@Composable
private fun BarButton(icon: ImageVector, text: String, tint: Color = TEXT, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(p(16))).clickable(onClick = onClick).padding(horizontal = p(16), vertical = p(8)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, text, Modifier.size(p(40)), tint = tint)
        Line(text, 18, DIM)
    }
}

// ------------------------------------------------------------------ what is behind it all

/** The sky's colours by the hour and the weather, as the page's .wallsky. */
private fun sky(hour: Int, wx: Wx?): List<Color> {
    val base = when (hour) {
        in 0..4, in 21..23 -> listOf(Color(0xFF070B1A), Color(0xFF131C3A), Color(0xFF1F2A4D))
        in 5..7 -> listOf(Color(0xFF2B3A67), Color(0xFFB5677A), Color(0xFFF2A65A))
        in 8..16 -> listOf(Color(0xFF1E5AA8), Color(0xFF4F8FD6), Color(0xFF9CC5EE))
        else -> listOf(Color(0xFF2A2F5E), Color(0xFF9B4F70), Color(0xFFE8894A))
    }
    return when (wx) {
        Wx.CLOUD, Wx.FOG, Wx.RAIN, Wx.THUNDER, Wx.SLEET -> base.map { lerp(it, Color(0xFF4A5361), 0.55f) }
        Wx.SNOW -> base.map { lerp(it, Color(0xFF8E99A8), 0.5f) }
        else -> base
    }
}

private fun lerp(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

@Composable
private fun Backdrop(feed: Feed?, shown: Shown?, hour: Int, dimmed: Boolean, frame: Boolean) {
    val bg = feed?.bg ?: "sky"
    if (bg == "black") {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    val wx = feed?.weather?.let { wxOfAccu(it.icon, it.day) }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(sky(hour, wx))))
    if (bg == "photos") {
        // one photo fades into the next, and each drifts slowly, as on the page's wall
        val drift by rememberInfiniteTransition(label = "drift").animateFloat(
            1.0f, 1.08f, infiniteRepeatable(tween(60_000, easing = LinearEasing), RepeatMode.Reverse), label = "zoom")
        Crossfade(shown, animationSpec = tween(1500), label = "photo") { s ->
            if (s != null) {
                Image(s.image, null, Modifier.fillMaxSize().graphicsLayer { scaleX = drift; scaleY = drift }, contentScale = ContentScale.Crop)
            }
        }
    }
    // darker where the text is, the top and the bottom, and as dark there as the photo is bright; darker all over
    // under a view
    // (as a photo frame the photo is left alone, but for a little shade under the clock)
    val top by animateFloatAsState(if (frame) 0f else if (bg == "photos" && shown != null) 0.35f + 0.45f * shown.top else 0.35f, tween(1500), label = "top")
    val bottom by animateFloatAsState(if (frame) 0.32f else if (bg == "photos" && shown != null) 0.45f + 0.43f * shown.bottom else 0.4f, tween(1500), label = "bottom")
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        0f to Color.Black.copy(alpha = top), 0.36f to Color.Black.copy(alpha = top * 0.45f), 0.46f to Color.Black.copy(alpha = bottom * 0.4f),
        0.62f to Color.Black.copy(alpha = bottom * 0.85f), 1f to Color.Black.copy(alpha = bottom))))
    AnimatedVisibility(dimmed, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color(0x99000000)))
    }
}

// ------------------------------------------------------------------ the wall itself

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WallPage(
    model: WallModel, feed: Feed?, shown: Shown?, now: ZonedDateTime, lift: Dp,
    onBackground: () -> Unit, onEvent: (WallEvent) -> Unit, onTimers: () -> Unit, onAlarms: () -> Unit, onPlaying: () -> Unit,
) {
    val why by model.feedWhy.collectAsStateWithLifecycle()
    val timers by Alarms.timers.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().clickable(indication = null, interactionSource = null, onClick = onBackground).padding(horizontal = p(48), vertical = p(28))) {
        // the clock and the date, and under them what runs: timers, the next alarm
        Column(Modifier.align(Alignment.TopStart)) {
            Row(verticalAlignment = Alignment.Bottom) {
                val h = now.hour
                Text(if (Prefs.clock24) "%d:%02d".format(h, now.minute) else "%d:%02d".format(if (h % 12 == 0) 12 else h % 12, now.minute),
                    color = TEXT, fontSize = f(150), fontWeight = FontWeight.Light, lineHeight = f(150), style = TextStyle(shadow = SHADE))
                if (!Prefs.clock24) Text(if (h < 12) "AM" else "PM", Modifier.padding(start = p(12), bottom = p(30)), color = TEXT, fontSize = f(36), style = TextStyle(shadow = SHADE))
            }
            Line(now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)), 36)
            FlowRow(Modifier.padding(top = p(12)).width(p(640)), horizontalArrangement = Arrangement.spacedBy(p(10)), verticalArrangement = Arrangement.spacedBy(p(8))) {
                PlayingStrip(model, onPlaying)
                timers.forEach { t ->
                    val left = (t.endsAt - now.toInstant().toEpochMilli()) / 1000
                    if (left > 0) Chip("⏱ ${countdown(left)}" + if (t.label.isNotEmpty()) "  ${t.label}" else "", onTimers)
                }
                nextAlarm(now)?.let { Chip("⏰ $it", onAlarms) }
                feed?.home?.alerts?.forEach { Chip(it, {}, RED) }
            }
        }

        // the weather now and the coming days
        feed?.weather?.let { w ->
            Column(Modifier.align(Alignment.TopEnd), horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(16))) {
                    WxIcon(wxOfAccu(w.icon, w.day), 112)
                    Text(tempText(w.temp), color = TEXT, fontSize = f(96), fontWeight = FontWeight.Light, lineHeight = f(100), style = TextStyle(shadow = SHADE))
                }
                Line(listOf(w.text, town(w.place)).filter(String::isNotEmpty).joinToString(" · "), 26)
                val rain = w.rain?.let { r ->
                    when {
                        r.from != null -> "${r.what} from ${hourText(r.from)}"
                        r.until != null -> "${r.what} until ${hourText(r.until)}"
                        else -> "${r.what} for hours"
                    }
                }
                if (!rain.isNullOrEmpty()) Line(rain, 24, RAINY)
                Row(Modifier.padding(top = p(10))) {
                    w.days.drop(1).take(4).forEach { d ->
                        Column(Modifier.width(p(104)), horizontalAlignment = Alignment.CenterHorizontally) {
                            Line(dayOf(d.date)?.format(DateTimeFormatter.ofPattern("EEE", Locale.US)) ?: "", 24, weight = FontWeight.Medium)
                            WxIcon(wxOfAccu(d.icon, true), 52)
                            Line(if (d.max != null) "${d.max}° ${d.min ?: ""}°" else "", 24)
                        }
                    }
                }
            }
        }

        // the agenda, bottom left
        Agenda(feed, why, Modifier.align(Alignment.BottomStart).padding(bottom = lift).width(p(640)).fillMaxHeight(0.52f), onEvent)

        // tasks, the house, the coming hours, bottom right
        Column(Modifier.align(Alignment.BottomEnd).padding(bottom = lift).width(p(500)).fillMaxHeight(0.52f).padding(bottom = p(20)), verticalArrangement = Arrangement.Bottom,
            horizontalAlignment = Alignment.End) {
            feed?.let { f ->
                Tasks(model, f, Modifier.weight(1f, fill = false))
                f.home?.let { HomeTiles(model, it.items, f.can.home) }
                f.weather?.hours?.takeIf { it.isNotEmpty() }?.let { hours ->
                    // the coming hours: the hour, the sky, the temperature, and the chance of rain in an hour that has one
                    val anyWet = hours.take(8).any { it.wet && it.rain > 0 }
                    Row(Modifier.padding(top = p(12)).clip(RoundedCornerShape(p(16))).background(Color(0x8C000000)).padding(horizontal = p(8), vertical = p(8))) {
                        hours.take(8).forEach { hh ->
                            Column(Modifier.width(p(60)), horizontalAlignment = Alignment.CenterHorizontally) {
                                Line(hourText(hh.t), 16, DIM)
                                WxIcon(wxOfAccu(hh.icon, true), 26)
                                Line(tempText(hh.temp), 20)
                                if (anyWet) Line(if (hh.wet && hh.rain > 0) "${hh.rain}%" else "", 15, RAINY)
                            }
                        }
                    }
                }
            }
            // the photo's year
            shown?.photo?.let { photoCaption(it) }?.takeIf(String::isNotEmpty)?.let { Line(it, 20, DIM, Modifier.padding(top = p(8))) }
        }

        if (why.isNotEmpty() && feed != null) {
            Text("Not up to date: $why", Modifier.align(Alignment.TopCenter).clip(RoundedCornerShape(50)).background(Color(0xE640140F))
                .padding(horizontal = p(20), vertical = p(8)), color = TEXT, fontSize = f(20), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "3 years ago today", or the photo's year. */
private fun photoCaption(ph: Photo): String = when {
    ph.yearsAgo == 1 -> "A year ago today"
    ph.yearsAgo > 1 -> "${ph.yearsAgo} years ago today"
    ph.year > 0 -> ph.year.toString()
    else -> ""
}

/** "9:59", "1:02:03". */
fun countdown(left: Long): String = if (left >= 3600) "%d:%02d:%02d".format(left / 3600, left / 60 % 60, left % 60) else "%d:%02d".format(left / 60, left % 60)

@Composable
private fun Chip(text: String, onClick: () -> Unit, color: Color = TEXT) {
    Text(text, Modifier.clip(RoundedCornerShape(50)).background(Color(0x8C000000)).clickable(onClick = onClick).padding(horizontal = p(18), vertical = p(8)),
        color = color, fontSize = f(24), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** "7:00 AM" (and the day when it is not within a day), of the alarm that rings next. */
private fun nextAlarm(now: ZonedDateTime): String? {
    var best: ZonedDateTime? = null
    for (a in Prefs.alarms) {
        if (!a.on) continue
        for (d in 0..7) {
            val at = now.plusDays(d.toLong()).withHour(a.hour).withMinute(a.minute).withSecond(0).withNano(0)
            if (!at.isAfter(now)) continue
            val dow = at.dayOfWeek.value % 7   // 0 Sunday
            if (a.days != 0 && (a.days shr dow and 1) == 0) continue
            if (best == null || at.isBefore(best)) best = at
            break
        }
    }
    val b = best ?: return null
    val t = clockText(b.hour, b.minute)
    return if (b.isBefore(now.plusHours(24))) t else "${b.format(DateTimeFormatter.ofPattern("EEE", Locale.US))} $t"
}

// ------------------------------------------------------------------ the agenda

/** An event on one line: its colour, when, "Dinner @ Nan Xiang", and a badge for each member of the family it is for. */
@Composable
fun EventRow(ev: WallEvent, onEvent: (WallEvent) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(p(10))).clickable { onEvent(ev) }.padding(vertical = p(3)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(12))) {
        Box(Modifier.size(p(12)).clip(CircleShape).background(ev.color?.let { Color(it) } ?: ACCENT))
        Line(if (ev.allDay) "All day" else timeText(ev.start), 24, DIM, Modifier.width(p(if (Prefs.clock24) 82 else 108)))
        Line(if (ev.place.isNotEmpty()) "${ev.title} @ ${shortPlace(ev.place)}" else ev.title, 28, modifier = Modifier.weight(1f, fill = false))
        Badges(ev.who)
    }
}

@Composable
private fun Agenda(feed: Feed?, why: String, modifier: Modifier, onEvent: (WallEvent) -> Unit) {
    var week by remember { mutableStateOf(false) }
    Column(modifier.padding(bottom = p(20)), verticalArrangement = Arrangement.Bottom) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            if (feed == null) {
                Line(why.ifEmpty { "Asking the start page…" }, 26, DIM)
            } else if (!week) {
                feed.birthdays.filter { it.inDays <= 1 }.forEach { b ->
                    val at = if (b.inDays == 0) "today" else "tomorrow"
                    val t = if (b.label == "birthday") {
                        if (b.turns > 0) "${b.name} turns ${b.turns} $at" else "${b.name}'s birthday $at"
                    } else "${b.name} · ${b.label} $at"
                    Line(t, 26, SUNNY)
                }
                feed.today?.let { today ->
                    Head("TODAY")
                    if (today.isEmpty()) {
                        val n = feed.next
                        Line(if (n != null) "Nothing more today · next: ${n.title}, ${dayHead(n.day.ifEmpty { dayText(n.start) })}" else "Nothing more today", 26, DIM)
                    }
                    // a birthday already said in the line above is not listed again as the calendar's all-day event
                    val said = feed.birthdays.any { it.inDays == 0 }
                    today.filterNot { said && it.allDay && it.title.contains("birthday", ignoreCase = true) }.forEach { EventRow(it, onEvent) }
                    if (feed.todayMore > 0) Line("+${feed.todayMore} more", 26, DIM)
                }
                // the next two days with something on
                feed.days.orEmpty().filter { it.events.isNotEmpty() && dayOf(it.date) != LocalDate.now(zone()) }.take(2).forEach { d ->
                    Head(dayHead(d.date).uppercase())
                    d.events.take(3).forEach { EventRow(it, onEvent) }
                }
                if (feed.today == null && feed.days == null) Line("No calendar here (ioCalendar)", 26, DIM)
            } else {
                val days = feed.days
                if (days == null) Line("No calendar here (ioCalendar)", 26, DIM)
                else if (days.none { it.events.isNotEmpty() }) Line("Nothing in the coming week", 26, DIM)
                days.orEmpty().filter { it.events.isNotEmpty() }.forEach { d ->
                    Head(dayHead(d.date).uppercase())
                    d.events.forEach { EventRow(it, onEvent) }
                }
            }
        }
        if (feed?.days != null) {
            Row(Modifier.padding(top = p(10)), horizontalArrangement = Arrangement.spacedBy(p(10))) {
                Tab("Today", !week) { week = false }
                Tab("Week", week) { week = true }
            }
        }
    }
}

private fun dayText(epoch: Long): String = java.time.Instant.ofEpochSecond(epoch).atZone(zone()).toLocalDate().toString()

/** A small round button: the agenda's Today and Week, what a view offers at its top. */
@Composable
fun Tab(text: String, on: Boolean, onClick: () -> Unit) {
    Text(text, Modifier.clip(RoundedCornerShape(50)).background(if (on) Color(0x40FFFFFF) else Color(0x40000000)).clickable(onClick = onClick)
        .padding(horizontal = p(22), vertical = p(8)), color = if (on) TEXT else DIM, fontSize = f(22))
}

// ------------------------------------------------------------------ today's tasks, the house

@Composable
private fun Tasks(model: WallModel, feed: Feed, modifier: Modifier) {
    val tasks = feed.tasks ?: return
    val ticked by model.ticked.collectAsStateWithLifecycle()
    if (tasks.isEmpty() && feed.overdue == 0) return
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(p(16))).background(Color(0x8C000000)).padding(horizontal = p(16), vertical = p(10))
        .verticalScroll(rememberScrollState())) {
        Head(if (feed.overdue > 0) "TASKS · ${feed.overdue} LATE" else "TASKS")
        tasks.forEach { t -> TaskRow(t, t.id in ticked) { model.taskDone(t) } }
        if (feed.tasksMore > 0) Line("+${feed.tasksMore} more", 22, DIM)
    }
}

@Composable
private fun TaskRow(t: WallTask, done: Boolean, onTick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(p(10))).clickable(enabled = !done, onClick = onTick).padding(vertical = p(5)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(14))) {
        val c = t.color?.let { Color(it) } ?: DIM
        Box(Modifier.size(p(28)).clip(CircleShape).background(if (done) c else Color.Transparent).padding(p(3)).clip(CircleShape)
            .background(if (done) c else Color(0x33FFFFFF)), contentAlignment = Alignment.Center) {
            if (done) Text("✓", color = Color.Black, fontSize = f(18), fontWeight = FontWeight.Bold)
        }
        Line(t.title, 26, if (done) DIM else if (t.late) RED else TEXT, Modifier.weight(1f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeTiles(model: WallModel, items: List<HaItem>, may: Boolean) {
    if (items.isEmpty()) return
    FlowRow(Modifier.padding(top = p(12)), horizontalArrangement = Arrangement.spacedBy(p(10), Alignment.End), verticalArrangement = Arrangement.spacedBy(p(10)),
        maxItemsInEachRow = 3) {
        items.forEach { it ->
            val on = it.on == true
            Column(Modifier.width(p(156)).clip(RoundedCornerShape(p(14))).background(if (on) Color(0xE6FFD36B) else Color(0x8C000000))
                .clickable(enabled = may && it.tap.isNotEmpty()) { model.haTap(it) }.padding(horizontal = p(12), vertical = p(8))) {
                Line(it.name, 20, if (on) Color(0xFF1B1B1B) else TEXT, weight = FontWeight.SemiBold)
                Line(it.text, 18, if (on) Color(0xFF3A3A3A) else DIM)
            }
        }
    }
}

@Composable
fun Gap(n: Int) = Spacer(Modifier.height(p(n)))
