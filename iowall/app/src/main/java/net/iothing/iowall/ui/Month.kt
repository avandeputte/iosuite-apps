package net.iothing.iowall.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import net.iothing.iowall.Feed
import net.iothing.iowall.GRID_DAYS
import net.iothing.iowall.WallEvent
import net.iothing.iowall.WallModel
import net.iothing.iowall.Who
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/* The calendar by the week and the month: weeks of days with what is on each and whose it is, the day tapped at the
 * right with its events in full and what comes after it, and an event added for that day. It opens on the five weeks
 * from this one, since a wall is looked at for what is coming; the arrows turn to whole months. The days come from the
 * start page's /api/wall/days; until it has answered (and on a start page from before it could) the days the wall's own
 * feed knows are shown. */

private val DAY_NAMES = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

private fun dark(c: Color) = (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue) <= 0.6f

/** Whose it is, as small as a day of the month has room for: an initial in the person's colour. */
@Composable
private fun Initial(w: Who) {
    val c = w.color?.let { Color(it) } ?: ACCENT
    Box(Modifier.size(p(19)).clip(CircleShape).background(c), contentAlignment = Alignment.Center) {
        Text(w.name.trim().take(1).uppercase(), color = if (dark(c)) Color.White else Color(0xFF14181F), fontSize = f(12), lineHeight = f(12),
            fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
fun CalendarView(model: WallModel, feed: Feed?, now: ZonedDateTime, open: (Open) -> Unit) {
    val today = now.toLocalDate()
    var month by remember { mutableStateOf<YearMonth?>(null) }   // null: the five weeks from this one
    var picked by remember { mutableStateOf(today) }
    val months by model.months.collectAsStateWithLifecycle()
    val shown = month
    val first = shown?.atDay(1) ?: today
    val start = first.minusDays((first.dayOfWeek.value % 7).toLong())   // the Sunday the grid begins on
    val weeks = if (shown == null) 5 else (1..5).count { YearMonth.from(start.plusDays(7L * it)) == shown } + 1
    val last = start.plusDays(weeks * 7L - 1)
    val title = when {
        shown != null -> shown.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US))
        else -> start.format(DateTimeFormatter.ofPattern("MMM d", Locale.US)) + " – " + last.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
    }
    // asked for when it comes on screen and when it has grown old; asked again at once after something was added
    LaunchedEffect(start) {
        while (true) {
            model.loadMonth(start)
            delay(5_000)
        }
    }
    val known = remember(feed) {
        val m = HashMap<String, List<WallEvent>>()
        feed?.days?.forEach { m[it.date] = it.events }
        feed?.today?.let { if (today.toString() !in m) m[today.toString()] = it }
        m
    }
    val by = months[start.toString()] ?: known
    val canAdd = feed?.can?.addEvent == true

    ViewFrame(title, now, actions = {
        // from the weeks ahead, back is the month with the days gone by and on is the month after the last day shown
        // (never a month whose weeks are the very ones on screen: on the 30th the weeks ahead are next month's)
        Tab("‹", false) { month = shown?.minusMonths(1) ?: YearMonth.from(start.minusDays(1)) }
        Tab("›", false) { month = shown?.plusMonths(1) ?: YearMonth.from(last.plusDays(1)) }
        if (shown != null || picked != today) {
            Tab("Today", false) {
                month = null
                picked = today
            }
        }
        if (canAdd) Tab("+ Event", false) { open(Open.Add(picked, true)) }
    }) {
        if (feed != null && feed.today == null && feed.days == null) return@ViewFrame Message("No calendar here (ioCalendar)")
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(p(22))) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(Modifier.fillMaxWidth().padding(bottom = p(4))) {
                    DAY_NAMES.forEach { Line(it.uppercase(), 16, DIM, Modifier.weight(1f), weight = FontWeight.Bold, align = TextAlign.Center) }
                }
                for (w in 0 until weeks) {
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        for (d in 0 until 7) {
                            val day = start.plusDays((w * 7 + d).toLong())
                            DayCell(day, by[day.toString()].orEmpty(), if (shown == null) !day.isBefore(today) else YearMonth.from(day) == shown,
                                day == today, day == picked, if (weeks >= 6) 2 else 3, Modifier.weight(1f).fillMaxHeight()) {
                                picked = day
                                if (shown != null && YearMonth.from(day) != shown) month = YearMonth.from(day)
                            }
                        }
                    }
                }
            }
            // the day tapped, in full, and under it what comes after
            Sheet(Modifier.width(p(336)).fillMaxHeight()) {
                Column(Modifier.fillMaxSize()) {
                    Line(dayHead(picked.toString()), 32, weight = FontWeight.SemiBold)
                    Line(picked.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)), 20, DIM)
                    val events = by[picked.toString()].orEmpty()
                    val next = remember(by, picked) {
                        val seen = HashSet<WallEvent>(events)
                        val out = ArrayList<Pair<String, WallEvent>>()
                        var day = picked.plusDays(1)
                        val until = picked.plusDays(GRID_DAYS.toLong())
                        while (day.isBefore(until) && out.size < 8) {
                            by[day.toString()].orEmpty().forEach { ev -> if (seen.add(ev) && out.size < 8) out.add(day.toString() to ev) }
                            day = day.plusDays(1)
                        }
                        out
                    }
                    val scroll = rememberScrollState()
                    // what is under the edge fades out well before it, so that a line cut by the edge reads as "more below"
                    Column(Modifier.fillMaxWidth().weight(1f).padding(top = p(10)).then(if (scroll.canScrollForward) Modifier.fadeBottom(0.72f) else Modifier)
                        .verticalScroll(scroll).padding(bottom = p(28)), verticalArrangement = Arrangement.spacedBy(p(6))) {
                        if (events.isEmpty()) Line(if (picked == today) "Nothing more today" else "Nothing on", 24, DIM, Modifier.padding(top = p(8)))
                        events.forEach { ev -> DayEvent(ev) { open(Open.Event(ev)) } }
                        if (next.isNotEmpty()) {
                            Line("COMING UP", 16, DIM, Modifier.padding(top = p(14)), weight = FontWeight.Bold)
                            next.forEach { (day, ev) -> DayEvent(ev, dayHead(day), small = true) { open(Open.Event(ev)) } }
                        }
                    }
                    if (canAdd) Btn("Add an event", Modifier.fillMaxWidth().padding(top = p(10))) { open(Open.Add(picked, true)) }
                }
            }
        }
    }
}

@Composable
private fun DayCell(day: LocalDate, events: List<WallEvent>, inMonth: Boolean, today: Boolean, picked: Boolean, lines: Int, modifier: Modifier,
                    onPick: () -> Unit) {
    Column(
        modifier.padding(p(3)).clip(RoundedCornerShape(p(12)))
            .background(when {
                picked -> Color(0x4DFFFFFF)
                inMonth -> Color(0x73000000)
                else -> Color(0x33000000)
            })
            .clickable(onClick = onPick).padding(horizontal = p(7), vertical = p(4)),
        verticalArrangement = Arrangement.spacedBy(p(2)),
    ) {
        // the first of a month says which month it is
        val number = if (day.dayOfMonth == 1) day.format(DateTimeFormatter.ofPattern("MMM d", Locale.US)) else day.dayOfMonth.toString()
        Text(number, Modifier.clip(CircleShape).background(if (today) ACCENT else Color.Transparent).padding(horizontal = p(8)),
            color = if (inMonth || today) TEXT else Color(0x80FFFFFF), fontSize = f(20), lineHeight = f(26),
            fontWeight = if (today || day.dayOfMonth == 1) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
        val show = if (events.size > lines) lines - 1 else events.size
        events.take(show).forEach { ev ->
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(p(4))) {
                // whose it is comes first, where the eye looks for it; an event of nobody's has its calendar's colour
                if (ev.who.isEmpty()) Box(Modifier.width(p(4)).height(p(17)).clip(RoundedCornerShape(50)).background(ev.color?.let { Color(it) } ?: ACCENT))
                else ev.who.take(2).forEach { Initial(it) }
                // a day with one event alone has room for its words on two lines, when they are short words: a long one
                // would be broken in its middle, and reads better cut at the end of one line
                val two = events.size == 1 && lines >= 3 && ev.title.trim().split(' ').let { w -> w.size > 1 && w.all { it.length <= 8 } }
                Text(ev.title, Modifier.weight(1f), color = if (inMonth) TEXT else DIM, fontSize = f(18), lineHeight = f(22),
                    maxLines = if (two) 2 else 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (events.size > show) Line("+${events.size - show} more", 15, DIM)
    }
}

/** An event of the day tapped, or one coming up with its day [on]: what, when and where, and a badge for each member
 *  of the family it is for. */
@Composable
private fun DayEvent(ev: WallEvent, on: String = "", small: Boolean = false, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(p(12))).clickable(onClick = onOpen).padding(vertical = p(if (small) 3 else 6)),
        horizontalArrangement = Arrangement.spacedBy(p(12))) {
        Box(Modifier.padding(top = p(6)).width(p(5)).height(p(if (small) 38 else 46)).clip(RoundedCornerShape(50)).background(ev.color?.let { Color(it) } ?: ACCENT))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(p(if (small) 2 else 4))) {
            Line(ev.title, if (small) 22 else 26)
            val time = if (ev.allDay) (if (on.isEmpty()) "All day" else "") else timeText(ev.start) + if (on.isEmpty() && ev.end > ev.start) " – ${timeText(ev.end)}" else ""
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(8))) {
                Line(listOf(on, time, if (small) "" else shortPlace(ev.place)).filter(String::isNotEmpty).joinToString("  ·  "), if (small) 18 else 20, DIM,
                    Modifier.weight(1f, fill = false))
                if (small) Badges(ev.who, 14)
            }
            if (!small) Badges(ev.who, 16)
        }
    }
}
