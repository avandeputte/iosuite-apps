package net.iothing.iowall

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/** What anyone may fetch from the internet (a map's tiles, a record's sleeve): no sign-in goes with it, and nothing
 *  about the household but what the address itself says. Blocking: off the main thread. */
object Net {
    /** Where what does not change is kept (a map's tiles), set when the app starts. */
    @Volatile var kept: File? = null

    /** As [get], kept on the tablet for [days]: a map's tile is the same next week, and its makers ask not to be
     *  asked for it again and again. A copy too old is used when the internet gives none. */
    fun getKept(url: String, name: String, days: Int = 30): ByteArray? {
        val f = kept?.let { File(it, name) }
        if (f != null && f.isFile && System.currentTimeMillis() - f.lastModified() < days * 86_400_000L) runCatching { return f.readBytes() }
        val got = get(url)
        if (got != null && f != null) runCatching {
            f.parentFile?.mkdirs()
            f.writeBytes(got)
        }
        return got ?: f?.takeIf { it.isFile }?.let { runCatching { it.readBytes() }.getOrNull() }
    }

    fun get(url: String, timeout: Int = 10_000): ByteArray? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeout
            c.readTimeout = timeout
            c.setRequestProperty("User-Agent", "ioWall/${BuildConfig.VERSION_NAME} (Android wall display)")
            if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null
        } finally {
            c.disconnect()
        }
    }.getOrNull()
}

/** The rain of the last hour over the place the weather is for: a few pictures to show one after the other, and
 *  when each was (epoch seconds). */
class Radar(val frames: List<ImageBitmap>, val times: List<Long>)

/**
 * The rain map: RainViewer's radar pictures (rainviewer.com: free, no key) over OpenStreetMap's own map
 * (© OpenStreetMap contributors), drawn dark. Both come as square tiles of the world; the nine around the place are
 * put together and a square around the place is cut out of them. The services are told the tiles, so roughly the
 * region, and nothing else. The map's nine tiles are fetched once and kept a month (OpenStreetMap's tile servers are
 * run on donations: an app says who it is and does not ask twice); the rain's are asked each time.
 */
object RainMap {
    private const val ZOOM = 7          // as far in as the radar pictures go
    // OpenStreetMap's map is a light one; under the rain it is drawn dark: its grey turned over and dimmed, a little
    // blue in it (land nearly black, names and roads light)
    private val DARK = Paint().apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            -0.164f, -0.323f, -0.063f, 0f, 150f,
            -0.164f, -0.323f, -0.063f, 0f, 156f,
            -0.164f, -0.323f, -0.063f, 0f, 166f,
            0f, 0f, 0f, 1f, 0f)))
    }
    private const val TILE = 256
    const val SIZE = 512                // the picture's side

    fun build(lat: Double, lon: Double): Radar? {
        val index = Net.get("https://api.rainviewer.com/public/weather-maps.json")?.let { runCatching { JSONObject(String(it)) }.getOrNull() } ?: return null
        val host = index.optString("host").ifEmpty { "https://tilecache.rainviewer.com" }
        val past = index.optJSONObject("radar")?.optJSONArray("past").objects().takeLast(6)
        if (past.isEmpty()) return null
        // where the place is among the tiles
        val n = 1 shl ZOOM
        val fx = (lon + 180.0) / 360.0 * n
        val rad = Math.toRadians(lat.coerceIn(-85.0, 85.0))
        val fy = (1.0 - ln(tan(rad) + 1 / cos(rad)) / PI) / 2.0 * n
        val x0 = floor(fx - 1.0).toInt()
        val y0 = floor(fy - 1.0).toInt()
        val left = ((fx - x0) * TILE).toInt() - SIZE / 2
        val top = ((fy - y0) * TILE).toInt() - SIZE / 2

        fun tiles(into: Bitmap, paint: Paint?, fetch: (Int, Int) -> ByteArray?): Int {
            val canvas = Canvas(into)
            var drawn = 0
            for (dy in 0..2) for (dx in 0..2) {
                val y = y0 + dy
                if (y < 0 || y >= n) continue
                val bytes = fetch(((x0 + dx) % n + n) % n, y) ?: continue
                val tile = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
                canvas.drawBitmap(tile, null, android.graphics.Rect(dx * TILE, dy * TILE, (dx + 1) * TILE, (dy + 1) * TILE), paint)
                drawn++
            }
            return drawn
        }

        val map = Bitmap.createBitmap(3 * TILE, 3 * TILE, Bitmap.Config.ARGB_8888)
        map.eraseColor(0xFF10151D.toInt())
        tiles(map, DARK, { x, y -> Net.getKept("https://tile.openstreetmap.org/$ZOOM/$x/$y.png", "map/$ZOOM-$x-$y.png") })
        val rain = Paint().apply { alpha = 215 }
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        val frames = ArrayList<ImageBitmap>()
        val times = ArrayList<Long>()
        for (f in past) {
            val path = f.optString("path")
            if (path.isEmpty()) continue
            val all = map.copy(Bitmap.Config.ARGB_8888, true)
            if (tiles(all, rain) { x, y -> Net.get("$host$path/$TILE/$ZOOM/$x/$y/2/1_1.png") } == 0) continue
            val cut = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
            Canvas(cut).apply {
                drawBitmap(all, -left.coerceIn(0, 3 * TILE - SIZE).toFloat(), -top.coerceIn(0, 3 * TILE - SIZE).toFloat(), null)
                dot.color = 0xFFFFFFFF.toInt()
                drawCircle(SIZE / 2f, SIZE / 2f, 8f, dot)
                dot.color = 0xFF5B9DFF.toInt()
                drawCircle(SIZE / 2f, SIZE / 2f, 5f, dot)
            }
            frames.add(cut.asImageBitmap())
            times.add(f.optLong("time"))
        }
        return if (frames.isEmpty()) null else Radar(frames, times)
    }
}
