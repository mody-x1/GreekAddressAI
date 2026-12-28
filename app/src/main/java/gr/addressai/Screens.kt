package gr.addressai

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.core.os.LocaleListCompat
import gr.addressai.engine.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
private fun Page(vm: AppViewModel, title: Int, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = vm::back) { Text(stringResource(R.string.back)) }
        Text(stringResource(title), style = MaterialTheme.typography.headlineSmall)
        content()
    }
}

@Composable
private fun Wide(label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled) { Text(stringResource(label)) }
}

@Composable
fun HomeScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val photo = remember { File(context.cacheDir, "photos/capture.jpg") }
    val photoUri = remember { FileProvider.getUriForFile(context, "${context.packageName}.files", photo) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { if (it) vm.autoScan(photoUri) }
    var askConsent by rememberSaveable { mutableStateOf(false) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::pickImage) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Greek Address AI", style = MaterialTheme.typography.headlineLarge)
        Button({
            photo.parentFile?.mkdirs()
            if (!vm.consent) askConsent = true
            else try { camera.launch(photoUri) } catch (_: ActivityNotFoundException) { vm.manual() }
        }, Modifier.fillMaxWidth().height(140.dp)) {
            Text(stringResource(R.string.camera), style = MaterialTheme.typography.headlineSmall)
        }
        if (askConsent) Confirm(R.string.consent_title, R.string.consent_body, { askConsent = false }) {
            vm.giveConsent()
            try { camera.launch(photoUri) } catch (_: ActivityNotFoundException) { vm.manual() }
        }
        Wide(R.string.gallery) { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        Wide(R.string.manual) { vm.manual() }
        OutlinedButton({ vm.screen = Screen.HISTORY }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.history)) }
        OutlinedButton({ vm.screen = Screen.SETTINGS }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.settings)) }
        TextButton({ vm.screen = Screen.DEBUG }) { Text("OCR Debug") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropScreen(vm: AppViewModel) = Page(vm, R.string.crop) {
    val context = LocalContext.current
    val uri = vm.image ?: return@Page
    var range by remember(uri) { mutableStateOf(0f..1f) }
    // the camera reuses one file name, so the picture is loaded again each time this screen opens
    val bitmap by produceState<Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { Ocr.load(context, uri) }.getOrNull() }
    }
    Text(stringResource(R.string.crop_help))
    RangeSlider(value = range, onValueChange = { range = it })
    bitmap?.let { b ->
        Box(Modifier.fillMaxWidth().aspectRatio(b.width.toFloat() / b.height)) {
            Image(b.asImageBitmap(), null, Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) {
                val shade = Color.Black.copy(alpha = 0.7f)
                drawRect(shade, size = Size(size.width, size.height * range.start))
                drawRect(shade, topLeft = Offset(0f, size.height * range.endInclusive),
                    size = Size(size.width, size.height * (1 - range.endInclusive)))
            }
        }
    } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
    Wide(R.string.read, enabled = range.endInclusive - range.start > 0.02f) {
        vm.readImage(range.start, range.endInclusive)
    }
}

@Composable
fun InputScreen(vm: AppViewModel) = Page(vm, R.string.review) {
    var ask by rememberSaveable { mutableStateOf(false) }
    if (vm.busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.working)) }
    if (vm.fields.isNotEmpty()) Text(listOf("street" to R.string.street, "number" to R.string.number, "area" to R.string.area,
        "postal" to R.string.postal).map { (key, label) -> "${stringResource(label)}: ${vm.fields[key]}%" }.joinToString("  "))
    vm.ocrConfidence?.let {
        Text(stringResource(R.string.ocr_conf, it))
        if (it < 70) Text(stringResource(R.string.ocr_low), color = MaterialTheme.colorScheme.error)
    }
    vm.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    OutlinedTextField(vm.text, { vm.text = it }, Modifier.fillMaxWidth(), enabled = !vm.busy,
        placeholder = { Text(stringResource(R.string.hint)) }, minLines = 5,
        textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content))
    if (vm.ocrConfidence != null) Row(Modifier.fillMaxWidth().clickable { vm.reviewed = !vm.reviewed },
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(vm.reviewed, { vm.reviewed = it })
        Text(stringResource(R.string.reviewed))
    }
    Wide(R.string.analyze, enabled = !vm.busy && vm.canAnalyze) { if (vm.consent) vm.analyze() else ask = true }
    if (ask) Confirm(R.string.consent_title, R.string.consent_body, { ask = false }) { vm.giveConsent(); vm.analyze() }
}

@Composable
private fun Confirm(title: Int, body: Int, dismiss: () -> Unit, accept: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(stringResource(title)) }, text = { Text(stringResource(body)) },
        confirmButton = { TextButton({ dismiss(); accept() }) { Text(stringResource(R.string.yes)) } },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.no)) } })
}

private fun warningText(w: Warning) = when (w) {
    Warning.NO_STREET -> R.string.w_no_street
    Warning.NO_NUMBER -> R.string.w_no_number
    Warning.NO_AREA_NO_POSTAL -> R.string.w_no_area
    Warning.POSTAL_AREA_CONFLICT -> R.string.w_conflict
    Warning.OCR_CORRECTED -> R.string.w_ocr
    Warning.SPELLING_GUESS -> R.string.w_spelling
    Warning.AMBIGUOUS_K -> R.string.w_k
    Warning.MANY_NUMBERS -> R.string.w_numbers
    Warning.LABEL_GUESS -> R.string.w_label
}

private fun open(context: Context, url: String) {
    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: ActivityNotFoundException) { }
}

@Composable
private fun Directions(vm: AppViewModel) {
    val context = LocalContext.current
    var ask by rememberSaveable { mutableStateOf(false) }
    val place = vm.selected?.candidate ?: return
    fun go() = open(context, "https://www.google.com/maps/dir/?api=1&destination=${place.lat},${place.lon}")
    Wide(R.string.directions) { if (vm.result?.verdict == Verdict.EXACT && vm.selected?.exact == true && place.fromOsm) go() else ask = true }
    if (ask) Confirm(R.string.confirm_title, R.string.confirm_body, { ask = false }) { go() }
}

@Composable
fun ResultScreen(vm: AppViewModel) = Page(vm, R.string.result) {
    val context = LocalContext.current
    var askSearch by rememberSaveable { mutableStateOf(false) }
    // opens once, only for an address confirmed by both engines and OpenStreetMap
    LaunchedEffect(vm.openNow) {
        vm.openNow?.let {
            vm.openNow = null
            open(context, "https://www.google.com/maps/dir/?api=1&destination=${it.lat},${it.lon}")
        }
    }
    val p = vm.parsed ?: return@Page
    if (askSearch) Confirm(R.string.confirm_title, R.string.confirm_body, { askSearch = false }) {
        open(context, "https://www.google.com/maps/search/?api=1&query=" + Uri.encode(p.query()))
    }
    val missing = stringResource(R.string.missing)
    listOf(R.string.street to p.street, R.string.number to p.number, R.string.postal to p.postalCode, R.string.area to p.area)
        .forEach { (label, value) -> Text("${stringResource(label)}: ${value ?: missing}") }
    p.floor?.let { Text("${stringResource(R.string.floor)}: $it") }
    Text(stringResource(R.string.text_conf, p.confidence))
    p.warnings.forEach { Text("• " + stringResource(warningText(it)), color = MaterialTheme.colorScheme.error) }
    HorizontalDivider()
    if (vm.busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.working)) }
    vm.error?.let {
        Text(stringResource(it), color = MaterialTheme.colorScheme.error)
        Wide(R.string.analyze) { vm.analyze() }
        if (p.street != null) OutlinedButton({ askSearch = true }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.search_maps))
        }
    }
    vm.result?.let { r ->
        Text(stringResource(when (r.verdict) {
            Verdict.EXACT -> R.string.exact
            Verdict.AMBIGUOUS -> R.string.ambiguous
            Verdict.APPROXIMATE -> R.string.approximate
            Verdict.NOT_FOUND -> R.string.not_found
        }), style = MaterialTheme.typography.titleMedium)
        r.options.forEach { option ->
            Row(Modifier.fillMaxWidth().clickable { vm.selected = option }.padding(vertical = 4.dp)) {
                RadioButton(selected = vm.selected == option, onClick = { vm.selected = option })
                Text("${option.candidate.label}  (${option.score}%)")
            }
        }
        if (r.options.isNotEmpty()) {
            Wide(R.string.show_map) { vm.screen = Screen.MAP }
            Directions(vm)
        }
        if (r.verdict != Verdict.EXACT) OutlinedButton({ askSearch = true }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.search_maps))
        }
    }
}

@Composable
fun MapScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val place = vm.selected?.candidate ?: return
    val map = remember {
        Configuration.getInstance().apply {
            userAgentValue = "GreekAddressAI/${BuildConfig.VERSION_NAME} (${context.packageName})"
            osmdroidBasePath = File(context.cacheDir, "osm")
            osmdroidTileCache = File(context.cacheDir, "osm/tiles")
        }
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(18.0)
        }
    }
    DisposableEffect(Unit) { map.onResume(); onDispose { map.onPause(); map.onDetach() } }
    Column(Modifier.fillMaxSize().padding(8.dp)) {
        TextButton(onClick = vm::back) { Text(stringResource(R.string.back)) }
        Text(place.label)
        AndroidView({ map }, Modifier.weight(1f).fillMaxWidth()) { view ->
            val point = GeoPoint(place.lat, place.lon)
            view.overlays.clear()
            view.overlays.add(Marker(view).apply { position = point; title = place.label })
            view.controller.setCenter(point)
            view.invalidate()
        }
        TextButton({ open(context, "https://www.openstreetmap.org/copyright") }) { Text("© OpenStreetMap contributors") }
        TextButton({ open(context, "https://www.openstreetmap.org/fixthemap") }) { Text("Fix the map") }
        Directions(vm)
    }
}

@Composable
fun HistoryScreen(vm: AppViewModel) {
    val records by vm.dao.all().collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        TextButton(onClick = vm::back) { Text(stringResource(R.string.back)) }
        Text(stringResource(R.string.history), style = MaterialTheme.typography.headlineSmall)
        if (records.isEmpty()) Text(stringResource(R.string.empty))
        LazyColumn {
            items(records, key = { it.id }) { record ->
                ListItem(
                    headlineContent = { Text(record.text) },
                    supportingContent = { Text("${record.verdict} · ${DateFormat.getDateTimeInstance().format(Date(record.time))}") },
                    trailingContent = { TextButton({ scope.launch { vm.dao.delete(record) } }) { Text("✕") } },
                    modifier = Modifier.clickable { vm.text = record.text; vm.ocrConfidence = null; vm.screen = Screen.INPUT })
                HorizontalDivider()
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: AppViewModel) = Page(vm, R.string.settings) {
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf(vm.server) }
    Text(stringResource(R.string.language))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf("ar" to "العربية", "el" to "Ελληνικά").forEach { (tag, name) ->
            OutlinedButton({ AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag)) }) { Text(name) }
        }
    }
    OutlinedTextField(server, { server = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.server)) })
    Text(stringResource(R.string.server_note), style = MaterialTheme.typography.bodySmall)
    Wide(R.string.save) { vm.saveServer(server); server = vm.server }
    OutlinedButton({ scope.launch { vm.dao.clear() } }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.clear)) }
    Text(stringResource(R.string.privacy))
}
