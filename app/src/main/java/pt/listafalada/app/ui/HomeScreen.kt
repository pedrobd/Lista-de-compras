package pt.listafalada.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.listafalada.app.service.ListaService
import pt.listafalada.app.service.SessionStore
import pt.listafalada.app.session.Phrases
import pt.listafalada.app.settings.Prefs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(prefs: Prefs, onOpenSetup: () -> Unit, onOpenDiagnostics: () -> Unit) {
    val context = LocalContext.current
    val state by SessionStore.state.collectAsState()
    val snap = state.snapshot

    fun send(action: String) = ListaService.send(context, action)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Lista Falada") },
                actions = {
                    TextButton(onClick = onOpenSetup) { Text("Configurar") }
                    TextButton(onClick = onOpenDiagnostics) { Text("Registo") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Estado
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    val title = when {
                        !state.running && snap?.finished == true -> "Concluída"
                        !state.running -> "Parada"
                        state.listening -> "A ouvir…"
                        state.paused -> "Em pausa"
                        snap?.current != null -> "${snap.position} de ${snap.total}"
                        else -> "A terminar…"
                    }
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (state.running && snap?.current != null) {
                        Text(snap.current!!.name, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                    }
                    state.lastHeard?.let { Text("Ouvi: “$it”", style = MaterialTheme.typography.bodySmall) }
                }
            }

            // Lista
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (snap == null) {
                        Phrases.SAMPLE_ITEMS.forEach { Text("•  $it") }
                    } else {
                        snap.done.forEach {
                            Text("✓  ${it.name}", textDecoration = TextDecoration.LineThrough,
                                color = MaterialTheme.colorScheme.outline)
                        }
                        snap.missing.forEach {
                            Text("✗  ${it.name} (em falta)", color = MaterialTheme.colorScheme.error)
                        }
                        snap.pending.forEachIndexed { i, item ->
                            if (i == 0 && state.running) Text("▶  ${item.name}", fontWeight = FontWeight.Bold)
                            else Text("•  ${item.name}")
                        }
                    }
                }
            }

            if (!state.running) {
                Button(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= 33 &&
                            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            Toast.makeText(context, "Sem permissão de notificações: a notificação não vai aparecer.", Toast.LENGTH_LONG).show()
                        }
                        ListaService.start(context)
                    },
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                ) { Text("Começar", fontSize = 20.sp) }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { send(ListaService.ACTION_DONE) }, Modifier.weight(1f)) { Text("Feito") }
                    FilledTonalButton(onClick = { send(ListaService.ACTION_SKIP) }, Modifier.weight(1f)) { Text("Saltar") }
                    FilledTonalButton(onClick = { send(ListaService.ACTION_MISSING) }, Modifier.weight(1f)) { Text("Não há") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { send(ListaService.ACTION_REPEAT) }, Modifier.weight(1f)) { Text("Repetir") }
                    OutlinedButton(onClick = { send(ListaService.ACTION_UNDO) }, Modifier.weight(1f)) { Text("Desfazer") }
                    OutlinedButton(onClick = { send(ListaService.ACTION_PAUSE) }, Modifier.weight(1f)) {
                        Text(if (state.paused) "Continuar" else "Pausa")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { send(ListaService.ACTION_LISTEN) }, Modifier.weight(2f)) {
                        Text(if (state.listening) "A ouvir… (cancelar)" else "Toca e fala")
                    }
                    OutlinedButton(onClick = { send(ListaService.ACTION_HOW_MANY) }, Modifier.weight(1f)) { Text("Faltam?") }
                }
                OutlinedButton(onClick = { send(ListaService.ACTION_STOP) }, Modifier.fillMaxWidth()) { Text("Parar") }
            }

            Spacer(Modifier.height(4.dp))
            Text("Com o ecrã bloqueado", style = MaterialTheme.typography.titleSmall)
            Text(
                "Volume +: ${prefs.volumeUpAction.label}   ·   Volume −: ${prefs.volumeDownAction.label}\n" +
                    "Auriculares: seguinte = feito · anterior = repetir · play/pausa = pausa\n" +
                    (if (prefs.headsetVolumeAsCommands) "Volume dos auriculares: + = ${Prefs.HEADSET_VOLUME_UP.label} · − = ${Prefs.HEADSET_VOLUME_DOWN.label}\n" else "") +
                    "Ajusta o volume ANTES de começar: durante a sessão as teclas de volume são da app.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Comandos de voz: feito · salta · não há · repete · quantos faltam · volta · adiciona …",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
