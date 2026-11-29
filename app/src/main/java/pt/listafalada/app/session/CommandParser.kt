package pt.listafalada.app.session

import java.text.Normalizer
import java.util.Locale

/**
 * Interpreta o que o reconhecedor de voz devolveu, por correspondência simples de palavras.
 * Normaliza (minúsculas, sem acentos, sem pontuação) e procura as frases mais longas primeiro,
 * para "não há" ganhar a qualquer frase de uma só palavra.
 */
object CommandParser {

    private val PT = Locale.forLanguageTag("pt-PT")

    private val ADD_VERBS = setOf(
        "adiciona", "adicionar", "adicione", "acrescenta", "acrescentar", "acrescente",
    )
    private val ARTICLES = setOf("o", "a", "os", "as", "um", "uma", "uns", "umas")

    private val PHRASES: List<Pair<List<String>, Command>> = buildList {
        fun put(command: Command, vararg phrases: String) =
            phrases.forEach { add(it.split(" ") to command) }

        put(Command.Done, "feito", "feita", "ja esta", "ja ta", "tenho", "ok", "okay", "proximo", "siga")
        put(Command.Skip, "salta", "saltar", "depois", "passa", "passar")
        // "não à" é o mesmo som que "não há" e o reconhecedor às vezes escreve-o assim.
        put(Command.Missing, "nao ha", "nao a", "nao havia", "nao tem", "esgotado", "esgotada", "esgotou")
        put(Command.Repeat, "repete", "repetir", "outra vez")
        put(Command.HowMany, "quantos faltam", "quantas faltam", "quanto falta", "o que falta")
        put(Command.Undo, "volta", "voltar", "desfaz", "desfazer")
    }.sortedByDescending { (words, _) -> words.size * 1000 + words.sumOf { it.length } }

    fun normalizeWord(word: String): String =
        Normalizer.normalize(word.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9]"), "")

    /** Devolve o comando reconhecido, ou null se não percebeu. */
    fun parse(text: String): Command? {
        val words = text.trim().split(Regex("\\s+"))
            .map { it to normalizeWord(it) }
            .filter { it.second.isNotEmpty() }
        if (words.isEmpty()) return null

        // "adiciona X" / "acrescenta X": tudo o que vem a seguir ao verbo é o nome do item.
        val verbIndex = words.indexOfFirst { it.second in ADD_VERBS }
        if (verbIndex >= 0) {
            var rest = words.drop(verbIndex + 1)
            if (rest.firstOrNull()?.second in ARTICLES) rest = rest.drop(1)
            val name = rest.joinToString(" ") { (original, _) -> original.trim { !it.isLetterOrDigit() } }.trim()
            return if (name.isEmpty()) null else Command.Add(name.replaceFirstChar { it.titlecase(PT) })
        }

        val tokens = words.map { it.second }
        return PHRASES.firstOrNull { (phrase, _) -> tokens.containsSequence(phrase) }?.second
    }

    /** Tenta cada alternativa do reconhecedor, pela ordem de confiança. */
    fun parseFirst(alternatives: List<String>): Command? = alternatives.firstNotNullOfOrNull { parse(it) }

    private fun List<String>.containsSequence(seq: List<String>): Boolean {
        if (seq.size > size) return false
        for (start in 0..size - seq.size) {
            if (seq.indices.all { this[start + it] == seq[it] }) return true
        }
        return false
    }
}
