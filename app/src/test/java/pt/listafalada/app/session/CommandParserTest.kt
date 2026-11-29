package pt.listafalada.app.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommandParserTest {

    private fun p(text: String) = CommandParser.parse(text)

    @Test fun done() {
        listOf("feito", "Já está", "tenho", "OK", "próximo", "siga", "já está, siga").forEach {
            assertEquals(it, Command.Done, p(it))
        }
    }

    @Test fun skip() {
        listOf("salta", "depois", "passa", "Salta isso").forEach { assertEquals(it, Command.Skip, p(it)) }
    }

    @Test fun missing() {
        listOf("não há", "Não tem", "esgotado", "nao ha", "não há, próximo", "não tenho... não tem").forEach {
            assertEquals(it, Command.Missing, p(it))
        }
    }

    @Test fun repeatHowManyUndo() {
        assertEquals(Command.Repeat, p("repete"))
        assertEquals(Command.Repeat, p("outra vez"))
        assertEquals(Command.HowMany, p("quantos faltam"))
        assertEquals(Command.HowMany, p("o que falta?"))
        assertEquals(Command.Undo, p("volta"))
        assertEquals(Command.Undo, p("desfaz"))
    }

    @Test fun add() {
        assertEquals(Command.Add("Atum"), p("adiciona atum"))
        assertEquals(Command.Add("Papel higiénico"), p("Acrescenta o papel higiénico."))
        assertEquals(Command.Add("Ok de frango"), p("adiciona ok de frango")) // o verbo ganha às outras palavras
        assertNull(p("adiciona"))
    }

    @Test fun unknown() {
        assertNull(p(""))
        assertNull(p("bom dia"))
        assertNull(p("tenhoo")) // só palavras inteiras
    }

    @Test fun firstAlternativeThatParses() {
        assertEquals(Command.Missing, CommandParser.parseFirst(listOf("não à", "não há")))
        assertEquals(Command.Done, CommandParser.parseFirst(listOf("feio", "feito")))
    }
}
