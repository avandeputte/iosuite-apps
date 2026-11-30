package net.iothing.iowall.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import net.iothing.iowall.Radar
import net.iothing.iowall.WallModel
import net.iothing.iowall.objects
import net.iothing.iowall.str
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/* The weather on the whole screen, from the start page's own weather (/api/weather): now, with what it feels like and
 * the day's facts; the next twelve hours as a line; the coming days with how far each one's temperature goes; the
 * warnings in force; and the rain of the last hour as a moving map (Net.kt: RainMap). */

private fun JSONObject.dbl(k: String): Double? = (opt(k) as? Number)?.toDouble()

/** A temperature the start page gives in °C, in the household's unit. */
private fun deg(c: Double?, imperial: Boolean): Int? = c?.let { (if (imperial) it * 9 / 5 + 32 else it).roundToInt() }

/** Of the two a reading comes in. */
private fun JSONObject.either(k: String, imperial: Boolean): Double? = optJSONObject(k)?.dbl(if (imperial) "imperial" else "metric")

private fun epoch(iso: String): Long? = runCatching { OffsetDateTime.parse(iso).toEpochSecond() }.getOrNull()

private fun uvWord(n: Int) = when {
    n <= 2 -> "low"
    n <= 5 -> "moderate"
    n <= 7 -> "high"
    n <= 10 -> "very high"
    else -> "extreme"
}

@Composable
fun WeatherView(model: WallModel, now: ZonedDateTime) {
    val weather by model.weather.collectAsStateWithLifecycle()
    val radar by model.radar.collectAsStateWithLifecycle()
    val w = weather
    ViewFrame("Weather", now) {
        if (w == null) return@ViewFrame Message("Asking the start page…")
        val cur = w.optJSONObject("current") ?: return@ViewFrame Message("Asking the start page…")
        val imperial = w.optString("units") == "imperial"
        val days = w.optJSONObject("forecast")?.optJSONArray("days").objects()
        val hours = w.optJSONArray("hourly").objects()
        val first = days.firstOrNull()
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(p(24))) {
            // now, and the day's facts
            Column(Modifier.width(p(400)).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(p(10))) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(18))) {
                    WxIcon(wxOfAccu(cur.optInt("icon"), cur.opt("isDay") != false), 120)
                    Text(tempText(cur.either("temp", imperial)?.roundToInt()), color = TEXT, fontSize = f(120), fontWeight = FontWeight.Light,
                        lineHeight = f(124), maxLines = 1, style = TextStyle(shadow = SHADE))
                }
                Line(cur.str("text"), 32)
                Line(listOf(town(w.str("location")),
                    cur.either("feels", imperial)?.let { "feels like ${it.roundToInt()}°" }.orEmpty()).filter(String::isNotEmpty).joinToString("  ·  "), 24, DIM)
                val wind = cur.either("wind", imperial)?.let { "${it.roundToInt()} ${if (imperial) "mph" else "km/h"}" }
                val air = first?.optJSONObject("air")?.str("category").orEmpty()
                val facts = listOf(
                    "High" to tempText(deg(first?.dbl("max"), imperial)), "Low" to tempText(deg(first?.dbl("min"), imperial)),
                    "Wind" to (wind ?: "–"), "Humidity" to (cur.dbl("humidity")?.let { "${it.roundToInt()}%" } ?: "–"),
                    "UV" to (cur.dbl("uv")?.roundToInt()?.let { "$it, ${uvWord(it)}" } ?: "–"), "Air" to air.ifEmpty { "–" },
                    "Sunrise" to (epoch(first?.str("sunrise").orEmpty())?.let { timeText(it) } ?: "–"),
                    "Sunset" to (epoch(first?.str("sunset").orEmpty())?.let { timeText(it) } ?: "–"),
                )
                Column(Modifier.fillMaxWidth().weight(1f).padding(top = p(6)), verticalArrangement = Arrangement.spacedBy(p(10))) {
                    facts.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(p(10))) {
                            pair.forEach { (name, value) ->
                                Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(p(16))).background(Color(0x73000000))
                                    .padding(horizontal = p(16)), verticalArrangement = Arrangement.Center) {
                                    Line(name.uppercase(), 15, DIM, weight = FontWeight.Bold)
                                    Line(value, 26)
                                }
                            }
                        }
                    }
                }
            }
            // the coming hours, the coming days, the rain
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(p(14))) {
                val warnings = w.optJSONObject("warnings")?.optJSONArray("items").objects()
                val headline = w.optJSONObject("forecast")?.str("headline").orEmpty()
                if (warnings.isNotEmpty()) {
                    Line("⚠  " + warnings.take(2).joinToString("  ·  ") { it.str("event") }, 24, RED, weight = FontWeight.SemiBold)
                } else if (headline.isNotEmpty()) {
                    Line(headline, 24, RAINY)
                }
                if (hours.isNotEmpty()) {
                    Sheet(Modifier.fillMaxWidth().weight(1f)) { Hours(hours, imperial) }
                }
                Row(Modifier.fillMaxWidth().height(p(268)), horizontalArrangement = Arrangement.spacedBy(p(14))) {
                    Sheet(Modifier.weight(1f).fillMaxHeight()) { Days(days, imperial, wide = radar == null) }
                    radar?.let { RainCard(it) }
                }
            }
        }
    }
}

/** The next hours: the temperature as a line with each hour's reading on it, the chance of rain as bars under it, and
 *  under those the sky and the hour. */
@Composable
private fun Hours(hours: List<JSONObject>, imperial: Boolean) {
    val temps = hours.map { deg(it.dbl("temp"), imperial) }
    val known = temps.filterNotNull()
    if (known.isEmpty()) return
    val low = known.min()
    val span = (known.max() - low).coerceAtLeast(1).toFloat()
    val unit = LocalUnit.current
    Column(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            fun px(n: Float) = (n * unit).dp.toPx()
            val step = size.width / hours.size
            val top = px(40f)
            val bottom = size.height - px(26f)
            val at = temps.mapIndexedNotNull { i, t -> t?.let { Offset(step * (i + 0.5f), bottom - (it - low) / span * (bottom - top)) to it } }
            // the chance of rain, from the bottom up
            hours.forEachIndexed { i, h ->
                val rain = h.optInt("rain")
                if (rain >= 10) {
                    val tall = (size.height - top) * rain / 100f * 0.55f
                    drawRoundRect(RAINY.copy(alpha = 0.32f), Offset(step * i + step * 0.22f, size.height - tall), Size(step * 0.56f, tall),
                        CornerRadius(px(6f), px(6f)))
                }
            }
            if (at.size > 1) {
                val line = Path()
                at.forEachIndexed { i, (o, _) -> if (i == 0) line.moveTo(o.x, o.y) else line.lineTo(o.x, o.y) }
                drawPath(line, SUNNY, style = Stroke(px(4f), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = android.graphics.Paint.Align.CENTER
                color = android.graphics.Color.WHITE
                textSize = px(24f)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setShadowLayer(px(4f), 0f, px(1f), 0xB3000000.toInt())
            }
            at.forEach { (o, t) ->
                drawCircle(SUNNY, px(6f), o)
                drawContext.canvas.nativeCanvas.drawText("$t°", o.x, o.y - px(14f), paint)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = p(4))) {
            hours.forEach { h ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val rain = h.optInt("rain")
                    Line(if (rain >= 10) "$rain%" else "", 15, RAINY)
                    WxIcon(wxOfAccu(h.optInt("icon"), true), 30)
                    Line(epoch(h.str("t"))?.let { hourText(it) }.orEmpty(), 16, DIM)
                }
            }
        }
    }
}

/** The coming days: the sky, the chance of rain, and how far the day's temperature goes within the week's. */
@Composable
private fun Days(days: List<JSONObject>, imperial: Boolean, wide: Boolean) {
    val lows = days.mapNotNull { deg(it.dbl("min"), imperial) }
    val highs = days.mapNotNull { deg(it.dbl("max"), imperial) }
    if (lows.isEmpty() || highs.isEmpty()) return
    val bottom = lows.min()
    val span = (highs.max() - bottom).coerceAtLeast(1).toFloat()
    Column(Modifier.fillMaxSize()) {
        days.forEachIndexed { i, d ->
            val lo = deg(d.dbl("min"), imperial)
            val hi = deg(d.dbl("max"), imperial)
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(12))) {
                Line(if (i == 0) "Today" else dayOf(d.str("date"))?.format(DateTimeFormatter.ofPattern("EEE", Locale.US)).orEmpty(), 24,
                    modifier = Modifier.width(p(78)), weight = FontWeight.Medium)
                WxIcon(wxOfAccu(d.optInt("icon"), true), 36)
                val rain = d.optInt("rain")
                Line(if (rain >= 20) "$rain%" else "", 18, RAINY, Modifier.width(p(48)))
                if (wide) Line(d.str("text"), 20, DIM, Modifier.weight(1f))
                Line(tempText(lo), 24, DIM, Modifier.width(p(48)), align = TextAlign.End)
                Canvas(Modifier.weight(1f).height(p(10))) {
                    val r = CornerRadius(size.height / 2, size.height / 2)
                    drawRoundRect(Color(0x33FFFFFF), cornerRadius = r)
                    if (lo != null && hi != null) {
                        val from = (lo - bottom) / span * size.width
                        val to = ((hi - bottom) / span * size.width).coerceAtLeast(from + size.height)
                        drawRoundRect(Brush.horizontalGradient(listOf(RAINY, SUNNY), startX = 0f, endX = size.width), Offset(from, 0f),
                            Size(to - from, size.height), r)
                    }
                }
                Line(tempText(hi), 24, modifier = Modifier.width(p(48)))
            }
        }
    }
}

/** The rain of the last hour, one picture after the other, and who the map is by. */
@Composable
private fun RainCard(r: Radar) {
    var i by remember(r) { mutableIntStateOf(r.frames.size - 1) }
    LaunchedEffect(r) {
        while (true) {
            delay(if (i >= r.frames.size - 1) 2500 else 600)   // the newest one stays longest
            i = (i + 1) % r.frames.size
        }
    }
    val at = i.coerceIn(0, r.frames.size - 1)
    Box(Modifier.fillMaxHeight().aspectRatio(1f).clip(RoundedCornerShape(p(22))).background(Color(0xFF10151D))) {
        Image(r.frames[at], "The rain of the last hour", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Row(Modifier.align(Alignment.TopStart).padding(p(10)).clip(RoundedCornerShape(50)).background(Color(0xB3000000)).padding(horizontal = p(12), vertical = p(4)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(8))) {
            Line("Rain  ·  ${timeText(r.times.getOrElse(at) { 0L })}", 18)
            r.frames.indices.forEach { n -> Box(Modifier.size(p(6)).clip(CircleShape).background(if (n == at) TEXT else Color(0x66FFFFFF))) }
        }
        Text("© OpenStreetMap contributors © CARTO · RainViewer", Modifier.align(Alignment.BottomEnd).background(Color(0x99000000)).padding(horizontal = p(8), vertical = p(2)),
            color = DIM, fontSize = f(11), lineHeight = f(14), maxLines = 1)
    }
}
