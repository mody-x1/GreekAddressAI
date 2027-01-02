package gr.addressai

import android.graphics.*
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Runs both real OCR engines on drawn copies of a delivery receipt. All data is invented. */
@RunWith(AndroidJUnit4::class)
class OcrTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Layout of a real slip: tall narrow address, number far right, tilted paper on red cloth. */
    private fun receipt(street: String, number: String, tilt: Float, paperColor: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(1080, 1440, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.rgb(140, 20, 25)) }
        canvas.rotate(tilt, 540f, 700f)
        canvas.drawRect(225f, 20f, 820f, 1420f, Paint().apply { color = paperColor })
        fun paint(size: Float, squeeze: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(35, 35, 35); textSize = size; textScaleX = squeeze; typeface = Typeface.MONOSPACE
        }
        val normal = paint(22f, 0.9f)
        val tall = paint(38f, 0.5f)
        canvas.drawText("ΗΜΕΡΟΜΗΝΙΑ: 10/01/26", 250f, 180f, normal)
        canvas.drawText("ΔΙΕΥΘ:$street", 250f, 250f, tall)
        canvas.drawText(number, 730f, 250f, tall)
        canvas.drawText("ΤΗΛΕΦΩΝΟ: 6900000000", 250f, 430f, normal)
        canvas.drawText("ΟΝΟΜΑ:ΔΟΚΙΜΗ", 250f, 458f, normal)
        canvas.drawText("ΠΕΡΙΟΧΗ:ΑΓ ΣΟΦΙΑ,", 250f, 515f, normal)
        canvas.drawText("ΟΡ.:3", 610f, 515f, normal)
        listOf("1   ΓΥΡΟ ΧΟΙΡΙΝΟ", "    ΤΖΑΤΖΙΚΙ", "2   ΚΑΛΑΜΑΚΙ ΧΟΙΡΙΝΟ", "    ΠΑΤΑΤΕΣ").forEachIndexed { i, line ->
            canvas.drawText(line, 250f, 600f + 60 * i, tall)
        }
        canvas.drawText("ΣΥΝΟΛΟ: 16,70", 300f, 900f, normal)
        return bitmap
    }

    @Test fun readsReceiptsWithoutWrongAnswers() {
        val cases = listOf("ΜΕΓΑΛΟΥ ΑΛΕΞΑΝΔΡΟΥ" to "48", "ΦΩΤΙΟΥ ΚΟΝΤΟΓΛΟΥ" to "75", "ΕΘΝΙΚΗΣ ΑΜΥΝΗΣ" to "17")
        val wrong = mutableListOf<String>()
        var complete = 0
        var offered = 0
        var total = 0
        for ((street, number) in cases)
            for ((tilt, paper) in listOf(0f to Color.rgb(205, 203, 198), 2.5f to Color.rgb(170, 168, 163), -3f to Color.rgb(195, 193, 188))) {
                val a = Scanner.read(context, receipt(street, number, tilt, paper)).address
                Log.i("OCRTEST", "CASE $number tilt=$tilt sure=${a.sure} street=${a.street.value}${a.street.options} " +
                    "number=${a.number.value}${a.number.options} area=${a.area.value}")
                total++
                if (a.street.value.isNotEmpty() && a.street.value != street) wrong += "street ${a.street.value} for $street"
                if (a.number.value.isNotEmpty() && a.number.value != number) wrong += "number ${a.number.value} for $number"
                if (a.street.value == street && a.number.value == number) complete++
                // filled in, or one of the two choices on the screen
                if ((a.street.value == street || street in a.street.options) &&
                    (a.number.value == number || number in a.number.options)) offered++
            }
        Log.i("OCRTEST", "SUMMARY complete=$complete/$total offered=$offered/$total wrong=$wrong")
        assertTrue("filled in wrongly: $wrong", wrong.isEmpty())
        assertEquals("correct address offered", total, offered)
    }
}
