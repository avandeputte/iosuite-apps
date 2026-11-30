package net.iothing.iowall.ui

import android.text.Html
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.iothing.iowall.WallModel
import net.iothing.iowall.str
import org.json.JSONObject
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/* The headlines: the newest articles of the feeds the person the tablet is signed in as follows on the start page (its
 * Feeds page, /api/news). The newest one large, the others down the side; a tap opens one to read, with a code to
 * take it along on a phone. Nothing is marked read from the wall: whoever reads here is not always the one who
 * follows. */

private fun ago(at: Long): String {
    val s = System.currentTimeMillis() / 1000 - at
    return when {
        at <= 0 -> ""
        s < 3600 -> "${(s / 60).coerceAtLeast(1)} min ago"
        s < 86_400 -> "${s / 3600} h ago"
        s < 2 * 86_400 -> "yesterday"
        else -> Instant.ofEpochSecond(at).atZone(zone()).format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
    }
}

private fun from(x: JSONObject): String = listOf(x.str("feed"), ago(x.optLong("at"))).filter(String::isNotEmpty).joinToString("  ·  ")

@Composable
private fun picture(model: WallModel, address: String): ImageBitmap? {
    val got by produceState<ImageBitmap?>(null, address) { value = model.picture(address) }
    return got
}

@Composable
fun NewsView(model: WallModel, now: ZonedDateTime, open: (Open) -> Unit) {
    val news by model.news.collectAsStateWithLifecycle()
    val why by model.newsWhy.collectAsStateWithLifecycle()
    ViewFrame("Headlines", now) {
        val lead = news.firstOrNull() ?: return@ViewFrame Message(why.ifEmpty { "Asking the start page…" })
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(p(24))) {
            // the newest, large
            Box(Modifier.weight(1.1f).fillMaxHeight().clip(RoundedCornerShape(p(22))).background(Color(0x73000000)).clickable { open(Open.Article(lead)) }) {
                picture(model, lead.str("image"))?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000), Color(0xF2000000))))
                    .padding(horizontal = p(24)).padding(top = p(70), bottom = p(20)), verticalArrangement = Arrangement.spacedBy(p(8))) {
                    Line(from(lead), 20, DIM)
                    Text(lead.str("title"), color = TEXT, fontSize = f(38), lineHeight = f(46), fontWeight = FontWeight.SemiBold, maxLines = 3,
                        overflow = TextOverflow.Ellipsis)
                    if (lead.str("text").isNotEmpty()) {
                        Text(lead.str("text"), color = DIM, fontSize = f(22), lineHeight = f(30), maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            // the others, down the side
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(p(10))) {
                items(news.drop(1), key = { it.optString("id") }) { x ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(p(16))).background(Color(0x73000000)).clickable { open(Open.Article(x)) }
                        .padding(p(10)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(14))) {
                        val address = x.str("image")
                        if (address.isNotEmpty()) {
                            Box(Modifier.size(p(120), p(84)).clip(RoundedCornerShape(p(10))).background(Color(0x33FFFFFF))) {
                                picture(model, address)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(p(4))) {
                            Text(x.str("title"), color = TEXT, fontSize = f(24), lineHeight = f(30), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Line(from(x), 18, DIM)
                        }
                    }
                }
            }
        }
    }
}

/** An article to read on the wall, as far as its feed gives it, and a code to go on with it on a phone. */
@Composable
fun ArticlePanel(model: WallModel, item: JSONObject, onClose: () -> Unit) {
    val id = item.optString("id")
    // the feed's text, as words: what the start page keeps is cleaned HTML, shown here without its pictures and links
    val text by produceState(item.str("text"), id) {
        val r = model.ask("/api/news/items/$id")
        val html = (if (r.status == 200) r.json() else null)?.str("html").orEmpty()
        if (html.isNotEmpty()) {
            val words = Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT).toString().replace("￼", "").replace(Regex("\n{3,}"), "\n\n").trim()
            if (words.length > value.length) value = words
        }
    }
    val link = item.str("link")
    Panel(item.str("feed").ifEmpty { "Headlines" }, onClose, width = 1100) {
        Text(item.str("title"), color = TEXT, fontSize = f(36), lineHeight = f(44), fontWeight = FontWeight.SemiBold)
        Line(listOf(ago(item.optLong("at")), item.str("author")).filter(String::isNotEmpty).joinToString("  ·  "), 22, DIM)
        picture(model, item.str("image"))?.let {
            Image(it, null, Modifier.fillMaxWidth().height(p(360)).clip(RoundedCornerShape(p(16))), contentScale = ContentScale.Crop)
        }
        Text(text.ifEmpty { "The feed gives only the headline." }, color = TEXT, fontSize = f(26), lineHeight = f(38))
        if (link.startsWith("http")) {
            Row(Modifier.padding(top = p(8)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(24))) {
                Qr(link, 170)
                Column(verticalArrangement = Arrangement.spacedBy(p(6))) {
                    Line("The whole article, on your phone", 26)
                    Line(link.substringAfter("://").substringBefore('/'), 22, DIM)
                }
            }
        }
    }
}
