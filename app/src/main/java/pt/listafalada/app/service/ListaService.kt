package pt.listafalada.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.ToneGenerator
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.view.KeyEvent
import pt.listafalada.app.ListaFaladaApp
import pt.listafalada.app.R
import pt.listafalada.app.log.AppLog
import pt.listafalada.app.session.Command
import pt.listafalada.app.session.Phrases
import pt.listafalada.app.session.ShoppingSession
import pt.listafalada.app.session.SkipResult
import pt.listafalada.app.settings.KeyAction
import pt.listafalada.app.settings.Prefs
import pt.listafalada.app.ui.MainActivity

/**
 * Serviço em primeiro plano que conduz a sessão de compras com o ecrã bloqueado.
 *
 * Para o sistema, isto é um "leitor de música" ativo:
 *  - MediaSession ativa, sempre em PLAYING (senão as teclas de volume voltam para o sistema);
 *  - áudio silencioso em loop (para sermos a sessão que recebe as teclas multimédia);
 *  - volume remoto (VolumeProvider): as teclas de volume chegam aqui em vez de mudarem o volume.
 */
class ListaService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private lateinit var speaker: Speaker
    private lateinit var audioManager: AudioManager
    private val silent = SilentPlayer()

    private var session: ShoppingSession? = null
    private var mediaSession: MediaSession? = null
    private var voice: VoiceListener? = null
    private var focusRequest: AudioFocusRequest? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var tone: ToneGenerator? = null
    private var screenReceiverRegistered = false

    private var paused = false
    private var listening = false
    private var finishing = false
    private var lastHeard: String? = null
    private var lastKeyAt = 0L
    private var micTypeActive = false

    /** Volume multimédia "de referência" durante a sessão (para os auriculares que mudam o volume). */
    private var baselineVolume = -1
    private var ignoreVolumeUntil = 0L
    private var volumeWatchRegistered = false

    // ---------------------------------------------------------------- ciclo de vida

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        audioManager = getSystemService(AudioManager::class.java)
        speaker = Speaker(this)
        AppLog.i("Serviço criado")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_START) {
            if (session == null) {
                beginSession()
            } else {
                // Cada startForegroundService exige um startForeground, mesmo com a sessão já a correr.
                AppLog.i("Começar: a sessão já está a decorrer")
                goForeground()
            }
            return START_NOT_STICKY
        }
        if (session == null) {
            AppLog.w("Ação ${action ?: "(nenhuma)"} ignorada: não há sessão")
            if (mediaSession == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        when (action) {
            ACTION_STOP -> stopSession("parado pelo utilizador")
            ACTION_DONE -> dispatch(Command.Done, "notificação/app")
            ACTION_SKIP -> dispatch(Command.Skip, "notificação/app")
            ACTION_MISSING -> dispatch(Command.Missing, "notificação/app")
            ACTION_REPEAT -> dispatch(Command.Repeat, "app")
            ACTION_UNDO -> dispatch(Command.Undo, "app")
            ACTION_HOW_MANY -> dispatch(Command.HowMany, "app")
            ACTION_PAUSE -> dispatch(Command.PauseToggle, "app")
            ACTION_LISTEN -> dispatch(Command.Listen, "app")
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        AppLog.w("App removida das recentes (deslizada). O serviço devia continuar; na Xiaomi pode ser morto.")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (session != null) stopSession("serviço destruído pelo sistema", fromDestroy = true)
        speaker.shutdown()
        AppLog.i("Serviço destruído")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ---------------------------------------------------------------- sessão

    private fun beginSession() {
        val s = ShoppingSession(Phrases.SAMPLE_ITEMS)
        session = s
        paused = false
        listening = false
        finishing = false
        lastHeard = null

        createMediaSession()
        if (!goForeground()) {
            session = null
            releaseMediaSession()
            stopSelf()
            return
        }
        acquireWakeLock()
        requestAudioFocus()
        silent.start()
        registerScreenReceiver()
        startVolumeWatch()
        handler.postDelayed(heartbeat, HEARTBEAT_MS)

        AppLog.i("Sessão iniciada com ${s.snapshot().total} itens · volume + = ${prefs.volumeUpAction.label}, volume − = ${prefs.volumeDownAction.label}")
        publish()
        speaker.speak(Phrases.start(s.snapshot()))
    }

    private fun stopSession(reason: String, fromDestroy: Boolean = false) {
        val s = session ?: return
        AppLog.i("Sessão terminada: $reason")
        val last = s.snapshot()
        session = null
        handler.removeCallbacksAndMessages(null)

        voice?.destroy()
        voice = null
        listening = false
        if (!finishing) speaker.stop()
        finishing = false
        silent.stop()
        tone?.release()
        tone = null
        releaseMediaSession()
        abandonAudioFocus()
        releaseWakeLock()
        unregisterScreenReceiver()
        stopVolumeWatch()

        SessionStore.mutable.value = UiState(running = false, snapshot = last, lastHeard = lastHeard)
        if (!fromDestroy) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** Executa um comando, venha de onde vier. */
    private fun dispatch(command: Command, source: String) {
        val s = session ?: return
        if (finishing) return
        AppLog.i("Comando: ${command.describe()} ($source)")

        if (listening && command != Command.Listen) {
            voice?.cancel()
            listening = false
        }
        if (paused && command != Command.PauseToggle && command != Command.Listen) {
            // Qualquer comando tira da pausa.
            paused = false
            requestAudioFocus()
        }

        when (command) {
            Command.Done -> if (s.markDone()) afterAdvance("")
            Command.Missing -> if (s.markMissing()) afterAdvance("Em falta.")
            Command.Skip -> when (s.skip()) {
                SkipResult.SKIPPED -> say("Fica para depois. ${Phrases.next(s.snapshot())}")
                SkipResult.ONLY_ONE_LEFT -> say("É o último, não dá para saltar. Diz feito ou não há.")
                SkipResult.NOTHING -> Unit
            }
            Command.Repeat -> say(Phrases.current(s.snapshot()))
            Command.HowMany -> say(Phrases.howMany(s.snapshot()))
            Command.Undo -> say(
                if (s.undo()) "Voltei atrás. ${Phrases.current(s.snapshot())}" else "Não há nada para desfazer."
            )
            is Command.Add -> {
                s.add(command.name)
                say("Adicionei ${command.name}. ${Phrases.current(s.snapshot())}")
            }
            Command.PauseToggle -> if (paused) {
                paused = false
                requestAudioFocus()
                say("Continuamos. ${Phrases.current(s.snapshot())}")
            } else {
                paused = true
                say("Em pausa.")
            }
            Command.Listen -> startListening()
        }
        publish()
    }

    private fun afterAdvance(prefix: String) {
        val snap = session?.snapshot() ?: return
        if (snap.finished) {
            finishSession()
        } else {
            say("$prefix ${Phrases.next(snap)}".trim())
        }
    }

    private fun finishSession() {
        val snap = session?.snapshot() ?: return
        finishing = true
        publish()
        val end = Runnable { stopSession("lista concluída") }
        speaker.speak(Phrases.finish(snap)) { handler.post(end) }
        handler.postDelayed(end, 15_000) // segurança, se o TTS não avisar o fim
    }

    private fun say(text: String) = speaker.speak(text)

    // ---------------------------------------------------------------- toca e fala

    private fun startListening() {
        if (listening) {
            AppLog.i("Toca e fala: cancelado (tecla carregada outra vez)")
            voice?.cancel()
            listening = false
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            AppLog.w("Toca e fala: falta a permissão RECORD_AUDIO")
            say("Falta a permissão do microfone.")
            return
        }
        if (!micTypeActive) {
            AppLog.w("Toca e fala: o serviço não arrancou com o tipo microfone; com o ecrã bloqueado o reconhecimento pode falhar")
        }
        val v = voice ?: VoiceListener(this, ::onHeard, ::onListenFailed).also { voice = it }
        if (!v.isAvailable()) {
            AppLog.e("Toca e fala: não há serviço de reconhecimento de voz no telemóvel")
            say("O reconhecimento de voz não está disponível.")
            return
        }
        speaker.stop()
        listening = true
        beep()
        // Pequena pausa para o bip não entrar na gravação.
        handler.postDelayed({ if (listening) v.start() }, 350)
    }

    private fun onHeard(alternatives: List<String>) {
        listening = false
        AppLog.i("Ouvido: ${if (alternatives.isEmpty()) "(nada)" else alternatives.joinToString(" | ") { "\"$it\"" }}")
        lastHeard = alternatives.firstOrNull()
        val command = pt.listafalada.app.session.CommandParser.parseFirst(alternatives)
        if (command == null) {
            AppLog.i("Comando por voz: não percebi")
            say("Não percebi.")
            publish()
        } else {
            dispatch(command, "voz")
        }
    }

    private fun onListenFailed(code: Int) {
        listening = false
        when (code) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> say("Não percebi.")
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> say("O microfone está bloqueado.")
            else -> say("Não consegui ouvir.")
        }
        publish()
    }

    private fun beep() {
        try {
            val t = tone ?: ToneGenerator(AudioManager.STREAM_MUSIC, 90).also { tone = it }
            t.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
        } catch (t: Throwable) {
            AppLog.w("Não consegui tocar o bip (${t.message})")
        }
    }

    // ---------------------------------------------------------------- teclas

    /** true se a tecla deve ser tratada; false se veio cedo demais (debounce). */
    private fun debounced(): Boolean {
        val now = SystemClock.elapsedRealtime()
        val ok = now - lastKeyAt >= Prefs.KEY_DEBOUNCE_MS
        lastKeyAt = now // também conta as ignoradas: manter a tecla carregada só dispara uma vez
        return ok
    }

    private val volumeProvider = object : VolumeProvider(VOLUME_CONTROL_RELATIVE, 100, 50) {
        override fun onAdjustVolume(direction: Int) {
            if (direction == 0) return
            val up = direction > 0
            val ok = debounced()
            AppLog.i("Tecla: volume ${if (up) "+" else "−"}${if (ok) "" else " (ignorada: debounce)"}")
            if (!ok) return
            val action = if (up) prefs.volumeUpAction else prefs.volumeDownAction
            dispatch(action.toCommand(), "tecla volume ${if (up) "+" else "−"}")
        }

        override fun onSetVolumeTo(volume: Int) {
            AppLog.i("Volume remoto: pedido para pôr em $volume (ignorado)")
        }
    }

    private fun KeyAction.toCommand(): Command = when (this) {
        KeyAction.DONE -> Command.Done
        KeyAction.LISTEN -> Command.Listen
        KeyAction.REPEAT -> Command.Repeat
    }

    // ---------------------------------------------------------------- auriculares que mudam o volume

    /*
     * Muitos auriculares Bluetooth mandam "volume +/−" como volume absoluto (AVRCP): o Android muda o
     * volume diretamente, sem passar pela MediaSession nem pelo VolumeProvider. A única forma de os
     * apanhar é ver o volume multimédia mudar, tratar isso como comando e repor o volume.
     */
    private val volumeChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1) == AudioManager.STREAM_MUSIC) onMusicVolumeChanged()
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = onOutputChanged("ligado", addedDevices)
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = onOutputChanged("desligado", removedDevices)
    }

    private fun onOutputChanged(what: String, devices: Array<out AudioDeviceInfo>) {
        val outputs = devices.filter { it.isSink }
        if (outputs.isEmpty() || session == null) return
        AppLog.i("Áudio: $what ${outputs.joinToString { it.productName.toString() + " (tipo " + it.type + ")" }}")
        // Ao trocar de saída o volume muda sozinho: não é um comando.
        ignoreVolumeUntil = SystemClock.elapsedRealtime() + 2500
        handler.postDelayed({ resetBaselineVolume() }, 1500)
    }

    private fun startVolumeWatch() {
        if (volumeWatchRegistered) return
        resetBaselineVolume()
        val filter = IntentFilter(VOLUME_CHANGED_ACTION)
        // Difusão do sistema não documentada mas estável; EXPORTED para garantir que chega.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(volumeChangedReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(volumeChangedReceiver, filter)
        }
        audioManager.registerAudioDeviceCallback(deviceCallback, handler)
        // O callback anuncia logo os dispositivos atuais: ignora esse arranque.
        ignoreVolumeUntil = SystemClock.elapsedRealtime() + 1500
        volumeWatchRegistered = true
    }

    private fun stopVolumeWatch() {
        if (!volumeWatchRegistered) return
        try { unregisterReceiver(volumeChangedReceiver) } catch (_: Throwable) {}
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        volumeWatchRegistered = false
        baselineVolume = -1
    }

    /** Guarda o volume atual; se estiver no máximo/mínimo, afasta 1 nível para o +/− se notar. */
    private fun resetBaselineVolume() {
        if (session == null) return
        val stream = AudioManager.STREAM_MUSIC
        var v = audioManager.getStreamVolume(stream)
        val max = audioManager.getStreamMaxVolume(stream)
        val min = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) audioManager.getStreamMinVolume(stream) else 0
        if (prefs.headsetVolumeAsCommands && (v >= max || v <= min)) {
            val adjusted = if (v >= max) max - 1 else min + 1
            AppLog.i("Volume multimédia em $v (limite): a pôr em $adjusted para os botões dos auriculares funcionarem nos dois sentidos")
            baselineVolume = adjusted
            audioManager.setStreamVolume(stream, adjusted, 0)
            v = adjusted
        }
        baselineVolume = v
        AppLog.i("Volume multimédia de referência: $v de $max")
    }

    private fun onMusicVolumeChanged() {
        if (session == null || baselineVolume < 0) return
        val now = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (now == baselineVolume) return // a nossa própria reposição
        val up = now > baselineVolume
        if (SystemClock.elapsedRealtime() < ignoreVolumeUntil) {
            AppLog.i("Volume multimédia mudou $baselineVolume → $now (troca de saída, ignorado)")
            baselineVolume = now
            return
        }
        if (!prefs.headsetVolumeAsCommands) {
            AppLog.i("Volume multimédia mudou $baselineVolume → $now (comandos por volume desligados)")
            baselineVolume = now
            return
        }
        val ok = debounced()
        AppLog.i("Volume multimédia mudou $baselineVolume → $now: botão ${if (up) "+" else "−"} dos auriculares${if (ok) "" else " (ignorado: debounce)"}")
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, baselineVolume, 0)
        if (!ok) return
        val action = if (up) Prefs.HEADSET_VOLUME_UP else Prefs.HEADSET_VOLUME_DOWN
        dispatch(action.toCommand(), "auricular volume ${if (up) "+" else "−"}")
    }

    private val mediaCallback = object : MediaSession.Callback() {
        override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
            val event = mediaButtonIntent.keyEvent() ?: return super.onMediaButtonEvent(mediaButtonIntent)
            if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return true
            val name = KeyEvent.keyCodeToString(event.keyCode)
            val command = when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT -> Command.Done
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> Command.Repeat
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK,
                KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> Command.PauseToggle
                else -> {
                    AppLog.i("Tecla multimédia não usada: $name")
                    return super.onMediaButtonEvent(mediaButtonIntent)
                }
            }
            val ok = debounced()
            AppLog.i("Tecla multimédia: $name${if (ok) "" else " (ignorada: debounce)"}")
            if (ok) dispatch(command, "auricular $name")
            return true
        }

        // Estes chegam dos controlos multimédia do ecrã de bloqueio / painel (Android 13+).
        override fun onSkipToNext() = dispatch(Command.Done, "controlo multimédia")
        override fun onSkipToPrevious() = dispatch(Command.Repeat, "controlo multimédia")
        override fun onPlay() { if (paused) dispatch(Command.PauseToggle, "controlo multimédia") }
        override fun onPause() { if (!paused) dispatch(Command.PauseToggle, "controlo multimédia") }
        override fun onStop() = stopSession("parado no controlo multimédia")
        override fun onCustomAction(action: String, extras: Bundle?) {
            when (action) {
                CUSTOM_SKIP -> dispatch(Command.Skip, "controlo multimédia")
                CUSTOM_MISSING -> dispatch(Command.Missing, "controlo multimédia")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun Intent.keyEvent(): KeyEvent? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        else getParcelableExtra(Intent.EXTRA_KEY_EVENT)

    // ---------------------------------------------------------------- MediaSession

    private fun createMediaSession() {
        if (mediaSession != null) return
        mediaSession = MediaSession(this, "ListaFalada").apply {
            setCallback(mediaCallback, handler)
            setSessionActivity(openAppIntent())
            setPlaybackToRemote(volumeProvider)
            isActive = true
        }
        AppLog.i("MediaSession ativa, teclas de volume entregues à app")
        updateMediaSession()
    }

    private fun releaseMediaSession() {
        mediaSession?.apply {
            // Devolve o controlo do volume ao sistema.
            setPlaybackToLocal(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_STOPPED, 0, 0f).build())
            isActive = false
            release()
            AppLog.i("MediaSession libertada, teclas de volume devolvidas ao sistema")
        }
        mediaSession = null
    }

    private fun updateMediaSession() {
        val ms = mediaSession ?: return
        val snap = session?.snapshot()
        // Fica sempre em PLAYING durante a sessão: em PAUSED o sistema deixa de nos dar as teclas de volume.
        val state = PlaybackState.Builder()
            .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
            .setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP
            )
            .addCustomAction(PlaybackState.CustomAction.Builder(CUSTOM_SKIP, "Saltar", R.drawable.ic_skip).build())
            .addCustomAction(PlaybackState.CustomAction.Builder(CUSTOM_MISSING, "Não há", R.drawable.ic_missing).build())
            .build()
        ms.setPlaybackState(state)
        ms.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, snap?.current?.name ?: "Lista de compras")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, statusLine())
                .build()
        )
    }

    // ---------------------------------------------------------------- notificação

    private fun notificationTitle(): String {
        val snap = session?.snapshot() ?: return "Lista de compras"
        val current = snap.current ?: return "Lista de compras: concluída"
        return "Lista de compras: ${snap.position} de ${snap.total} — ${current.name}"
    }

    private fun statusLine(): String {
        val snap = session?.snapshot()
        return when {
            finishing -> "A terminar…"
            listening -> "A ouvir…"
            paused -> "Em pausa"
            snap != null -> "Lista de compras: ${snap.position} de ${snap.total}"
            else -> "Lista de compras"
        }
    }

    private fun buildNotification(): Notification {
        val text = when {
            listening -> "A ouvir…"
            paused -> "Em pausa · carrega em play/pausa para continuar"
            else -> "Vol + = ${prefs.volumeUpAction.label} · Vol − = ${prefs.volumeDownAction.label}"
        }
        val builder = Notification.Builder(this, ListaFaladaApp.CHANNEL_SESSION)
            .setSmallIcon(R.drawable.ic_stat_cart)
            .setContentTitle(notificationTitle())
            .setContentText(text)
            .setContentIntent(openAppIntent())
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(action(R.drawable.ic_done, "Feito", ACTION_DONE))
            .addAction(action(R.drawable.ic_skip, "Saltar", ACTION_SKIP))
            .addAction(action(R.drawable.ic_missing, "Não há", ACTION_MISSING))
        mediaSession?.let {
            builder.setStyle(
                Notification.MediaStyle()
                    .setMediaSession(it.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    private fun action(icon: Int, title: String, serviceAction: String): Notification.Action {
        val pi = PendingIntent.getService(
            this, serviceAction.hashCode(),
            Intent(this, ListaService::class.java).setAction(serviceAction),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Action.Builder(Icon.createWithResource(this, icon), title, pi).build()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** startForeground com mediaPlayback e, se houver permissão, microfone. */
    private fun goForeground(): Boolean {
        val hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                // O tipo "microphone" só existe no Android 11+; no 10 o microfone em segundo plano não é restrito.
                if (hasMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                try {
                    startForeground(NOTIFICATION_ID, buildNotification(), types)
                    micTypeActive = hasMic
                } catch (e: SecurityException) {
                    AppLog.e("startForeground com microfone recusado, a tentar só mediaPlayback", e)
                    startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                    micTypeActive = false
                }
            } else {
                startForeground(NOTIFICATION_ID, buildNotification())
                micTypeActive = hasMic
            }
            AppLog.i("Serviço em primeiro plano (microfone: ${if (micTypeActive) "sim" else "não"})")
            true
        } catch (t: Throwable) {
            AppLog.e("Não consegui pôr o serviço em primeiro plano", t)
            false
        }
    }

    private fun publish() {
        val snap = session?.snapshot()
        SessionStore.mutable.value = UiState(
            running = session != null,
            paused = paused,
            listening = listening,
            snapshot = snap ?: SessionStore.mutable.value.snapshot,
            lastHeard = lastHeard,
        )
        updateMediaSession()
        if (session != null) {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
        }
    }

    // ---------------------------------------------------------------- audio focus

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> AppLog.i("Foco de áudio: recuperado")
            AudioManager.AUDIOFOCUS_LOSS -> {
                AppLog.w("Foco de áudio: perdido (outra app começou a tocar)")
                if (!listening && session != null && !finishing) {
                    speaker.stop()
                    paused = true
                    publish()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                // O reconhecedor de voz às vezes pede o foco: aí ignoramos.
                AppLog.w("Foco de áudio: perdido temporariamente${if (listening) " (a ouvir, ignorado)" else ""}")
                if (!listening) speaker.stop()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> AppLog.i("Foco de áudio: baixar volume (ignorado)")
        }
    }

    private fun requestAudioFocus() {
        val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusListener, handler)
            .build()
            .also { focusRequest = it }
        val result = audioManager.requestAudioFocus(req)
        AppLog.i("Foco de áudio pedido: ${if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) "concedido" else "recusado ($result)"}")
    }

    private fun abandonAudioFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    // ---------------------------------------------------------------- diagnóstico

    private val heartbeat = object : Runnable {
        override fun run() {
            val snap = session?.snapshot() ?: return
            val screenOn = getSystemService(PowerManager::class.java).isInteractive
            AppLog.i("Batimento: vivo · ecrã ${if (screenOn) "ligado" else "desligado"} · ${snap.position} de ${snap.total}${if (paused) " · em pausa" else ""}")
            handler.postDelayed(this, HEARTBEAT_MS)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> AppLog.i("Ecrã desligado")
                Intent.ACTION_SCREEN_ON -> AppLog.i("Ecrã ligado")
                Intent.ACTION_USER_PRESENT -> AppLog.i("Telemóvel desbloqueado")
            }
        }
    }

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }
        screenReceiverRegistered = true
    }

    private fun unregisterScreenReceiver() {
        if (!screenReceiverRegistered) return
        try { unregisterReceiver(screenReceiver) } catch (_: Throwable) {}
        screenReceiverRegistered = false
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ListaFalada:sessao")
            .apply { acquire(3 * 60 * 60 * 1000L) } // no máximo 3 h
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun Command.describe(): String = when (this) {
        Command.Done -> "feito"
        Command.Skip -> "saltar"
        Command.Missing -> "não há"
        Command.Repeat -> "repetir"
        Command.HowMany -> "quantos faltam"
        Command.Undo -> "desfazer"
        is Command.Add -> "adicionar \"$name\""
        Command.PauseToggle -> if (paused) "continuar" else "pausa"
        Command.Listen -> "toca e fala"
    }

    companion object {
        private const val NOTIFICATION_ID = 1
        private const val HEARTBEAT_MS = 60_000L

        const val ACTION_START = "pt.listafalada.action.START"
        const val ACTION_STOP = "pt.listafalada.action.STOP"
        const val ACTION_DONE = "pt.listafalada.action.DONE"
        const val ACTION_SKIP = "pt.listafalada.action.SKIP"
        const val ACTION_MISSING = "pt.listafalada.action.MISSING"
        const val ACTION_REPEAT = "pt.listafalada.action.REPEAT"
        const val ACTION_UNDO = "pt.listafalada.action.UNDO"
        const val ACTION_HOW_MANY = "pt.listafalada.action.HOW_MANY"
        const val ACTION_PAUSE = "pt.listafalada.action.PAUSE"
        const val ACTION_LISTEN = "pt.listafalada.action.LISTEN"

        private const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
        private const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"

        private const val CUSTOM_SKIP = "skip"
        private const val CUSTOM_MISSING = "missing"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, ListaService::class.java).setAction(ACTION_START))
        }

        fun send(context: Context, action: String) {
            if (!SessionStore.state.value.running) return
            context.startService(Intent(context, ListaService::class.java).setAction(action))
        }
    }
}
