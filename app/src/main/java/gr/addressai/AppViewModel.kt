package gr.addressai

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gr.addressai.engine.*
import kotlinx.coroutines.*

enum class Screen { HOME, CROP, INPUT, RESULT, MAP, HISTORY, SETTINGS, DEBUG }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val geo = Geo(app)
    val dao = Db.create(app).records()

    var screen by mutableStateOf(Screen.HOME)
    var text by mutableStateOf("")
    var ocrConfidence by mutableStateOf<Int?>(null)
    /** The user has compared the OCR text with the paper. */
    var reviewed by mutableStateOf(false)
    var fields by mutableStateOf<Map<String, Int>>(emptyMap()); private set
    /** Set when the address is confirmed and Maps should open by itself. */
    var openNow by mutableStateOf<Candidate?>(null)
    var busy by mutableStateOf(false); private set
    var parsed by mutableStateOf<ParsedAddress?>(null); private set
    var result by mutableStateOf<MatchResult?>(null); private set
    var selected by mutableStateOf<Scored?>(null)
    var error by mutableStateOf<Int?>(null)
    var consent by mutableStateOf(prefs.getBoolean("consent", false)); private set
    var server by mutableStateOf(prefs.getString("server", "").orEmpty()); private set
    private var job: Job? = null

    fun giveConsent() { consent = true; prefs.edit().putBoolean("consent", true).apply() }

    fun saveServer(value: String) {
        val v = value.trim()
        val ok = v.isEmpty() || (v.startsWith("https://") && !v.contains("nominatim.openstreetmap.org", ignoreCase = true))
        if (ok) { server = v; prefs.edit().putString("server", v).apply() }
    }

    fun manual() { text = ""; ocrConfidence = null; reviewed = false; fields = emptyMap(); error = null; screen = Screen.INPUT }

    fun back() {
        job?.cancel(); busy = false; error = null
        screen = when (screen) { Screen.MAP -> Screen.RESULT; Screen.RESULT -> Screen.INPUT; else -> Screen.HOME }
    }

    var image by mutableStateOf<Uri?>(null); private set

    /** A new photo: first let the user mark where the address is. */
    fun pickImage(uri: Uri) { job?.cancel(); busy = false; error = null; image = uri; screen = Screen.CROP }

    fun readImage(top: Float, bottom: Float) {
        val uri = image ?: return
        manual(); busy = true
        job = viewModelScope.launch {
            try {
                val (read, confidence) = withContext(Dispatchers.Default) { Ocr.read(getApplication(), uri, top, bottom) }
                text = read
                ocrConfidence = confidence
                // no Greek letters at all means the reading failed
                if (read.none { it.isLetter() && Character.UnicodeScript.of(it.code) == Character.UnicodeScript.GREEK })
                    error = R.string.ocr_fail
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = R.string.ocr_fail
            }
            busy = false
        }
    }

    /** Camera flow: read with both engines, verify, and open Maps only when everything agrees. */
    fun autoScan(uri: Uri) {
        manual(); busy = true
        job = viewModelScope.launch {
            try {
                val scan = withContext(Dispatchers.Default) { Scanner.scan(getApplication(), uri) }
                val address = scan.reading.address
                text = scan.paddle.ifBlank { scan.tesseract }
                ocrConfidence = address.confidence
                fields = scan.reading.fields
                if (address.street == null || address.number == null) {
                    error = R.string.ocr_fail
                } else if (scan.reading.agreed && consent) {
                    parsed = address; result = null; selected = null; screen = Screen.RESULT
                    val r = geo.search(address, server)
                    result = r
                    selected = r.options.firstOrNull()
                    dao.add(Record(text = text, verdict = r.verdict.name))
                    val best = selected
                    if (r.verdict == Verdict.EXACT && best != null && best.exact && best.candidate.fromOsm)
                        openNow = best.candidate
                } else {
                    // not certain: show what was read and let the user check it
                    parsed = address
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = if (screen == Screen.RESULT) R.string.net_error else R.string.ocr_fail
            }
            busy = false
        }
    }

    /** Typed text can be analysed at once; text read from a photo only after review. */
    val canAnalyze get() = text.isNotBlank() && (ocrConfidence == null || reviewed)

    /** Call only after consent. */
    fun analyze() {
        if (!canAnalyze) return
        val p = AddressParser.parse(text)
        parsed = p; result = null; selected = null; error = null
        busy = true; screen = Screen.RESULT
        job = viewModelScope.launch {
            try {
                val r = geo.search(p, server)
                result = r
                selected = r.options.firstOrNull()
                dao.add(Record(text = text, verdict = r.verdict.name))
            } catch (e: TimeoutCancellationException) {
                error = R.string.net_error
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = R.string.net_error
            }
            busy = false
        }
    }
}
