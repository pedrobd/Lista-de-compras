package pt.listafalada.app

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.os.Process
import pt.listafalada.app.log.AppLog
import pt.listafalada.app.settings.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ListaFaladaApp : Application() {

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        AppLog.i("Processo iniciado (pid ${Process.myPid()}) · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        createNotificationChannel()
        logPreviousExits()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_SESSION, "Sessão de compras", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Mostra o item atual e os botões Feito / Saltar / Não há"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /**
     * Android 11+: o sistema guarda porque é que o processo morreu da última vez.
     * É a melhor pista para saber se foi o gestor de bateria da Xiaomi.
     */
    private fun logPreviousExits() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        try {
            val prefs = Prefs(this)
            val am = getSystemService(ActivityManager::class.java)
            val exits = am.getHistoricalProcessExitReasons(packageName, 0, 10)
                .filter { it.timestamp > prefs.lastExitInfoSeen }
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            exits.sortedBy { it.timestamp }.forEach {
                AppLog.w(
                    "Saída anterior do processo às ${fmt.format(Date(it.timestamp))}: ${exitReason(it.reason)}" +
                        " · importância=${importance(it.importance)}" +
                        (it.description?.let { d -> " · \"$d\"" } ?: "")
                )
            }
            exits.maxOfOrNull { it.timestamp }?.let { prefs.lastExitInfoSeen = it }
        } catch (t: Throwable) {
            AppLog.e("Não consegui ler as saídas anteriores", t)
        }
    }

    private fun exitReason(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "a app terminou sozinha"
        ApplicationExitInfo.REASON_SIGNALED -> "morta por sinal (típico de gestor de bateria/limpeza)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "pouca memória"
        ApplicationExitInfo.REASON_CRASH -> "crash (Java/Kotlin)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "crash nativo"
        ApplicationExitInfo.REASON_ANR -> "ANR (app bloqueada)"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "falha ao iniciar"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permissão alterada"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "uso excessivo de recursos"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "pedido do utilizador (forçar paragem / limpar recentes)"
        ApplicationExitInfo.REASON_USER_STOPPED -> "utilizador parado"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dependência morreu"
        ApplicationExitInfo.REASON_OTHER -> "outro motivo do sistema"
        ApplicationExitInfo.REASON_FREEZER -> "congelada pelo sistema"
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "estado do pacote mudou"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "app atualizada/reinstalada"
        else -> "desconhecido ($reason)"
    }

    private fun importance(value: Int): String = when (value) {
        ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "primeiro plano"
        ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "serviço em primeiro plano"
        ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE -> "visível"
        ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE -> "percetível"
        ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE -> "serviço"
        ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED -> "em cache"
        ActivityManager.RunningAppProcessInfo.IMPORTANCE_GONE -> "terminada"
        else -> value.toString()
    }

    companion object {
        const val CHANNEL_SESSION = "sessao"
    }
}
