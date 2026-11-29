package pt.listafalada.app.service

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import pt.listafalada.app.log.AppLog

/**
 * Toca "silêncio" em loop para o sistema nos ver como um leitor de música ativo:
 * é isso que faz as teclas multimédia e de volume chegarem à nossa MediaSession com o ecrã bloqueado.
 * As amostras alternam entre +1 e −1 (≈ −90 dB, inaudível) em vez de zeros, para o caso de algum
 * sistema tratar "zeros absolutos" como áudio parado.
 */
class SilentPlayer {
    private var track: AudioTrack? = null

    fun start() {
        if (track != null) return
        try {
            val rate = 16_000
            val frames = rate // 1 segundo
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(frames * 2)
                .build()
            val samples = ShortArray(frames) { if (it % 2 == 0) 1 else -1 }
            t.write(samples, 0, samples.size)
            t.setLoopPoints(0, frames, -1)
            t.play()
            track = t
            AppLog.i("Áudio silencioso a tocar em loop")
        } catch (t: Throwable) {
            AppLog.e("Falha ao iniciar o áudio silencioso", t)
        }
    }

    fun stop() {
        track?.let {
            try { it.stop() } catch (_: Throwable) {}
            it.release()
            AppLog.i("Áudio silencioso parado")
        }
        track = null
    }
}
