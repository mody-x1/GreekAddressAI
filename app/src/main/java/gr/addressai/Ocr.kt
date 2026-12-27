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
    const val LANGUAGE = "ell"

    /** Everything one OCR run saw and produced. */
    data class Run(
        val input: Bitmap, val raw: String, val text: String, val confidence: Int,
        val languages: String, val modelPath: String, val modelBytes: Long, val psm: Int
    )

    fun read(context: Context, uri: Uri, top: Float = 0f, bottom: Float = 1f): Pair<String, Int> {
        val input = prepare(load(context, uri), top, bottom)
        try {
            val run = recognize(context, input)
            return run.text to run.confidence
        } finally {
            input.recycle()
        }
    }

    /** Exactly the picture the OCR engine receives. Takes over [original]. */
    fun prepare(original: Bitmap, top: Float = 0f, bottom: Float = 1f, enhance: Boolean = true): Bitmap {
        val band = cut(original, top, bottom)
        if (!enhance) return band
        val result = enhance(band)
        band.recycle()
        return result
    }

    fun model(context: Context) = File(context.filesDir, "tessdata/$LANGUAGE.traineddata")

    fun recognize(context: Context, input: Bitmap, psm: Int = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK): Run {
        val out = model(context)
        out.parentFile?.mkdirs()
        if (!out.exists()) {
            val part = File(out.path + ".part")
            context.assets.open("tessdata/${out.name}").use { i -> part.outputStream().use { i.copyTo(it) } }
            check(part.renameTo(out))
        }
        val tess = TessBaseAPI()
        try {
            // Greek only: with English loaded too, Greek words could come out as Latin letters
            check(tess.init(context.filesDir.absolutePath, LANGUAGE)) { "OCR init failed: ${out.path} (${out.length()} bytes)" }
            tess.pageSegMode = psm
            // small pictures are enlarged; receipt printers' tall narrow letters also need widening
            val scale = (2000f / input.width).coerceIn(1f, 2f)
            val normal = pass(tess, input, scale, scale)
            val wide = pass(tess, input, scale * 2, scale)
            val rows = Rows.best(normal.second, wide.second)
            val confidence = if (rows.isEmpty()) 0 else Rows.sure(rows.flatten()).toInt()
            val raw = "--- normal ---\n${normal.first}\n--- widened ---\n${wide.first}"
            return Run(input, raw, Rows.text(rows), confidence, tess.initLanguagesAsString.orEmpty(),
                out.absolutePath, out.length(), psm)
        } finally {
            tess.recycle()
        }
    }

    /** One reading of a resized copy; word positions come back in the input's coordinates. */
    private fun pass(tess: TessBaseAPI, input: Bitmap, sx: Float, sy: Float): Pair<String, List<Word>> {
        val resized = Bitmap.createScaledBitmap(input, (input.width * sx).toInt(), (input.height * sy).toInt(), true)
        try {
            tess.setImage(resized)
            val plain = tess.getUTF8Text().orEmpty().trim()
            return plain to words(tess).map {
                it.copy(left = (it.left / sx).toInt(), right = (it.right / sx).toInt(),
                    top = (it.top / sy).toInt(), bottom = (it.bottom / sy).toInt())
            }
        } finally {
            tess.clear()
            if (resized !== input) resized.recycle()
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
                words += Word(text, box.left, box.top, box.right, box.bottom, iterator.confidence(level))
            } while (iterator.next(level))
        } finally {
            iterator.delete()
        }
        return words
    }

    /** Keep only the chosen horizontal band. */
    private fun cut(full: Bitmap, top: Float, bottom: Float): Bitmap {
        val y = (full.height * top).toInt().coerceIn(0, full.height - 1)
        val height = (full.height * (bottom - top)).toInt().coerceIn(1, full.height - y)
        if (height == full.height) return full
        val band = Bitmap.createBitmap(full, 0, y, full.width, height)
        full.recycle()
        return band
    }

    fun orientation(context: Context, uri: Uri): Int =
        requireNotNull(context.contentResolver.openInputStream(uri)).use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
        }

    /** The photo as taken: downscaled and turned upright, colours untouched. */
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
        if (rotated !== source) source.recycle()
        return rotated
    }

    /** Grayscale with more contrast. */
    private fun enhance(input: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888)
        val contrast = 1.4f
        val shift = 128f * (1 - contrast)
        val matrix = ColorMatrix().apply { setSaturation(0f) }
        matrix.postConcat(ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, shift, 0f, contrast, 0f, 0f, shift,
            0f, 0f, contrast, 0f, shift, 0f, 0f, 0f, 1f, 0f)))
        Canvas(result).drawBitmap(input, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) })
        return result
    }
}
