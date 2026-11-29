package pt.listafalada.app.session

/** Tudo o que o utilizador pode pedir, venha de uma tecla, da notificação ou da voz. */
sealed interface Command {
    data object Done : Command
    data object Skip : Command
    data object Missing : Command
    data object Repeat : Command
    data object HowMany : Command
    data object Undo : Command
    data class Add(val name: String) : Command
    data object PauseToggle : Command
    data object Listen : Command
}
