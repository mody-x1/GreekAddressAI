package gr.addressai

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFF9CC7FF))
                else lightColorScheme(primary = Color(0xFF0D5EAF))
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize()) {
                    val vm: AppViewModel = viewModel()
                    BackHandler(enabled = vm.screen != Screen.HOME) { vm.back() }
                    Box(Modifier.safeDrawingPadding().imePadding()) {
                        when (vm.screen) {
                            Screen.HOME -> HomeScreen(vm)
                            Screen.CROP -> CropScreen(vm)
                            Screen.INPUT -> InputScreen(vm)
                            Screen.RESULT -> ResultScreen(vm)
                            Screen.MAP -> MapScreen(vm)
                            Screen.HISTORY -> HistoryScreen(vm)
                            Screen.SETTINGS -> SettingsScreen(vm)
                            Screen.DEBUG -> DebugScreen(vm)
                        }
                    }
                }
            }
        }
    }
}
