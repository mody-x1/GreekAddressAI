package gr.addressai

import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.googlecode.tesseract.android.TessBaseAPI
import gr.addressai.engine.Rows
import gr.addressai.engine.Word
import java.io.File

/** On-device OCR. The image never leaves the phone. */
object Ocr {
    fun read(context: Context, uri: Uri, top: Float = 0f, bottom: Float = 1f): Pair<String, Int> {
        val bitmap = cut(load(context, uri), top, bottom)
        val tess = TessBaseAPI()
        try {
            val dir = File(context.filesDir, "tessdata").apply { mkdirs() }
            for (name in listOf("ell.traineddata")) {
                val out = File(dir, name)
                if (!out.exists()) {
                    val part = File(dir, "$name.part")
                    context.assets.open("tessdata/$name").use { i -> part.outputStream().use { i.copyTo(it) } }
                    check(part.renameTo(out))
                }
            }
            // Greek only: with English loaded too, Greek words could come out as Latin letters
            check(tess.init(context.filesDir.absolutePath, "ell")) { "OCR init failed" }
            tess.setImage(bitmap)
            val plain = tess.getUTF8Text().orEmpty().trim()
            val text = Rows.build(words(tess)).ifBlank { plain }
            return text to tess.meanConfidence()
        } finally {
            tess.recycle()
            bitmap.recycle()
        }
    }

    private fun words(tess: TessBaseAPI): List<Word> {
        val level = TessBaseAPI.PageIteratorLevel.RIL_WORD
        val iterator = tess.resultIterator ?: return emptyList()
        val words = mutableListOf<Word>()
        try {
            iterator.begin()
            do {
                val text = iterator.getUTF8Text(level) ?: continue
                val box = iterator.getBoundingRect(level)
                words += Word(text, box.left, box.top, box.right, box.bottom)
            } while (iterator.next(level))
        } finally {
            iterator.delete()
        }
        return words
    }

    /** Keep only the chosen horizontal band and enlarge it so small letters are readable. */
    private fun cut(full: Bitmap, top: Float, bottom: Float): Bitmap {
        val y = (full.height * top).toInt().coerceIn(0, full.height - 1)
        val height = (full.height * (bottom - top)).toInt().coerceIn(1, full.height - y)
        if (height == full.height) return full
        val band = Bitmap.createBitmap(full, 0, y, full.width, height)
        val scale = (2200f / band.width).coerceIn(1f, 2.5f)
        val result = Bitmap.createScaledBitmap(band, (band.width * scale).toInt(), (band.height * scale).toInt(), true)
        if (band !== result) band.recycle()
        full.recycle()
        return result
    }

    /** Downscale, apply camera rotation, grayscale with more contrast. */
    fun load(context: Context, uri: Uri): Bitmap {
        fun open() = requireNotNull(context.contentResolver.openInputStream(uri))
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2600) sample *= 2
        val source = open().use {
            requireNotNull(BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }))
        }
        val degrees = open().use { ExifInterface(it).rotationDegrees }
        val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height,
            Matrix().apply { postRotate(degrees.toFloat()) }, true)
        val result = Bitmap.createBitmap(rotated.width, rotated.height, Bitmap.Config.ARGB_8888)
        val contrast = 1.4f
        val shift = 128f * (1 - contrast)
        val matrix = ColorMatrix().apply { setSaturation(0f) }
        matrix.postConcat(ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, shift, 0f, contrast, 0f, 0f, shift,
            0f, 0f, contrast, 0f, shift, 0f, 0f, 0f, 1f, 0f)))
        Canvas(result).drawBitmap(rotated, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) })
        if (rotated !== source) source.recycle()
        rotated.recycle()
        return result
    }
}
