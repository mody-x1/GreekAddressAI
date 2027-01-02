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
                    BackHandler(enabled = vm.showResult) { vm.back() }
                    Box(Modifier.safeDrawingPadding().imePadding()) {
                        if (vm.showResult) ResultScreen(vm) else HomeScreen(vm)
                    }
                }
            }
        }
    }
}
