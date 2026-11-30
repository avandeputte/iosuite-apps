package net.iothing.iowall.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.iothing.iowall.Feed
import net.iothing.iowall.VIEW_KINDS
import net.iothing.iowall.WallModel
import net.iothing.iowall.objects
import net.iothing.iowall.str
import org.json.JSONObject
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/* The views beside the wall, a swipe away, each over the wall's photo, darkened, and each using the whole screen: the
 * tablet's room (Home.kt), the month (Month.kt), today's tasks, health, the papers to renew, the weather with its rain
 * map (WeatherView.kt) and the headlines (News.kt). Not money: see VIEW_KINDS. Tasks, health and documents are the
 * start page's TRMNL screens (/api/trmnl/<screen>: the same data, already worded, as the person the tablet is signed
 * in as), as the firmware's ui_views.c draws them. */

private fun JSONObject.list(k: String): List<JSONObject> = optJSONArray(k).objects()

/** A view's frame: its name at the top left, what it offers beside it, the day and the time at the right, and the
 *  rest of the screen for what it shows. */
@Composable
fun ViewFrame(title: String, now: ZonedDateTime, actions: @Composable RowScope.() -> Unit = {}, content: @Composable BoxScope.() -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = p(48)).padding(top = p(18), bottom = p(44))) {
        Row(Modifier.fillMaxWidth().height(p(64)), verticalAlignment = Alignment.CenterVertically) {
            // a long name (a room's) is cut before it pushes the rest off the screen
            Text(title, Modifier.weight(1f, fill = false), color = TEXT, fontSize = f(46), fontWeight = FontWeight.Light, maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = TextStyle(shadow = SHADE))
            Row(Modifier.padding(horizontal = p(24)), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(p(10)), content = actions)
            Box(Modifier.weight(1f))
            Line(now.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)), 24, DIM, Modifier.padding(end = p(16)))
            Text(clockText(now.hour, now.minute), color = TEXT, fontSize = f(40), fontWeight = FontWeight.Light, maxLines = 1,
                style = TextStyle(shadow = SHADE))
        }
        Box(Modifier.fillMaxSize().padding(top = p(14)), content = content)
    }
}

@Composable
fun ViewPage(model: WallModel, key: String, now: ZonedDateTime, feed: Feed?, open: (Open) -> Unit) {
    val data by model.viewData.collectAsStateWithLifecycle()
    val whys by model.viewWhy.collectAsStateWithLifecycle()
    val d = data[key]
    when (key) {
        "home" -> HomeView(model, now, open)
        "calendar" -> CalendarView(model, feed, now, open)
        "weather" -> WeatherView(model, now)
        "news" -> NewsView(model, now, open)
        "tasks" -> TasksView(model, feed, d, now, open)
        else -> ViewFrame(VIEW_KINDS.firstOrNull { it.key == key }?.name ?: key, now) {
            when {
                d == null -> Message(whys[key] ?: "Asking the start page…")
                key == "health" -> HealthView(d)
                key == "docs" -> DocsView(d)
            }
        }
    }
}

@Composable
fun Message(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, Modifier.fillMaxWidth(0.75f).padding(bottom = p(80)), color = DIM, fontSize = f(30), lineHeight = f(40), textAlign = TextAlign.Center)
    }
}

@Composable
private fun More(n: Int) {
    if (n > 0) Line("+$n more", 22, DIM)
}

/** A dark sheet a view's part sits on, so it reads over any photo. */
@Composable
fun Sheet(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(p(22))).background(Color(0x73000000)).padding(horizontal = p(22), vertical = p(16))) { content() }
}

// ------------------------------------------------------------------ tasks: what is due today, to tick off

/** From the wall's own feed, so a tap ticks a task off; the start page's screen adds when each is due. Few tasks are
 *  written large: the list is as tall as the screen either way. */
@Composable
private fun TasksView(model: WallModel, feed: Feed?, d: JSONObject?, now: ZonedDateTime, open: (Open) -> Unit) {
    val ticked by model.ticked.collectAsStateWithLifecycle()
    val whenOf = d?.list("tasks").orEmpty().associate { it.str("title") to (it.str("when") to it.optBoolean("late")) }
    ViewFrame("Tasks", now, actions = { if (feed?.can?.addTask == true) Tab("+ Task", false) { open(Open.Add(null, false)) } }) {
        val tasks = feed?.tasks
        if (feed == null || tasks == null) return@ViewFrame Message(if (feed == null) "Asking the start page…" else "No tasks here (ioTask)")
        val left = tasks.count { it.id !in ticked }
        val size = when {
            tasks.size <= 5 -> 40
            tasks.size <= 8 -> 32
            else -> 26
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(p(28))) {
            Sheet(Modifier.weight(1f).fillMaxHeight()) {
                if (tasks.isEmpty()) {
                    Message("Nothing due today")
                } else {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(p(size / 4), if (tasks.size <= 8) Alignment.CenterVertically else Alignment.Top)) {
                        tasks.forEach { t ->
                            val done = t.id in ticked
                            val c = t.color?.let { Color(it) } ?: DIM
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(p(12))).clickable(enabled = !done) { model.taskDone(t) }.padding(vertical = p(size / 6)),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(size / 2))) {
                                Box(Modifier.size(p(size)).clip(CircleShape).background(if (done) c else Color.Transparent).padding(p(3)).clip(CircleShape)
                                    .background(if (done) c else Color(0x33FFFFFF)), contentAlignment = Alignment.Center) {
                                    if (done) Text("✓", color = Color.Black, fontSize = f(size * 2 / 3), fontWeight = FontWeight.Bold)
                                }
                                Line(t.title, size, if (done) DIM else if (t.late) RED else TEXT, Modifier.weight(1f))
                                whenOf[t.title]?.let { w -> Line(w.first, size * 2 / 3, if (w.second) RED else DIM) }
                            }
                        }
                        More(feed.tasksMore)
                    }
                }
            }
            // how the day stands
            Column(Modifier.width(p(300)).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(p(16), Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(left.toString(), color = TEXT, fontSize = f(150), fontWeight = FontWeight.Light, lineHeight = f(150), style = TextStyle(shadow = SHADE))
                Line(if (left == 1) "task left today" else "tasks left today", 26, DIM)
                if (feed.overdue > 0) Line("${feed.overdue} late", 28, RED)
                if (tasks.isNotEmpty() && left == 0) Line("All done", 28, SUNNY)
                if (feed.can.addTask) Btn("Add a task") { open(Open.Add(null, false)) }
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
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(p(28))) {
        Sheet(Modifier.weight(1f).fillMaxHeight()) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Text(d.str("steps"), color = TEXT, fontSize = f(120), fontWeight = FontWeight.Light, lineHeight = f(124), maxLines = 1)
                Line("steps today", 28, DIM)
                if (d.str("sleep").isNotEmpty()) {
                    Gap(36)
                    Text(d.str("sleep"), color = TEXT, fontSize = f(64), fontWeight = FontWeight.Light, lineHeight = f(70), maxLines = 1)
                    Line(if (d.str("in_bed").isNotEmpty()) "asleep, ${d.str("in_bed")} in bed" else "asleep", 26, DIM)
                }
            }
        }
        if (rings.isNotEmpty()) {
            Sheet(Modifier.weight(1f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                    rings.forEachIndexed { i, x ->
                        val c = RINGS[i % 3]
                        val pct = x.optInt("pct").coerceIn(0, 100)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(24))) {
                            Canvas(Modifier.size(p(124))) {
                                val w = size.minDimension * 0.14f
                                val inset = Offset(w / 2, w / 2)
                                val box = Size(size.width - w, size.height - w)
                                drawArc(c.copy(alpha = 0.25f), 0f, 360f, false, inset, box, style = Stroke(w))
                                drawArc(c, -90f, 3.6f * pct, false, inset, box, style = Stroke(w, cap = StrokeCap.Round))
                            }
                            Column {
                                Line(x.str("name"), 24, DIM)
                                val goal = x.str("goal")
                                Line("${x.str("value")}${if (goal.isNotEmpty()) " / $goal" else ""} ${x.str("unit")}", 32)
                            }
                        }
                    }
                }
            }
        }
        if (week.isNotEmpty()) {
            Sheet(Modifier.weight(1.2f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize()) {
                    Head("STEPS THIS WEEK")
                    Row(Modifier.fillMaxWidth().weight(1f).padding(top = p(14)), horizontalArrangement = Arrangement.SpaceBetween) {
                        week.forEach { x ->
                            val pct = x.optInt("pct").coerceIn(0, 100)
                            Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.weight(1f), contentAlignment = Alignment.BottomCenter) {
                                    Box(Modifier.width(p(40)).fillMaxHeight((pct / 100f).coerceAtLeast(0.02f)).clip(RoundedCornerShape(p(10)))
                                        .background(if (pct >= 100) RINGS[1] else Color(0xB3FFFFFF)))
                                }
                                Line(x.str("day"), 22, DIM, Modifier.padding(top = p(8)))
                            }
                        }
                    }
                    if (d.str("average").isNotEmpty()) Line("${d.str("average")} a day on average", 24, DIM, Modifier.padding(top = p(12)))
                }
            }
        }
    }
}

// ------------------------------------------------------------------ documents: the papers to renew

@Composable
private fun DocsView(d: JSONObject) {
    val items = d.list("items")
    if (items.isEmpty()) return Message("No papers to renew")
    val size = if (items.size <= 7) 34 else 28
    Sheet(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(p(size / 2), if (items.size <= 7) Alignment.CenterVertically else Alignment.Top)) {
            items.forEach { x ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(20))) {
                    Line(x.str("title"), size, modifier = Modifier.weight(1f))
                    Line(listOf(x.str("who"), x.str("kind")).filter(String::isNotEmpty).joinToString(" · "), size - 6, DIM, Modifier.width(p(300)))
                    Line(x.str("when"), size - 4, if (x.optBoolean("expired")) RED else TEXT, Modifier.width(p(260)))
                    Line(x.str("date"), size - 8, DIM, Modifier.width(p(170)))
                }
            }
            More(d.optInt("more"))
        }
    }
}
