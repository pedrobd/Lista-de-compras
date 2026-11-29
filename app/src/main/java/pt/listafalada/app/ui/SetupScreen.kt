package pt.listafalada.app.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import pt.listafalada.app.log.AppLog
import pt.listafalada.app.settings.Prefs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(prefs: Prefs, resumeTick: Int, onFinish: () -> Unit) {
    val context = LocalContext.current
    var permissionTick by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        AppLog.i("Permissões: ${result.entries.joinToString { "${it.key.substringAfterLast('.')}=${if (it.value) "sim" else "não"}" }}")
        permissionTick++
    }
    // Lê de novo sempre que voltamos das Definições.
    val tick = resumeTick + permissionTick
    val micOk = remember(tick) { context.granted(Manifest.permission.RECORD_AUDIO) }
    val notifPermOk = remember(tick) {
        Build.VERSION.SDK_INT < 33 || context.granted(Manifest.permission.POST_NOTIFICATIONS)
    }
    val notifEnabled = remember(tick) {
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }
    val batteryOk = remember(tick) { XiaomiIntents.isIgnoringBatteryOptimizations(context) }
    var swapped by remember { mutableStateOf(prefs.volumeKeysSwapped) }
    var headsetVolume by remember { mutableStateOf(prefs.headsetVolumeAsCommands) }

    Scaffold(topBar = { TopAppBar(title = { Text("Configuração") }) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (XiaomiIntents.isXiaomi())
                    "A Xiaomi é agressiva a fechar apps com o ecrã bloqueado. Faz estes passos uma vez."
                else
                    "Faz estes passos uma vez para a app funcionar com o ecrã bloqueado.",
                style = MaterialTheme.typography.bodyMedium,
            )

            Step(
                "1. Microfone e notificações", micOk && notifPermOk,
                "O microfone serve para o \"toca e fala\". As notificações mostram o item atual no ecrã de bloqueio.",
            ) {
                FilledTonalButton(onClick = {
                    val perms = buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    launcher.launch(perms.toTypedArray())
                }) { Text("Pedir permissões") }
                if (!micOk || !notifPermOk) {
                    FilledTonalButton(onClick = { XiaomiIntents.openAppDetails(context) }) { Text("Permissões da app") }
                }
            }

            Step(
                "2. Bateria sem restrições", batteryOk,
                "Pede ao Android para não otimizar a bateria desta app. Na Xiaomi confirma também em " +
                    "Poupança de bateria › \"Sem restrições\".",
            ) {
                FilledTonalButton(onClick = { XiaomiIntents.requestIgnoreBatteryOptimizations(context) }) { Text("Pedir") }
                FilledTonalButton(onClick = { XiaomiIntents.openMiuiBatterySaver(context) }) { Text("Poupança Xiaomi") }
            }

            Step(
                "3. Início automático", null,
                "Ativa a Lista Falada na lista de \"Início automático\". Se abrir os detalhes da app, procura lá \"Início automático\".",
            ) {
                FilledTonalButton(onClick = { XiaomiIntents.openAutostart(context) }) { Text("Abrir Início automático") }
            }

            Step(
                "4. Notificações no ecrã de bloqueio", notifEnabled,
                "Deixa as notificações ligadas e, em \"Sessão de compras\", ativa \"Ecrã de bloqueio\" / " +
                    "\"Mostrar no ecrã de bloqueio\".",
            ) {
                FilledTonalButton(onClick = { XiaomiIntents.openNotificationSettings(context) }) { Text("Abrir notificações") }
            }

            Step(
                "5. Outras permissões da Xiaomi", null,
                "Em \"Outras permissões\" permite: \"Mostrar no ecrã de bloqueio\", \"Iniciar em segundo plano\" e " +
                    "\"Abrir novas janelas em segundo plano\".",
            ) {
                FilledTonalButton(onClick = { XiaomiIntents.openMiuiOtherPermissions(context) }) { Text("Abrir permissões") }
            }

            Step(
                "6. Fixar nas apps recentes", null,
                "Abre as apps recentes, carrega sem largar (ou puxa para baixo) a Lista Falada e toca no cadeado. " +
                    "Assim o \"Limpar tudo\" não a fecha.",
            ) {}

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("7. Teclas de volume", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Na Xiaomi, carregar 2× no volume − com o ecrã desligado pode abrir a câmara. " +
                            "Desativa esse atalho nas Definições (procura \"câmara\" › atalho do botão de volume) " +
                            "ou troca as teclas aqui.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Volume +: ${if (swapped) "Toca e fala" else "Feito"}\nVolume −: ${if (swapped) "Feito" else "Toca e fala"}",
                            modifier = Modifier.weight(1f),
                        )
                        Text("Trocar ", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = swapped, onCheckedChange = {
                            swapped = it
                            prefs.volumeKeysSwapped = it
                            AppLog.i("Teclas de volume ${if (it) "trocadas" else "por defeito"}")
                        })
                    }
                    Text("Aplica-se na próxima vez que carregares em Começar.", style = MaterialTheme.typography.bodySmall)
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("8. Auriculares que mudam o volume", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Se os botões ou gestos dos auriculares mudam o volume em vez de passar de faixa, " +
                            "a app trata essa mudança como comando e repõe o volume: " +
                            "volume + = ${Prefs.HEADSET_VOLUME_UP.label}, volume − = ${Prefs.HEADSET_VOLUME_DOWN.label}. " +
                            "Alternativa: na app dos auriculares, põe esses gestos em \"faixa seguinte/anterior\".",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Usar o volume dos auriculares como comando", modifier = Modifier.weight(1f))
                        Switch(checked = headsetVolume, onCheckedChange = {
                            headsetVolume = it
                            prefs.headsetVolumeAsCommands = it
                            AppLog.i("Volume dos auriculares como comando: ${if (it) "ligado" else "desligado"}")
                        })
                    }
                }
            }

            Button(onClick = onFinish, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Concluir") }
        }
    }
}

@Composable
private fun Step(title: String, ok: Boolean?, text: String, buttons: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                when (ok) {
                    true -> Text("✓ feito", color = MaterialTheme.colorScheme.primary)
                    false -> Text("por fazer", color = MaterialTheme.colorScheme.error)
                    null -> Text("confirma tu", color = MaterialTheme.colorScheme.outline)
                }
            }
            Text(text, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
        }
    }
}

private fun Context.granted(permission: String) =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
