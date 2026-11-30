package net.iothing.iowall.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.iothing.iowall.VIEW_KINDS
import net.iothing.iowall.WallModel
import net.iothing.iowall.objects
import net.iothing.iowall.str
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZonedDateTime

/* The views beside the wall, a swipe away: the calendar's coming days, today's tasks, money, health, the papers to
 * renew and the weather. Each is one of the start page's TRMNL screens (/api/trmnl/<screen>: the same data, already
 * worded, as the person the tablet is signed in as), drawn over the wall's photo, darkened: as the firmware's
 * ui_views.c, with room to scroll where a small screen had to cut. */

private fun JSONObject.list(k: String): List<JSONObject> = optJSONArray(k).objects()
private fun JSONObject.strings(k: String): List<String> = optJSONArray(k).let { a: JSONArray? ->
    if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }
}

@Composable
fun ViewPage(model: WallModel, key: String, now: ZonedDateTime) {
    val data by model.viewData.collectAsStateWithLifecycle()
    val whys by model.viewWhy.collectAsStateWithLifecycle()
    val d = data[key]
    Column(Modifier.fillMaxSize().padding(horizontal = p(48)).padding(top = p(18), bottom = p(48))) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Text(VIEW_KINDS.firstOrNull { it.key == key }?.name ?: key, Modifier.weight(1f), color = TEXT, fontSize = f(92),
                fontWeight = FontWeight.Light, lineHeight = f(100))
            Column(Modifier.padding(top = p(18)), horizontalAlignment = Alignment.End) {
                Text(clockText(now.hour, now.minute), color = TEXT, fontSize = f(46), fontWeight = FontWeight.Light)
                Line(d?.str("date_short").orEmpty(), 26, DIM)
            }
        }
        Box(Modifier.fillMaxSize().padding(top = p(16))) {
            when {
                d == null -> Message(whys[key] ?: "Asking the start page…")
                key == "calendar" -> CalendarView(d)
                key == "tasks" -> TasksView(d)
                key == "money" -> MoneyView(d)
                key == "health" -> HealthView(d)
                key == "docs" -> DocsView(d)
                key == "weather" -> WeatherView(d)
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, Modifier.fillMaxWidth(0.75f).padding(bottom = p(80)), color = DIM, fontSize = f(30), textAlign = TextAlign.Center)
    }
}

@Composable
private fun More(n: Int) {
    if (n > 0) Line("+$n more", 22, DIM)
}

// ------------------------------------------------------------------ the calendar: today and the coming days

@Composable
private fun CalendarView(d: JSONObject) {
    if (d.optInt("count") == 0) return Message("Nothing on the calendar for the coming days")
    // an empty day is left out, but for today; three columns, each scrolling when a day is full
    val days = d.list("days").filterIndexed { i, day -> i == 0 || day.list("events").isNotEmpty() }
    val per = (days.size + 2) / 3
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(p(28))) {
        days.chunked(per.coerceAtLeast(1)).forEach { col ->
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(p(18))) {
                col.forEach { day ->
                    Column {
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(p(12))) {
                            Line(day.str("label"), 26, weight = FontWeight.Bold)
                            Line(day.str("date"), 22, DIM)
                        }
                        val evs = day.list("events")
                        if (evs.isEmpty()) Line("Nothing left today", 26, DIM)
                        evs.forEach { ev ->
                            Row(Modifier.padding(top = p(4)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
                                Line(ev.str("time"), 22, DIM, Modifier.width(p(104)))
                                val place = ev.str("place")
                                Line(ev.str("title") + if (place.isNotEmpty()) " @ $place" else "", 26, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ tasks: what is due today

@Composable
private fun TasksView(d: JSONObject) {
    val tasks = d.list("tasks")
    if (tasks.isEmpty()) return Message("Nothing due today")
    Column(Modifier.fillMaxWidth(0.72f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(p(8))) {
        tasks.forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(16))) {
                Box(Modifier.size(p(22)).clip(CircleShape).background(Color(0x40FFFFFF)))
                Line(t.str("title"), 28, modifier = Modifier.weight(1f))
                Line(t.str("when"), 22, if (t.optBoolean("late")) RED else DIM)
            }
        }
        More(d.optInt("more"))
    }
}

// ------------------------------------------------------------------ money: the week's bills, accounts running low

@Composable
private fun MoneyView(d: JSONObject) {
    val bills = d.list("bills")
    val low = d.strings("low")
    val behind = d.strings("behind")
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(p(64))) {
        Column(Modifier.weight(if (low.isEmpty() && behind.isEmpty()) 1f else 1.4f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(p(6))) {
            Head("BILLS THIS WEEK")
            if (bills.isEmpty()) Line("No bills this week", 28, DIM)
            bills.forEach { x ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(16))) {
                    Line(x.str("day"), 24, DIM, Modifier.width(p(130)))
                    Line(x.str("name"), 28, modifier = Modifier.weight(1f))
                    Line(x.str("amount"), 28, weight = FontWeight.Bold)
                }
            }
            More(d.optInt("more"))
            if (bills.isNotEmpty() && d.str("total").isNotEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = p(6)).height(p(2)).background(Color(0x40FFFFFF)))
                Row {
                    Line("In all", 28, DIM, Modifier.weight(1f))
                    Line(d.str("total"), 28, weight = FontWeight.Bold)
                }
            }
        }
        if (low.isNotEmpty() || behind.isNotEmpty()) {
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(p(6))) {
                if (low.isNotEmpty()) Head("RUNNING LOW")
                low.forEach { Text(it, color = SUNNY, fontSize = f(26)) }
                if (behind.isNotEmpty()) Head("NOT UP TO DATE", Modifier.padding(top = if (low.isNotEmpty()) p(18) else p(0)))
                behind.forEach { Text(it, color = TEXT, fontSize = f(26)) }
            }
        }
    }
}

// ------------------------------------------------------------------ health: steps, rings, sleep, the week

private val RINGS = listOf(Color(0xFFFF4F79), Color(0xFFA4E84A), Color(0xFF45D6E0))

@Composable
private fun HealthView(d: JSONObject) {
    val rings = d.list("rings")
    val week = d.list("week")
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(p(56))) {
        Column {
            Text(d.str("steps"), color = TEXT, fontSize = f(92), fontWeight = FontWeight.Light, lineHeight = f(100))
            Line("steps today", 26, DIM)
            if (d.str("sleep").isNotEmpty()) {
                Gap(22)
                Line(d.str("sleep"), 36)
                if (d.str("in_bed").isNotEmpty()) Line("asleep, ${d.str("in_bed")} in bed", 22, DIM)
            }
        }
        if (rings.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(p(22))) {
                rings.forEachIndexed { i, x ->
                    val c = RINGS[i % 3]
                    val pct = x.optInt("pct").coerceIn(0, 100)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(20))) {
                        Canvas(Modifier.size(p(92))) {
                            val w = size.minDimension * 0.14f
                            val inset = Offset(w / 2, w / 2)
                            val box = Size(size.width - w, size.height - w)
                            drawArc(c.copy(alpha = 0.25f), 0f, 360f, false, inset, box, style = Stroke(w))
                            drawArc(c, -90f, 3.6f * pct, false, inset, box, style = Stroke(w, cap = StrokeCap.Round))
                        }
                        Column {
                            Line(x.str("name"), 22, DIM)
                            val goal = x.str("goal")
                            Line("${x.str("value")}${if (goal.isNotEmpty()) " / $goal" else ""} ${x.str("unit")}", 28)
                        }
                    }
                }
            }
        }
        if (week.isNotEmpty()) {
            Column(Modifier.weight(1f)) {
                Head("STEPS THIS WEEK")
                Row(Modifier.fillMaxWidth().height(p(260)).padding(top = p(10)), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    week.forEach { x ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(p(8))) {
                            val pct = x.optInt("pct").coerceIn(0, 100)
                            Box(Modifier.width(p(34)).height(p(4 + 2 * pct)).clip(RoundedCornerShape(p(8))).background(if (pct >= 100) RINGS[1] else Color(0xB3FFFFFF)))
                            Line(x.str("day"), 22, DIM)
                        }
                    }
                }
                if (d.str("average").isNotEmpty()) Line("${d.str("average")} a day on average", 24, DIM, Modifier.padding(top = p(12)))
            }
        }
    }
}

// ------------------------------------------------------------------ documents: the papers to renew

@Composable
private fun DocsView(d: JSONObject) {
    val items = d.list("items")
    if (items.isEmpty()) return Message("No papers to renew")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(p(10))) {
        items.forEach { x ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(20))) {
                Line(x.str("title"), 28, modifier = Modifier.weight(1f))
                Line(listOf(x.str("who"), x.str("kind")).filter(String::isNotEmpty).joinToString(" · "), 24, DIM, Modifier.width(p(290)))
                Line(x.str("when"), 24, if (x.optBoolean("expired")) RED else TEXT, Modifier.width(p(250)))
                Line(x.str("date"), 22, DIM, Modifier.width(p(160)))
            }
        }
        More(d.optInt("more"))
    }
}

// ------------------------------------------------------------------ the weather: now, the next hours, the days

private fun facts(vararg f: Pair<String, String>) = f.filter { it.second.isNotEmpty() }.joinToString("  ·  ") { "${it.first} ${it.second}" }

@Composable
private fun WeatherView(d: JSONObject) {
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(p(56))) {
        Column(Modifier.width(p(700)), verticalArrangement = Arrangement.spacedBy(p(8))) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(22))) {
                WxIcon(wxOfTrmnl(d.optInt("icon")), 112)
                Text(d.str("temp"), color = TEXT, fontSize = f(92), fontWeight = FontWeight.Light, lineHeight = f(100))
                Column(Modifier.weight(1f)) {
                    Line(d.str("text"), 30)
                    Line(d.str("place"), 24, DIM)
                }
            }
            facts("Feels" to d.str("feels"), "High" to d.str("hi"), "Low" to d.str("lo")).let { if (it.isNotEmpty()) Line(it, 24) }
            facts("Wind" to d.str("wind"), "Humidity" to d.str("humidity"), "UV" to d.str("uv")).let { if (it.isNotEmpty()) Line(it, 24, DIM) }
            if (d.str("note").isNotEmpty()) Line(d.str("note"), 26, RAINY)
            val hours = d.list("hours")
            if (hours.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top = p(18)), horizontalArrangement = Arrangement.SpaceBetween) {
                    hours.forEach { x ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(p(4))) {
                            Line(x.str("time"), 20, DIM)
                            WxIcon(wxOfTrmnl(x.optInt("icon")), 52)
                            Line(x.str("temp"), 26, weight = FontWeight.Bold)
                            Line(x.str("rain"), 20, RAINY)
                        }
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(p(14))) {
            d.list("days").forEach { x ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(14))) {
                    Line(x.str("day"), 28, modifier = Modifier.width(p(96)))
                    WxIcon(wxOfTrmnl(x.optInt("icon")), 52)
                    Line(x.str("rain"), 22, RAINY, Modifier.weight(1f))
                    Line(x.str("hi"), 28)
                    Line(x.str("lo"), 28, DIM, Modifier.width(p(60)))
                }
            }
        }
    }
}
