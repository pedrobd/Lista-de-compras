package pt.listafalada.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import pt.listafalada.app.session.SessionSnapshot

data class UiState(
    val running: Boolean = false,
    val paused: Boolean = false,
    val listening: Boolean = false,
    /** Última sessão (fica visível depois de terminar, para ver o que faltou). */
    val snapshot: SessionSnapshot? = null,
    val lastHeard: String? = null,
)

/** Ponte simples entre o serviço e o ecrã. */
object SessionStore {
    internal val mutable = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = mutable
}
