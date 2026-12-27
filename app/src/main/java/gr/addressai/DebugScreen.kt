package gr.addressai

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import gr.addressai.engine.AddressParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.graphics.Bitmap
import java.io.File

private data class Report(val original: Bitmap, val exif: Int, val run: Ocr.Run, val files: List<File>)

/** Technical screen: what goes into the OCR engine and what comes out. */
@Composable
fun DebugScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var uri by remember { mutableStateOf<Uri?>(vm.image) }
    var psm by remember { mutableStateOf(6) }
    var enhance by remember { mutableStateOf(true) }
    var report by remember { mutableStateOf<Report?>(null) }
    var failure by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        if (it != null) { uri = it; report = null }
    }

    fun run() {
        val source = uri ?: return
        busy = true; failure = ""; report = null
        scope.launch {
            try {
                report = withContext(Dispatchers.Default) {
                    val original = Ocr.load(context, source)
                    val input = Ocr.prepare(original.copy(Bitmap.Config.ARGB_8888, false), enhance = enhance)
                    val result = Ocr.recognize(context, input, psm)
                    val dir = File(context.cacheDir, "photos").apply { mkdirs() }
                    val files = listOf("debug_original.png" to original, "debug_ocr_input.png" to input).map { (name, b) ->
                        File(dir, name).also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                    }
                    Report(original, Ocr.orientation(context, source), result, files)
                }
            } catch (e: Throwable) {
                failure = e.stackTraceToString().take(1500)
            }
            busy = false
        }
    }

    // technical text is Greek and English: always left to right
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = vm::back) { Text("← Back") }
            Text("OCR Debug", style = MaterialTheme.typography.headlineSmall)
            Button({ gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Choose image") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (mode in listOf(6, 4, 11)) FilterChip(psm == mode, { psm = mode }, { Text("PSM $mode") })
            }
            FilterChip(enhance, { enhance = !enhance }, { Text("Preprocessing") })
            Button({ run() }, enabled = uri != null && !busy) { Text("Run OCR") }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (failure.isNotEmpty()) SelectionContainer { Text(failure, color = MaterialTheme.colorScheme.error) }
            val model = Ocr.model(context)
            Text("Model: ${model.absolutePath}\nLoaded: ${model.exists()}, ${model.length()} bytes")
            report?.let { r ->
                Text("Languages: ${r.run.languages}\nPSM: ${r.run.psm}\nConfidence: ${r.run.confidence}%\n" +
                    "EXIF orientation: ${r.exif}\nOriginal: ${r.original.width}x${r.original.height}\n" +
                    "OCR input: ${r.run.input.width}x${r.run.input.height}")
                val p = AddressParser.parse(r.run.text)
                Text("Understood", style = MaterialTheme.typography.titleMedium)
                Text("Street: ${p.street}\nNumber: ${p.number}\nArea: ${p.area}\nFloor: ${p.floor}")
                Text("Merged text", style = MaterialTheme.typography.titleMedium)
                SelectionContainer { Text(r.run.text) }
                Text("Raw OCR text", style = MaterialTheme.typography.titleMedium)
                SelectionContainer { Text(r.run.raw.ifBlank { "(empty)" }) }
                Text("Original image", style = MaterialTheme.typography.titleMedium)
                Image(r.original.asImageBitmap(), null, Modifier.fillMaxWidth())
                Text("Image sent to OCR", style = MaterialTheme.typography.titleMedium)
                Image(r.run.input.asImageBitmap(), null, Modifier.fillMaxWidth())
                Button({
                    val uris = ArrayList(r.files.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it) })
                    val send = Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/png")
                        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(send, "Save images"))
                }) { Text("Save / share both images") }
            }
        }
    }
}
