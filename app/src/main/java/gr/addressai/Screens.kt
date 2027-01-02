package gr.addressai

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.os.LocaleListCompat
import gr.addressai.engine.Field
import java.io.File

@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp), content = content)

private fun openMaps(context: Context, query: String) {
    val q = Uri.encode(query)
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q"))
            .setPackage("com.google.android.apps.maps"))
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/maps/search/?api=1&query=$q")))
        } catch (_: ActivityNotFoundException) { }
    }
}

@Composable
fun HomeScreen(vm: AppViewModel) = Page {
    val context = LocalContext.current
    val photo = remember { File(context.cacheDir, "photos/capture.jpg") }
    val photoUri = remember { FileProvider.getUriForFile(context, "${context.packageName}.files", photo) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { if (it) vm.read(photoUri) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::read) }
    val arabic = LocalConfiguration.current.locales[0].language != "el"

    TextButton({
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(if (arabic) "el" else "ar"))
    }) { Text(stringResource(R.string.language)) }
    Text("Greek Address AI", style = MaterialTheme.typography.headlineLarge)
    Button({
        photo.parentFile?.mkdirs()
        try { camera.launch(photoUri) } catch (_: ActivityNotFoundException) { }
    }, Modifier.fillMaxWidth().height(160.dp)) { Text(stringResource(R.string.camera), fontSize = 26.sp) }
    OutlinedButton({ gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        Modifier.fillMaxWidth().height(60.dp)) { Text(stringResource(R.string.gallery), fontSize = 18.sp) }
    if (vm.history.isNotEmpty()) {
        Text(stringResource(R.string.recent), style = MaterialTheme.typography.titleMedium)
        vm.history.forEach { item ->
            Text("📍 $item", Modifier.fillMaxWidth().clickable { openMaps(context, item) }.padding(vertical = 8.dp))
        }
        TextButton(vm::clearHistory) { Text(stringResource(R.string.clear)) }
    }
}

@Composable
private fun Input(label: Int, value: String, field: Field?, change: (String) -> Unit) {
    if (field != null && field.options.size > 1) {
        Text(stringResource(R.string.pick), color = MaterialTheme.colorScheme.error)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            field.options.forEach { option -> OutlinedButton({ change(option) }) { Text(option) } }
        }
    }
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(stringResource(label)) },
        textStyle = TextStyle(fontSize = 20.sp, textDirection = TextDirection.Content))
}

@Composable
fun ResultScreen(vm: AppViewModel) = Page {
    val context = LocalContext.current
    TextButton(vm::back) { Text(stringResource(R.string.back)) }
    if (vm.busy) {
        CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
        Text(stringResource(R.string.working), Modifier.align(Alignment.CenterHorizontally))
    } else {
        if (vm.failed) Text(stringResource(R.string.failed), color = MaterialTheme.colorScheme.error)
        val scan = vm.scan
        val address = scan?.address
        if (scan != null && address != null) {
            when {
                !address.found -> Text(stringResource(R.string.not_found), color = MaterialTheme.colorScheme.error)
                address.sure -> Text(stringResource(R.string.sure), color = Color(0xFF2E7D32))
                else -> Text(stringResource(R.string.unsure), color = Color(0xFFE65100))
            }
            Text(stringResource(R.string.compare))
            Image(remember(scan) { scan.strip.asImageBitmap() }, null, Modifier.fillMaxWidth().heightIn(max = 260.dp),
                contentScale = ContentScale.Fit)
        }
        Input(R.string.street, vm.street, address?.street) { vm.street = it }
        Input(R.string.number, vm.number, address?.number) { vm.number = it }
        if (vm.number.isBlank()) {
            Text(stringResource(R.string.no_number), color = MaterialTheme.colorScheme.error)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(vm.noNumber, { vm.noNumber = it })
                Text(stringResource(R.string.no_number_ok))
            }
        }
        Input(R.string.area, vm.area, address?.area) { vm.area = it }
        if (vm.postal.isNotBlank() || (address?.postal?.options?.size ?: 0) > 1)
            Input(R.string.postal, vm.postal, address?.postal) { vm.postal = it }
        Input(R.string.city, vm.city, null) { vm.city = it }
        Button({ openMaps(context, vm.confirm()) }, Modifier.fillMaxWidth().height(80.dp), enabled = vm.ready) {
            Text(stringResource(R.string.maps), fontSize = 22.sp)
        }
    }
}
