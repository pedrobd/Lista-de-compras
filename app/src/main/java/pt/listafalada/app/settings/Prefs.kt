package pt.listafalada.app.settings

import android.content.Context

/** O que cada tecla de volume faz com o ecrã bloqueado. */
enum class KeyAction(val label: String) {
    DONE("Feito"),
    LISTEN("Toca e fala"),
    REPEAT("Repetir"),
}

/**
 * Preferências mínimas (SharedPreferences). A persistência "a sério" (Room/DataStore) fica para a Fase 2.
 */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("lista_falada", Context.MODE_PRIVATE)

    var setupDone: Boolean
        get() = sp.getBoolean(KEY_SETUP_DONE, false)
        set(v) = sp.edit().putBoolean(KEY_SETUP_DONE, v).apply()

    /**
     * false (por defeito): volume + = feito, volume − = toca e fala.
     * true: trocado. Útil na Xiaomi, onde 2× volume − com o ecrã desligado pode abrir a câmara.
     */
    var volumeKeysSwapped: Boolean
        get() = sp.getBoolean(KEY_SWAPPED, false)
        set(v) = sp.edit().putBoolean(KEY_SWAPPED, v).apply()

    val volumeUpAction: KeyAction
        get() = if (volumeKeysSwapped) DEFAULT_VOLUME_DOWN else DEFAULT_VOLUME_UP
    val volumeDownAction: KeyAction
        get() = if (volumeKeysSwapped) DEFAULT_VOLUME_UP else DEFAULT_VOLUME_DOWN

    /**
     * Auriculares cujos botões mudam o volume (volume absoluto Bluetooth): a mudança de volume
     * multimédia durante a sessão é tratada como comando e o volume é reposto.
     */
    var headsetVolumeAsCommands: Boolean
        get() = sp.getBoolean(KEY_HEADSET_VOLUME, true)
        set(v) = sp.edit().putBoolean(KEY_HEADSET_VOLUME, v).apply()

    var lastExitInfoSeen: Long
        get() = sp.getLong(KEY_LAST_EXIT, 0L)
        set(v) = sp.edit().putLong(KEY_LAST_EXIT, v).apply()

    companion object {
        /** Mapeamento por defeito das teclas de volume. Muda aqui se quiseres outro. */
        val DEFAULT_VOLUME_UP = KeyAction.DONE
        val DEFAULT_VOLUME_DOWN = KeyAction.LISTEN

        /** Botões de volume dos auriculares (quando mudam o volume em vez de enviar teclas). */
        val HEADSET_VOLUME_UP = KeyAction.DONE
        val HEADSET_VOLUME_DOWN = KeyAction.REPEAT

        /** Intervalo mínimo entre teclas, para não saltar dois itens por engano. */
        const val KEY_DEBOUNCE_MS = 400L

        private const val KEY_SETUP_DONE = "setup_done"
        private const val KEY_SWAPPED = "volume_keys_swapped"
        private const val KEY_HEADSET_VOLUME = "headset_volume_as_commands"
        private const val KEY_LAST_EXIT = "last_exit_info_seen"
    }
}
