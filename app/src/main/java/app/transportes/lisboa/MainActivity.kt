package app.transportes.lisboa

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.transportes.lisboa.ui.MainScreen
import app.transportes.lisboa.ui.MainViewModel
import app.transportes.lisboa.ui.TransportesTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels { MainViewModel.Factory }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // O mapa é sempre claro, por isso os ícones do sistema ficam sempre escuros.
        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(transparent, transparent),
            navigationBarStyle = SystemBarStyle.light(transparent, transparent),
        )
        setContent {
            TransportesTheme { MainScreen(viewModel) }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as TransportesApp).sync.syncIfStale()
    }
}
