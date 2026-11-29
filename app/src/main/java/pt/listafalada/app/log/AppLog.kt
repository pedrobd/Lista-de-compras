package pt.listafalada.app.log

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registo de diagnóstico com data e hora, guardado em ficheiro (files/diagnostico.log).
 * Serve para perceber, depois de uma ida às compras, se o sistema matou a app.
 */
object AppLog {
    private const val TAG = "ListaFalada"
    private const val MAX_FILE_BYTES = 1_000_000L
    private const val MAX_MEMORY_LINES = 1500

    private val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private var file: File? = null
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    @Synchronized
    fun init(context: Context) {
        val f = File(context.filesDir, "diagnostico.log")
        file = f
        if (f.exists() && f.length() > MAX_FILE_BYTES) {
            // Fica só com a metade mais recente.
            val keep = f.readLines().takeLast(4000)
            f.writeText(keep.joinToString("\n", postfix = "\n"))
        }
        _lines.value = if (f.exists()) f.readLines().takeLast(MAX_MEMORY_LINES) else emptyList()
    }

    fun i(message: String) = write("I", message)
    fun w(message: String) = write("W", message)
    fun e(message: String, t: Throwable? = null) =
        write("E", if (t == null) message else "$message: ${t.javaClass.simpleName}: ${t.message}")

    @Synchronized
    private fun write(level: String, message: String) {
        val line = "${format.format(Date())} $level $message"
        when (level) {
            "E" -> Log.e(TAG, message)
            "W" -> Log.w(TAG, message)
            else -> Log.i(TAG, message)
        }
        try {
            file?.appendText(line + "\n")
        } catch (t: Throwable) {
            Log.e(TAG, "Falha a escrever o registo", t)
        }
        _lines.value = (_lines.value + line).takeLast(MAX_MEMORY_LINES)
    }

    @Synchronized
    fun readAll(maxChars: Int = 300_000): String {
        val text = file?.takeIf { it.exists() }?.readText() ?: ""
        return if (text.length > maxChars) text.takeLast(maxChars) else text
    }

    @Synchronized
    fun clear() {
        file?.writeText("")
        _lines.value = emptyList()
        i("Registo limpo")
    }

    fun path(): String = file?.absolutePath ?: "?"
}
