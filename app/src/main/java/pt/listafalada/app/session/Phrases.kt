package pt.listafalada.app.session

/** Frases ditas pela app. Ficam juntas para ser fácil afinar o texto. */
object Phrases {
    val SAMPLE_ITEMS = listOf("Bananas", "Pão", "Leite", "Queijo fresco", "Detergente")

    fun start(s: SessionSnapshot): String {
        val first = s.current?.name ?: return finish(s)
        return if (s.total == 1) "É só uma coisa: $first." else "São ${s.total} coisas. Primeiro: $first."
    }

    /** "Próximo: X." ou "Último: X." */
    fun next(s: SessionSnapshot): String {
        val item = s.current?.name ?: return ""
        return if (s.remaining == 1) "Último: $item." else "Próximo: $item."
    }

    fun current(s: SessionSnapshot): String {
        val item = s.current?.name ?: return ""
        return if (s.remaining == 1) "Último: $item." else "Agora: $item."
    }

    fun howMany(s: SessionSnapshot): String {
        val names = s.pending.map { it.name }
        return when (names.size) {
            0 -> "Já não falta nada."
            1 -> "Falta 1: ${names[0]}."
            else -> "Faltam ${names.size}: ${joinPt(names)}."
        }
    }

    fun finish(s: SessionSnapshot): String =
        if (s.missing.isEmpty()) "Pronto, tens tudo."
        else "Pronto. Ficou em falta: ${joinPt(s.missing.map { it.name })}."

    fun joinPt(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + " e " + items.last()
    }
}
