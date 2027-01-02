package gr.addressai

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import gr.addressai.engine.*

/**
 * PaddleOCR reads the whole photo and locates the address rows. Tesseract then reads only that
 * strip, away from the background and the order items, as an independent second opinion.
 */
object Scanner {
    /** [strip] is the part of the photo the address was read from, shown for comparison. */
    data class Scan(val address: Extraction, val strip: Bitmap)

    fun scan(context: Context, uri: Uri): Scan = read(context, Ocr.load(context, uri))

    fun read(context: Context, photo: Bitmap): Scan {
        // a failure of one engine must not stop the other
        val paddle = runCatching { Paddle(context).use { it.read(photo) } }.getOrNull()
        val strip = paddle?.let { addressStrip(photo, it.words) } ?: photo
        val input = Ocr.prepare(strip.copy(Bitmap.Config.ARGB_8888, false))
        val second = runCatching { Ocr.recognize(context, input).text }.getOrDefault("")
        input.recycle()
        return Scan(Extraction.of(paddle?.text.orEmpty(), second), strip)
    }

    /** Full-width band from the ΔΙΕΥΘ row to the ΠΕΡΙΟΧΗ row, with a margin. */
    private fun addressStrip(photo: Bitmap, words: List<Word>): Bitmap? {
        val rows = Rows.rows(words)
        fun line(row: List<Word>) = row.joinToString(" ") { it.text }
        val street = rows.firstOrNull { AddressParser.isStreetRow(line(it)) } ?: return null
        val height = street.maxOf { it.bottom } - street.minOf { it.top }
        val area = rows.firstOrNull { AddressParser.isAreaRow(line(it)) }
        val top = (street.minOf { it.top } - height).coerceAtLeast(0)
        var bottom = street.maxOf { it.bottom } + height
        if (area != null) bottom = maxOf(bottom, area.maxOf { it.bottom } + height / 2)
        bottom = bottom.coerceAtMost(photo.height)
        if (bottom - top < 10) return null
        return Bitmap.createBitmap(photo, 0, top, photo.width, bottom - top)
    }
}
