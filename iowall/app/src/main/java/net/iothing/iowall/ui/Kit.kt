package net.iothing.iowall.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dehaze
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbCloudy
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import net.iothing.iowall.Prefs
import net.iothing.iowall.Who
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as DayStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/* The screens are laid out for 1280 across, as the firmware's are (wall.h: P()); U brings a size to this tablet's
 * screen, whatever its width and density, so the wall looks the same on every tablet. */
val LocalUnit = compositionLocalOf { 1f }   // dp per design pixel

@Composable fun p(n: Int): Dp = (n * LocalUnit.current).dp
@Composable fun p(n: Float): Dp = (n * LocalUnit.current).dp

/** A font size in design pixels. Not scaled by the tablet's font setting: the wall is read from across the room. */
@Composable fun f(n: Int): TextUnit = with(LocalDensity.current) { (n * LocalUnit.current).dp.toSp() }

val TEXT = Color.White
val DIM = Color(0xFFD0D5DE)
val RED = Color(0xFFFF7A6E)
val SUNNY = Color(0xFFFFD36B)
val RAINY = Color(0xFF9FD0FF)
val CARD = Color(0xFF1B2533)
val CARD2 = Color(0xFF263345)
val ACCENT = Color(0xFF5B9DFF)

/** A soft dark edge around the wall's text, so it reads over whatever the photo has behind it. */
val SHADE = Shadow(Color(0xB3000000), Offset(0f, 1f), 8f)

/** One line, cut with "…". */
@Composable
fun Line(text: String, size: Int, color: Color = TEXT, modifier: Modifier = Modifier, weight: FontWeight = FontWeight.Normal,
         align: TextAlign? = null) {
    Text(text, modifier, color = color, fontSize = f(size), fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis,
        lineHeight = f(size + size / 4), textAlign = align, style = TextStyle(shadow = SHADE))
}

@Composable
fun Head(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(top = p(8), bottom = p(2)), color = DIM, fontSize = f(20), fontWeight = FontWeight.Bold,
        letterSpacing = f(2), maxLines = 1, style = TextStyle(shadow = SHADE))
}

// ------------------------------------------------------------------ words for times and days

fun zone(): ZoneId = runCatching { ZoneId.of(Prefs.tz.ifEmpty { ZoneId.systemDefault().id }) }.getOrDefault(ZoneId.systemDefault())

fun clockText(hour: Int, minute: Int): String =
    if (Prefs.clock24) "%d:%02d".format(hour, minute)
    else "%d:%02d %s".format(if (hour % 12 == 0) 12 else hour % 12, minute, if (hour < 12) "AM" else "PM")

fun timeText(epoch: Long): String = Instant.ofEpochSecond(epoch).atZone(zone()).let { clockText(it.hour, it.minute) }

fun hourText(epoch: Long): String = Instant.ofEpochSecond(epoch).atZone(zone()).let {
    if (Prefs.clock24) "${it.hour}:00" else "${if (it.hour % 12 == 0) 12 else it.hour % 12} ${if (it.hour < 12) "AM" else "PM"}"
}

fun dayOf(date: String): LocalDate? = runCatching { LocalDate.parse(date) }.getOrNull()

/** "Today", "Tomorrow", "Wednesday", "Wed 9 December". */
fun dayHead(date: String): String {
    val d = dayOf(date) ?: return date
    val n = ChronoUnit.DAYS.between(LocalDate.now(zone()), d).toInt()
    return when {
        n == 0 -> "Today"
        n == 1 -> "Tomorrow"
        n in 2..6 -> d.dayOfWeek.getDisplayName(DayStyle.FULL, Locale.US)
        else -> d.format(DateTimeFormatter.ofPattern("EEE d MMMM", Locale.US))
    }
}

fun tempText(t: Int?): String = if (t == null) "–" else "$t°"

/** "Pittsburgh" of "Pittsburgh, Pennsylvania, United States". */
fun town(place: String): String = place.substringBefore(',').trim()

/** The place without what follows " - " (a branch, a town). */
fun shortPlace(place: String): String = place.indexOf(" - ").let { if (it > 0) place.substring(0, it) else place }

// ------------------------------------------------------------------ who an event is for

/** A badge for each member of the family an event is for, in their colour: the name while they are few, the initial
 *  from four on. A wall in the living room is everyone's: "PTO" alone does not say whose. */
@Composable
fun Badges(who: List<Who>, size: Int = 18) {
    if (who.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(p(6)), verticalAlignment = Alignment.CenterVertically) {
        who.take(6).forEach { w ->
            val c = w.color?.let { Color(it) } ?: ACCENT
            val dark = (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue) > 0.6f
            val name = w.name.trim().substringBefore(' ')
            Text(if (who.size > 3) name.take(1).uppercase() else name,
                Modifier.clip(RoundedCornerShape(50)).background(c).padding(horizontal = p(size * 0.55f), vertical = p(size * 0.12f)),
                color = if (dark) Color(0xFF14181F) else Color.White, fontSize = f(size), fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

// ------------------------------------------------------------------ the weather's pictures

enum class Wx { SUN, MOON, CLOUD, PARTLY_DAY, PARTLY_NIGHT, RAIN, THUNDER, SNOW, FOG, WIND, SLEET }

/** AccuWeather's icon numbers, as the firmware's icon_for_accuweather. */
fun wxOfAccu(n: Int, day: Boolean): Wx = when (n) {
    1, 2, 30 -> Wx.SUN
    3, 4, 5, 6 -> Wx.PARTLY_DAY
    7, 8 -> Wx.CLOUD
    11 -> Wx.FOG
    12, 13, 14, 18, 39, 40 -> Wx.RAIN
    15, 16, 17, 41, 42 -> Wx.THUNDER
    19, 20, 21, 22, 23, 31, 43, 44 -> Wx.SNOW
    24, 25, 26, 29 -> Wx.SLEET
    32 -> Wx.WIND
    33, 34 -> Wx.MOON
    35, 36, 37, 38 -> Wx.PARTLY_NIGHT
    else -> if (day) Wx.SUN else Wx.MOON
}

/** The start page names a TRMNL glyph by its place in its own list (iostart trmnl.py: WX). */
fun wxOfTrmnl(n: Int): Wx = listOf(Wx.SUN, Wx.MOON, Wx.CLOUD, Wx.PARTLY_DAY, Wx.PARTLY_NIGHT, Wx.RAIN, Wx.THUNDER, Wx.SNOW,
    Wx.FOG, Wx.WIND, Wx.SUN).getOrElse(n) { Wx.CLOUD }

@Composable
fun WxIcon(k: Wx, size: Int, modifier: Modifier = Modifier) {
    val (v: ImageVector, c: Color) = when (k) {
        Wx.SUN -> Icons.Filled.WbSunny to SUNNY
        Wx.MOON -> Icons.Filled.NightsStay to Color(0xFFD9DEEA)
        Wx.CLOUD -> Icons.Filled.Cloud to Color(0xFFD9DEEA)
        Wx.PARTLY_DAY -> Icons.Filled.WbCloudy to Color(0xFFFFE3A0)
        Wx.PARTLY_NIGHT -> Icons.Filled.WbCloudy to Color(0xFFB9C3DA)
        Wx.RAIN -> Icons.Filled.WaterDrop to RAINY
        Wx.THUNDER -> Icons.Filled.Thunderstorm to SUNNY
        Wx.SNOW -> Icons.Filled.AcUnit to Color.White
        Wx.FOG -> Icons.Filled.Dehaze to DIM
        Wx.WIND -> Icons.Filled.Air to DIM
        Wx.SLEET -> Icons.Filled.Grain to RAINY
    }
    Icon(v, null, modifier.size(p(size)), tint = c)
}

// ------------------------------------------------------------------ a panel over the wall

/** What scrolls fades out at the bottom, which says there is more under it (give the list that much room at its end). */
fun Modifier.fadeBottom(from: Float = 0.88f): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(from to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
    }

/** A card in the middle of the screen, the wall darkened behind it; a tap outside or Back closes it. */
@Composable
fun Panel(title: String, onClose: () -> Unit, width: Int = 760, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    Box(
        Modifier.fillMaxSize().background(Color(0xB0000000)).clickable(indication = null, interactionSource = null, onClick = onClose)
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(p(width)).fillMaxHeight(0.86f).clip(RoundedCornerShape(p(24))).background(CARD)
                .clickable(indication = null, interactionSource = null) {}.padding(p(28)),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Line(title, 36, modifier = Modifier.weight(1f), weight = FontWeight.SemiBold)
                Icon(Icons.Filled.Close, "Close", Modifier.size(p(52)).clip(RoundedCornerShape(50)).clickable(onClick = onClose).padding(p(8)), tint = DIM)
            }
            // what scrolls fades out at an edge that has more beyond it
            val scroll = rememberScrollState()
            Box(Modifier.fillMaxWidth().weight(1f).padding(top = p(8))) {
                Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(vertical = p(8)),
                    verticalArrangement = Arrangement.spacedBy(p(12)), content = content)
                if (scroll.canScrollBackward) {
                    Box(Modifier.fillMaxWidth().height(p(36)).align(Alignment.TopCenter).background(Brush.verticalGradient(listOf(CARD, Color.Transparent))))
                }
                if (scroll.canScrollForward) {
                    Box(Modifier.fillMaxWidth().height(p(56)).align(Alignment.BottomCenter).background(Brush.verticalGradient(listOf(Color.Transparent, CARD))),
                        contentAlignment = Alignment.BottomCenter) { Line("⌄", 30, DIM) }
                }
            }
        }
    }
}

/** A button of the panels. */
@Composable
fun Btn(text: String, modifier: Modifier = Modifier, on: Boolean = false, color: Color? = null, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(p(14))).background(color ?: if (on) ACCENT else CARD2).clickable(onClick = onClick)
            .padding(horizontal = p(22), vertical = p(14)),
        contentAlignment = Alignment.Center,
    ) { Line(text, 26, weight = if (on) FontWeight.SemiBold else FontWeight.Normal) }
}

/** A settings row: its name left, what sets it right. */
@Composable
fun SetRow(name: String, note: String = "", right: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = p(4)), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = p(16))) {
            Line(name, 26)
            if (note.isNotEmpty()) Text(note, color = DIM, fontSize = f(20), lineHeight = f(26))
        }
        right()
    }
}

/** − value + */
@Composable
fun Stepper(text: String, onLess: () -> Unit, onMore: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
        Btn("−", onClick = onLess)
        Line(text, 26, modifier = Modifier.width(p(120)), align = TextAlign.Center)
        Btn("+", onClick = onMore)
    }
}
