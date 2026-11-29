package pt.listafalada.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pt.listafalada.app.settings.Prefs

enum class Screen { HOME, SETUP, DIAGNOSTICS }

class MainActivity : ComponentActivity() {

    /** Muda sempre que a app volta ao ecrã: serve para atualizar o estado das permissões. */
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Prefs(this)
        setContent {
            ListaFaladaTheme {
                AppRoot(prefs, resumeTick.intValue)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }
}

@Composable
private fun AppRoot(prefs: Prefs, resumeTick: Int) {
    var screen by rememberSaveable { mutableStateOf(if (prefs.setupDone) Screen.HOME else Screen.SETUP) }
    BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }
    when (screen) {
        Screen.HOME -> HomeScreen(
            prefs = prefs,
            onOpenSetup = { screen = Screen.SETUP },
            onOpenDiagnostics = { screen = Screen.DIAGNOSTICS },
        )
        Screen.SETUP -> SetupScreen(
            prefs = prefs,
            resumeTick = resumeTick,
            onFinish = { prefs.setupDone = true; screen = Screen.HOME },
        )
        Screen.DIAGNOSTICS -> DiagnosticsScreen(onBack = { screen = Screen.HOME })
    }
}
