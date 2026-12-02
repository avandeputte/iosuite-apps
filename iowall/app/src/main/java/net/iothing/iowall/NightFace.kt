package net.iothing.iowall

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface

/**
 * The clock of a dark room: the hour and the minute in heavy round digits as wide as the screen, standing so close
 * that they run into one another, darker where they do, with the two dots of the colon laid over them. The digits are
 * Nunito Black (SIL Open Font License, licenses/Nunito-OFL.txt), of which the app carries only the ten digits.
 */
object NightFace {
    /** Blue, and not bright: it is looked at in the dark, at the screen's lowest brightness. */
    const val DIGIT = 0xFF2E6ECD.toInt()
    const val WHERE_THEY_MEET = 0xFF16429A.toInt()
    const val DOT = 0xFF98A4C4.toInt()

    private const val CLOSE = 0.16f    // how far a digit runs into the one before it, of its own width
    private var face: Typeface? = null

    fun init(assets: AssetManager) {
        face = runCatching { Typeface.createFromAsset(assets, "nunito-black-digits.ttf") }.getOrNull()
    }

    /** "13" and "45", or "1" and "45" on a clock of twelve hours: a clock this size says no AM or PM. */
    fun parts(hour: Int, minute: Int, clock24: Boolean): Pair<String, String> =
        (if (clock24) hour else if (hour % 12 == 0) 12 else hour % 12).toString() to "%02d".format(minute)

    /** The digits drawn into a picture of [w] by [h]: as large as it has room for, in its middle. */
    fun draw(w: Int, h: Int, hour: Int, minute: Int, clock24: Boolean): Bitmap {
        val bm = Bitmap.createBitmap(w.coerceAtLeast(8), h.coerceAtLeast(8), Bitmap.Config.ARGB_8888)
        val (hours, minutes) = parts(hour, minute, clock24)
        val text = hours + minutes
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = face ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 1000f
        }
        // at a size of 1000: where each digit starts, how wide the row is, how high a digit stands
        fun row(): Pair<FloatArray, Float> {
            val at = FloatArray(text.length)
            var x = 0f
            var end = 0f
            for (i in text.indices) {
                val wide = paint.measureText(text, i, i + 1)
                if (i > 0) x -= wide * CLOSE
                at[i] = x
                end = x + wide
                x = end
            }
            return at to end
        }
        val box = Rect()
        paint.getTextBounds("0", 0, 1, box)
        val (at1000, wide1000) = row()
        val size = 1000f * minOf(w * 0.95f / wide1000, h * 0.94f / box.height())
        paint.textSize = size
        val k = size / 1000f
        val left = (w - wide1000 * k) / 2f
        val high = box.height() * k
        val base = (h + high) / 2f - box.bottom * k

        val c = Canvas(bm)
        val shapes = text.indices.map { i -> Path().also { paint.getTextPath(text, i, i + 1, left + at1000[i] * k, base, it) } }
        paint.color = DIGIT
        shapes.forEach { c.drawPath(it, paint) }
        paint.color = WHERE_THEY_MEET
        for (i in 1 until shapes.size) {
            val both = Path()
            if (both.op(shapes[i - 1], shapes[i], Path.Op.INTERSECT)) c.drawPath(both, paint)
        }
        // the colon: where the hour's last digit meets the minute's first
        val n = hours.length
        val seam = left + (at1000[n] + paint.measureText(text, n, n + 1) / k * CLOSE / 2f) * k
        val r = size * 0.058f
        paint.color = DOT
        c.drawCircle(seam, base - high * 0.70f, r, paint)
        c.drawCircle(seam, base - high * 0.27f, r, paint)
        return bm
    }
}
