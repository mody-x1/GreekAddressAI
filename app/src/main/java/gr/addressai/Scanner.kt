package gr.addressai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import gr.addressai.engine.*

/** One photo, two independent engines, one comparison. Retries once with a sharper picture. */
object Scanner {
    data class Scan(val reading: Reading, val paddle: String, val tesseract: String)

    fun scan(context: Context, uri: Uri): Scan {
        val original = Ocr.load(context, uri)
        try {
            val first = once(context, original)
            if (first.reading.agreed) return first
            val sharper = sharpen(original)
            val second = once(context, sharper)
            sharper.recycle()
            return if (rank(second) > rank(first)) second else first
        } finally {
            original.recycle()
        }
    }

    private fun rank(s: Scan) = (if (s.reading.agreed) 1000 else 0) + s.reading.address.confidence

    fun once(context: Context, image: Bitmap): Scan {
        // a failure of one engine must not stop the other; agreement is then impossible
        val paddle = runCatching { Paddle(context).use { it.read(image) }.text }.getOrDefault("")
        val input = Ocr.prepare(image.copy(Bitmap.Config.ARGB_8888, false))
        val tesseract = runCatching { Ocr.recognize(context, input).text }.getOrDefault("")
        input.recycle()
        return Scan(Consensus.combine(AddressParser.parse(paddle), AddressParser.parse(tesseract)), paddle, tesseract)
    }

    /** Stronger contrast, then a light sharpening. Size is kept. */
    private fun sharpen(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val grey = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val matrix = ColorMatrix().apply { setSaturation(0f) }
        matrix.postConcat(ColorMatrix(floatArrayOf(
            1.25f, 0f, 0f, 0f, -20f, 0f, 1.25f, 0f, 0f, -20f, 0f, 0f, 1.25f, 0f, -20f, 0f, 0f, 0f, 1f, 0f)))
        Canvas(grey).drawBitmap(source, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) })
        val pixels = IntArray(w * h).also { grey.getPixels(it, 0, w, 0, 0, w, h) }
        val out = pixels.copyOf()
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val v = (2 * (pixels[i] and 255) - ((pixels[i - 1] and 255) + (pixels[i + 1] and 255) +
                (pixels[i - w] and 255) + (pixels[i + w] and 255)) / 4).coerceIn(0, 255)
            out[i] = (255 shl 24) or (v shl 16) or (v shl 8) or v
        }
        grey.setPixels(out, 0, w, 0, 0, w, h)
        return grey
    }
}
