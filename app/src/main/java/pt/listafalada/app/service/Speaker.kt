package pt.listafalada.app.service

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import pt.listafalada.app.log.AppLog
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** TextToSpeech em pt-PT (com recurso a "pt"). Cada fala interrompe a anterior. */
class Speaker(context: Context) {

    private val handler = Handler(Looper.getMainLooper())
    private val callbacks = ConcurrentHashMap<String, () -> Unit>()
    private var counter = 0
    private var ready = false
    private var pending: Pair<String, (() -> Unit)?>? = null
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        handler.post { onInit(status) }
    }

    private fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            AppLog.e("TTS: falhou a iniciar (status=$status). Há algum motor de voz instalado?")
            return
        }
        val ptPt = Locale.forLanguageTag("pt-PT")
        val result = tts.setLanguage(ptPt)
        if (result < 0) {
            AppLog.w("TTS: pt-PT indisponível (código $result), a tentar \"pt\"")
            val fallback = tts.setLanguage(Locale.forLanguageTag("pt"))
            if (fallback < 0) AppLog.e("TTS: português indisponível (código $fallback). Instala a voz em Definições › Idioma › Texto para voz.")
        }
        // Prefere uma voz pt-PT que funcione sem internet.
        try {
            tts.voices
                ?.filter { it.locale.language == "pt" && it.locale.country == "PT" && !it.isNetworkConnectionRequired }
                ?.maxByOrNull { it.quality }
                ?.let { tts.voice = it }
        } catch (t: Throwable) {
            AppLog.w("TTS: não consegui listar as vozes (${t.message})")
        }
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onDone(utteranceId: String?) {
                val cb = utteranceId?.let { callbacks.remove(it) } ?: return
                handler.post(cb)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = onError(utteranceId, -1)

            override fun onError(utteranceId: String?, errorCode: Int) {
                AppLog.e("TTS: erro ao falar (código $errorCode)")
                val cb = utteranceId?.let { callbacks.remove(it) } ?: return
                handler.post(cb)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                utteranceId?.let { callbacks.remove(it) }
            }
        })
        ready = true
        AppLog.i("TTS pronto: motor=${tts.defaultEngine}, voz=${tts.voice?.name}, idioma=${tts.voice?.locale}")
        pending?.let { (text, cb) -> pending = null; speak(text, cb) }
    }

    /** Fala [text]. [onDone] corre no fim (ou se der erro), mas não se a fala for interrompida. */
    fun speak(text: String, onDone: (() -> Unit)? = null) {
        if (text.isBlank()) { onDone?.invoke(); return }
        AppLog.i("Fala: \"$text\"")
        if (!ready) {
            pending = text to onDone
            return
        }
        val id = "u${counter++}"
        onDone?.let { callbacks[id] = it }
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1f) }
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, id) == TextToSpeech.ERROR) {
            AppLog.e("TTS: speak() devolveu ERROR")
            callbacks.remove(id)?.invoke()
        }
    }

    fun stop() {
        pending = null
        if (ready) tts.stop()
    }

    fun shutdown() {
        callbacks.clear()
        tts.stop()
        tts.shutdown()
    }
}
