package gr.addressai

import android.graphics.*
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import gr.addressai.engine.GreekText
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Runs the app's real OCR on pictures whose text is known. All data is invented. */
@RunWith(AndroidJUnit4::class)
class OcrTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val lines = listOf("ΗΜΕΡΟΜΗΝΙΑ: 10/01/26", "ΔΙΕΥΘ:ΦΩΤΙΟΥ ΚΟΡΥΤΣΑ        75",
        "ΠΕΡΙΟΧΗ:ΑΓ ΣΟΦΙΑ,      ΟΡ.:3", "ΚΑΛΑΜΑΚΙ ΧΟΙΡΙΝΟ", "ΣΥΝΟΛΟ: 16,70")

    private fun page(textSize: Float): Bitmap {
        val width = (textSize * 22).toInt()
        val bitmap = Bitmap.createBitmap(width, (textSize * 1.8f * (lines.size + 1)).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; this.textSize = textSize; typeface = Typeface.MONOSPACE }
        lines.forEachIndexed { i, line -> canvas.drawText(line, textSize / 2, textSize * 1.8f * (i + 1), paint) }
        return bitmap
    }

    /** Like a phone photo: small slightly turned paper on a red cloth. */
    private fun photo(): Bitmap {
        val paper = page(30f)
        val bitmap = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.rgb(150, 20, 25)) }
        canvas.rotate(3f, 600f, 500f)
        canvas.drawBitmap(paper, (1200f - paper.width) / 2, 300f, Paint(Paint.FILTER_BITMAP_FLAG))
        return bitmap
    }

    private fun score(read: String): Int {
        fun flat(s: String) = GreekText.normalize(s).replace(Regex("\\s+"), " ").trim()
        return (GreekText.similarity(flat(lines.joinToString(" ")), flat(read)) * 100).toInt()
    }

    @Test fun compareSettings() {
        for ((name, make) in listOf("clear" to { page(48f) }, "small" to { page(22f) }, "photo" to { photo() }))
            for (enhance in listOf(false, true)) for (psm in listOf(6, 4, 11)) {
                val input = Ocr.prepare(make(), enhance = enhance)
                val run = Ocr.recognize(context, input, psm)
                Log.i("OCRTEST", "RESULT $name enhance=$enhance psm=$psm accuracy=${score(run.raw)} rows=${score(run.text)} " +
                    "confidence=${run.confidence} lang=${run.languages} model=${run.modelBytes}")
                if (psm == 6) Log.i("OCRTEST", "TEXT $name enhance=$enhance: " + run.raw.replace("\\n", " | "))
            }
    }

    @Test fun exifRotationIsApplied() {
        val upright = page(40f)
        val turned = Bitmap.createBitmap(upright, 0, 0, upright.width, upright.height, Matrix().apply { postRotate(-90f) }, true)
        val file = File(context.cacheDir, "turned.jpg")
        file.outputStream().use { turned.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(file.absolutePath).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString()); saveAttributes()
        }
        val (text, confidence) = Ocr.read(context, Uri.fromFile(file))
        Log.i("OCRTEST", "RESULT exif90 accuracy=${score(text)} confidence=$confidence")
    }
}
