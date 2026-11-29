package pt.listafalada.app.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShoppingSessionTest {

    private fun names(s: SessionSnapshot) = s.pending.map { it.name }

    @Test fun flow() {
        val s = ShoppingSession(Phrases.SAMPLE_ITEMS)
        assertEquals("São 5 coisas. Primeiro: Bananas.", Phrases.start(s.snapshot()))
        s.markDone()
        assertEquals(2, s.snapshot().position)
        assertEquals("Próximo: Pão.", Phrases.next(s.snapshot()))
        assertEquals(SkipResult.SKIPPED, s.skip())
        assertEquals(listOf("Leite", "Queijo fresco", "Detergente", "Pão"), names(s.snapshot()))
        s.markMissing()
        assertEquals(listOf("Leite"), s.snapshot().missing.map { it.name })
        s.markDone(); s.markDone()
        assertEquals("Último: Pão.", Phrases.next(s.snapshot()))
        assertEquals(SkipResult.ONLY_ONE_LEFT, s.skip())
        s.markDone()
        assertTrue(s.snapshot().finished)
        assertEquals("Pronto. Ficou em falta: Leite.", Phrases.finish(s.snapshot()))
    }

    @Test fun undoRestores() {
        val s = ShoppingSession(listOf("A", "B"))
        assertFalse(s.undo())
        s.markDone()
        s.add("C")
        assertTrue(s.undo())
        assertEquals(listOf("B"), names(s.snapshot()))
        assertTrue(s.undo())
        assertEquals(listOf("A", "B"), names(s.snapshot()))
        assertEquals(1, s.snapshot().position)
    }

    @Test fun howMany() {
        val s = ShoppingSession(listOf("A", "B", "C"))
        assertEquals("Faltam 3: A, B e C.", Phrases.howMany(s.snapshot()))
        s.markDone(); s.markDone()
        assertEquals("Falta 1: C.", Phrases.howMany(s.snapshot()))
    }

    @Test fun allDone() {
        val s = ShoppingSession(listOf("A"))
        assertEquals("É só uma coisa: A.", Phrases.start(s.snapshot()))
        s.markDone()
        assertEquals("Pronto, tens tudo.", Phrases.finish(s.snapshot()))
    }
}
