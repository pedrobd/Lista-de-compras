package pt.listafalada.app.service

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import pt.listafalada.app.log.AppLog

/**
 * Ouve ~5 segundos com o SpeechRecognizer do sistema.
 * Tenta primeiro o reconhecedor no dispositivo (Android 12+); se não tiver pt-PT, passa para o normal
 * (com EXTRA_PREFER_OFFLINE) e lembra-se disso durante a sessão.
 * Tem de ser usado na thread principal.
 */
class VoiceListener(
    private val context: Context,
    private val onHeard: (List<String>) -> Unit,
    private val onFailed: (code: Int) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var useOnDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    private var active = false
    private var retried = false

    private val stopRunnable = Runnable {
        if (active) {
            AppLog.i("Reconhecimento: fim dos ${LISTEN_MS / 1000} s, a parar de ouvir")
            recognizer?.stopListening()
        }
    }
    private val giveUpRunnable = Runnable {
        if (active) {
            AppLog.w("Reconhecimento: sem resposta do reconhecedor, a cancelar")
            recognizer?.cancel()
            finish { onFailed(SpeechRecognizer.ERROR_SPEECH_TIMEOUT) }
        }
    }

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context) || useOnDevice

    fun start() {
        retried = false
        startInternal()
    }

    private fun startInternal() {
        val r = recognizer ?: create().also { recognizer = it }
        active = true
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-PT")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        try {
            r.startListening(intent)
        } catch (t: Throwable) {
            AppLog.e("Reconhecimento: startListening falhou", t)
            finish { onFailed(SpeechRecognizer.ERROR_CLIENT) }
            return
        }
        handler.postDelayed(stopRunnable, LISTEN_MS)
        handler.postDelayed(giveUpRunnable, GIVE_UP_MS)
    }

    private fun create(): SpeechRecognizer {
        val onDevice = useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        AppLog.i("Reconhecimento: a criar reconhecedor ${if (onDevice) "no dispositivo" else "normal (prefer offline)"}")
        val r = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        else SpeechRecognizer.createSpeechRecognizer(context)
        r.setRecognitionListener(listener)
        return r
    }

    fun cancel() {
        if (!active) return
        recognizer?.cancel()
        finish { }
    }

    fun destroy() {
        handler.removeCallbacks(stopRunnable)
        handler.removeCallbacks(giveUpRunnable)
        active = false
        recognizer?.destroy()
        recognizer = null
    }

    private fun finish(then: () -> Unit) {
        handler.removeCallbacks(stopRunnable)
        handler.removeCallbacks(giveUpRunnable)
        if (!active) return
        active = false
        then()
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = AppLog.i("Reconhecimento: pronto, a ouvir")
        override fun onBeginningOfSpeech() = AppLog.i("Reconhecimento: começou a falar")
        override fun onEndOfSpeech() = AppLog.i("Reconhecimento: acabou de falar")
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onResults(results: Bundle?) {
            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            finish { onHeard(list) }
        }

        override fun onError(error: Int) {
            if (!active) return
            AppLog.w("Reconhecimento: erro ${errorName(error)}")
            val languageProblem = error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED
            if (useOnDevice && languageProblem && !retried) {
                AppLog.w("Reconhecimento: o reconhecedor no dispositivo não serve, a usar o normal")
                handler.removeCallbacks(stopRunnable)
                handler.removeCallbacks(giveUpRunnable)
                useOnDevice = false
                retried = true
                recognizer?.destroy()
                recognizer = null
                startInternal()
                return
            }
            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT) {
                // Recria na próxima vez, para não ficar preso.
                recognizer?.destroy()
                recognizer = null
            }
            finish { onFailed(error) }
        }
    }

    companion object {
        const val LISTEN_MS = 5_000L
        private const val GIVE_UP_MS = 9_000L

        fun errorName(code: Int): String = when (code) {
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "NETWORK_TIMEOUT"
            SpeechRecognizer.ERROR_NETWORK -> "NETWORK (precisa de internet: falta o pacote offline pt-PT?)"
            SpeechRecognizer.ERROR_AUDIO -> "AUDIO (falha a gravar)"
            SpeechRecognizer.ERROR_SERVER -> "SERVER"
            SpeechRecognizer.ERROR_CLIENT -> "CLIENT"
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "SPEECH_TIMEOUT (não ouviu nada)"
            SpeechRecognizer.ERROR_NO_MATCH -> "NO_MATCH (não percebeu)"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "RECOGNIZER_BUSY"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "INSUFFICIENT_PERMISSIONS (microfone bloqueado?)"
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "TOO_MANY_REQUESTS"
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "SERVER_DISCONNECTED"
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "LANGUAGE_NOT_SUPPORTED (pt-PT)"
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "LANGUAGE_UNAVAILABLE (pt-PT por descarregar)"
            SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT -> "CANNOT_CHECK_SUPPORT"
            SpeechRecognizer.ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS -> "CANNOT_LISTEN_TO_DOWNLOAD_EVENTS"
            else -> "desconhecido ($code)"
        }
    }
}
