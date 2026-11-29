package pt.listafalada.app.session

data class Item(val id: Int, val name: String)

/** Fotografia imutável do estado da sessão. O primeiro de [pending] é o item atual. */
data class SessionSnapshot(
    val pending: List<Item>,
    val done: List<Item>,
    val missing: List<Item>,
) {
    val current: Item? get() = pending.firstOrNull()
    val total: Int get() = pending.size + done.size + missing.size
    val handled: Int get() = done.size + missing.size

    /** Posição do item atual, a começar em 1 ("2 de 5"). */
    val position: Int get() = handled + 1
    val remaining: Int get() = pending.size
    val finished: Boolean get() = pending.isEmpty()
}

enum class SkipResult { SKIPPED, ONLY_ONE_LEFT, NOTHING }

/**
 * Fila de compras. Sem Android: é testável na JVM.
 * Cada alteração guarda uma fotografia para permitir "desfazer".
 */
class ShoppingSession(names: List<String>) {
    private var nextId = 0
    private val pending = ArrayDeque(names.map { Item(nextId++, it) })
    private val done = mutableListOf<Item>()
    private val missing = mutableListOf<Item>()
    private val history = ArrayDeque<SessionSnapshot>()

    fun snapshot() = SessionSnapshot(pending.toList(), done.toList(), missing.toList())

    fun markDone(): Boolean {
        val item = pending.firstOrNull() ?: return false
        save()
        pending.removeFirst()
        done += item
        return true
    }

    fun markMissing(): Boolean {
        val item = pending.firstOrNull() ?: return false
        save()
        pending.removeFirst()
        missing += item
        return true
    }

    /** Manda o item atual para o fim da fila. */
    fun skip(): SkipResult {
        if (pending.isEmpty()) return SkipResult.NOTHING
        if (pending.size == 1) return SkipResult.ONLY_ONE_LEFT
        save()
        pending.addLast(pending.removeFirst())
        return SkipResult.SKIPPED
    }

    fun add(name: String) {
        save()
        pending.addLast(Item(nextId++, name))
    }

    fun undo(): Boolean {
        val previous = history.removeLastOrNull() ?: return false
        pending.clear(); pending.addAll(previous.pending)
        done.clear(); done.addAll(previous.done)
        missing.clear(); missing.addAll(previous.missing)
        return true
    }

    private fun save() {
        history.addLast(snapshot())
        if (history.size > MAX_HISTORY) history.removeFirst()
    }

    companion object {
        private const val MAX_HISTORY = 50
    }
}
