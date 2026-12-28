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
    private val lines = listOf("ΗΜΕΡΟΜΗΝΙΑ: 10/01/26", "ΔΙΕΥΘ:ΜΕΓΑΛΟΥ ΑΛΕΞΑΝΔΡΟΥ        48",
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
                if (psm == 6) Log.i("OCRTEST", "TEXT $name enhance=$enhance: " + run.raw.replace("\n", " | "))
            }
    }

    /** Receipt printers use "double height": letters twice as tall as they are wide. */
    private fun tall(textSize: Float, squeeze: Float): Bitmap {
        val bitmap = Bitmap.createBitmap(1080, (textSize * 1.6f * (lines.size + 1)).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.rgb(205, 205, 200)) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 30, 30); this.textSize = textSize; textScaleX = squeeze; typeface = Typeface.MONOSPACE
        }
        lines.forEachIndexed { i, line -> canvas.drawText(line, 240f, textSize * 1.6f * (i + 1), paint) }
        return bitmap
    }

    @Test fun tallLetters() {
        for (squeeze in listOf(0.6f, 0.45f)) for (sx in listOf(1f, 1.5f, 2f, 2.5f)) for (sy in listOf(1f, 1.5f))
            for (psm in listOf(6, 4)) {
                val page = Ocr.prepare(tall(34f, squeeze))
                val input = Bitmap.createScaledBitmap(page, (page.width * sx).toInt(), (page.height * sy).toInt(), true)
                val run = Ocr.recognize(context, input, psm)
                Log.i("OCRTEST", "TALL squeeze=$squeeze sx=$sx sy=$sy psm=$psm accuracy=${score(run.raw)} confidence=${run.confidence}")
            }
    }

    /** Like the failing photo: 1080x1440, small normal lines and tall narrow address and items. */
    @Test fun mixedReceipt() {
        val bitmap = Bitmap.createBitmap(1080, 1440, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.rgb(140, 20, 25)) }
        canvas.rotate(2f, 540f, 700f)
        canvas.drawRect(230f, 30f, 850f, 1400f, Paint().apply { color = Color.rgb(195, 193, 188) })
        fun paint(size: Float, squeeze: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(35, 35, 35); textSize = size; textScaleX = squeeze; typeface = Typeface.MONOSPACE
        }
        val normal = paint(21f, 0.85f)
        val tall = paint(36f, 0.45f)
        canvas.drawText(lines[0], 260f, 80f, normal)
        canvas.drawText("ΔΙΕΥΘ:ΜΕΓΑΛΟΥ ΑΛΕΞΑΝΔΡΟΥ", 260f, 150f, tall)
        canvas.drawText("48", 750f, 150f, tall)
        canvas.drawText("ΠΕΡΙΟΧΗ:ΑΓ ΣΟΦΙΑ,", 260f, 320f, normal)
        canvas.drawText("ΟΡ.:3", 650f, 320f, normal)
        canvas.drawText(lines[3], 320f, 420f, tall)
        canvas.drawText(lines[4], 320f, 520f, normal)
        val input = Ocr.prepare(bitmap)
        val run = Ocr.recognize(context, input)
        val parsed = gr.addressai.engine.AddressParser.parse(run.text)
        Log.i("OCRTEST", "MIXED accuracy=${score(run.text)} confidence=${run.confidence} street=${parsed.street} " +
            "number=${parsed.number} area=${parsed.area} floor=${parsed.floor}")
        Log.i("OCRTEST", "MIXED TEXT " + run.text.replace("\n", " | "))
    }

    /** Same pictures for both engines. */
    @Test fun paddleAgainstTesseract() {
        val pictures = listOf("clear" to page(48f), "small" to page(22f), "photo" to photo(),
            "tall45" to tall(34f, 0.45f), "tall60" to tall(34f, 0.6f))
        Paddle(context).use { paddle ->
            for ((name, picture) in pictures) {
                var start = System.currentTimeMillis()
                val p = paddle.read(picture)
                val paddleMs = System.currentTimeMillis() - start
                start = System.currentTimeMillis()
                val t = Ocr.recognize(context, Ocr.prepare(picture.copy(Bitmap.Config.ARGB_8888, false)))
                Log.i("OCRTEST", "ENGINE $name paddle=${score(p.text)} (${paddleMs}ms) tesseract=${score(t.text)} " +
                    "(${System.currentTimeMillis() - start}ms)")
                Log.i("OCRTEST", "PADDLE $name: " + p.text.replace("\n", " | "))
                val agreed = Scanner.once(context, picture).reading
                Log.i("OCRTEST", "ENGINE $name agreed=${agreed.agreed} street=${agreed.address.street} " +
                    "number=${agreed.address.number} area=${agreed.address.area}")
            }
        }
    }

    /** One live OpenStreetMap request for a central, public street. */
    @Test fun openStreetMapLookup() = kotlinx.coroutines.runBlocking {
        val address = gr.addressai.engine.AddressParser.parse("ΔΙΕΥΘ:ΕΡΜΟΥ 10\nΠΕΡΙΟΧΗ:ΑΘΗΝΑ")
        runCatching { Geo(context).overpass("10") }.onSuccess { found ->
            val r = gr.addressai.engine.Matcher.match(address, found)
            Log.i("OCRTEST", "OSM buildings=${found.size} verdict=${r.verdict} options=${r.options.size}")
        }.onFailure { Log.i("OCRTEST", "OSM failed: $it") }
        Unit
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
