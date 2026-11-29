package pt.listafalada.app.ui

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import pt.listafalada.app.log.AppLog

/** Atalhos para as definições do Android e da MIUI/HyperOS. Tudo com recurso aos detalhes da app. */
object XiaomiIntents {

    fun isXiaomi(): Boolean = android.os.Build.MANUFACTURER.lowercase().let {
        it.contains("xiaomi") || it.contains("redmi") || it.contains("poco")
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations(context: Context) {
        launch(
            context, "ignorar otimização de bateria",
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        )
    }

    /** Poupança de bateria da MIUI ("Sem restrições"). */
    fun openMiuiBatterySaver(context: Context) {
        launch(
            context, "poupança de bateria MIUI",
            Intent().setComponent(
                ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
            ).putExtra("package_name", context.packageName)
                .putExtra("package_label", "Lista Falada"),
            appDetails(context),
        )
    }

    fun openAutostart(context: Context) {
        launch(
            context, "início automático",
            Intent().setComponent(
                ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
            ),
            appDetails(context),
        )
    }

    /** "Outras permissões" da MIUI: mostrar no ecrã de bloqueio, iniciar em segundo plano… */
    fun openMiuiOtherPermissions(context: Context) {
        launch(
            context, "outras permissões MIUI",
            Intent("miui.intent.action.APP_PERM_EDITOR").setClassName(
                "com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity"
            ).putExtra("extra_pkgname", context.packageName),
            Intent("miui.intent.action.APP_PERM_EDITOR").setClassName(
                "com.miui.securitycenter", "com.miui.permcenter.permissions.AppPermissionsEditorActivity"
            ).putExtra("extra_pkgname", context.packageName),
            appDetails(context),
        )
    }

    fun openNotificationSettings(context: Context) {
        launch(
            context, "notificações",
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            appDetails(context),
        )
    }

    fun openAppDetails(context: Context) = launch(context, "detalhes da app", appDetails(context))

    private fun appDetails(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    /** Tenta cada Intent por ordem até um abrir. */
    private fun launch(context: Context, what: String, vararg intents: Intent) {
        for ((i, intent) in intents.withIndex()) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                AppLog.i("Configuração: aberto \"$what\"${if (i > 0) " (alternativa ${i})" else ""}")
                return
            } catch (t: Throwable) {
                AppLog.w("Configuração: não abriu \"$what\" opção ${i + 1} (${t.javaClass.simpleName})")
            }
        }
        Toast.makeText(context, "Não consegui abrir este ecrã. Procura-o nas Definições.", Toast.LENGTH_LONG).show()
    }
}
