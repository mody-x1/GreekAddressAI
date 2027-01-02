package gr.addressai

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gr.addressai.engine.Extraction
import kotlinx.coroutines.*

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private var job: Job? = null

    var showResult by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set
    var scan by mutableStateOf<Scanner.Scan?>(null); private set

    var street by mutableStateOf("")
    var number by mutableStateOf("")
    var area by mutableStateOf("")
    var postal by mutableStateOf("")
    var city by mutableStateOf(prefs.getString("city", "").orEmpty())
    var noNumber by mutableStateOf(false)

    /** Addresses the user sent to Maps, newest first; kept on the phone. */
    var history by mutableStateOf(prefs.getString("history", "").orEmpty().split("\n").filter { it.isNotBlank() })
        private set

    val ready get() = !busy && street.isNotBlank() && (number.isNotBlank() || noNumber) &&
        (area.isNotBlank() || postal.isNotBlank() || city.isNotBlank())

    fun read(uri: Uri) {
        job?.cancel()
        scan = null; failed = false; busy = true; showResult = true
        street = ""; number = ""; area = ""; postal = ""; noNumber = false
        job = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.Default) { Scanner.scan(getApplication(), uri) }
                scan = result
                val a: Extraction = result.address
                street = a.street.value; number = a.number.value
                area = a.area.value; postal = a.postal.value
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            } catch (e: OutOfMemoryError) {
                failed = true
            }
            busy = false
        }
    }

    fun back() { job?.cancel(); busy = false; showResult = false }

    /** The text for Maps; remembers the city and the address. */
    fun confirm(): String {
        val query = Extraction.query(street, number, area, postal, city)
        save((listOf(query) + history.filter { it != query }).take(15))
        prefs.edit().putString("city", city.trim()).apply()
        return query
    }

    fun clearHistory() = save(emptyList())

    private fun save(items: List<String>) {
        history = items
        prefs.edit().putString("history", items.joinToString("\n")).apply()
    }
}
