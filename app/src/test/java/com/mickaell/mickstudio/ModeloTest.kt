package com.mickaell.mickstudio

import org.junit.Assert.*
import org.junit.Test

class ModeloTest {
    private val a = Capa(Tipo.IMAGEN, "a", x = 100f, y = 100f, ancho = 200f, alto = 100f)
    private val b = a.copy(nombre = "b", id = "b")
    private val c = a.copy(nombre = "c", id = "c")
    private fun estudio(vararg capas: Capa) = Escena("e", capas.toList()).let { Estudio(listOf(it), it.id) }

    @Test fun esquinasYToqueSiguenElGiro() {
        assertArrayEquals(floatArrayOf(0f, 50f, 200f, 50f, 0f, 150f, 200f, 150f), a.esquinas(), .01f)
        val girada = a.copy(giro = 90f)
        assertArrayEquals(floatArrayOf(150f, 0f, 150f, 200f, 50f, 0f, 50f, 200f), girada.esquinas(), .01f)
        assertTrue(a.contiene(190f, 100f)); assertFalse(girada.contiene(190f, 100f)); assertTrue(girada.contiene(100f, 190f))
    }

    @Test fun seTocaLaDeAdelanteSalvoOcultaOBloqueada() {
        assertEquals("b", Escena("e", listOf(a, b)).capaEn(100f, 100f)?.nombre)
        assertEquals("a", Escena("e", listOf(a, b.copy(visible = false))).capaEn(100f, 100f)?.nombre)
        assertEquals("a", Escena("e", listOf(a, b.copy(bloqueada = true))).capaEn(100f, 100f)?.nombre)
        assertNull(Escena("e", listOf(a)).capaEn(900f, 900f))
    }

    @Test fun ordenarNoSePasaDeLosExtremos() {
        val e = estudio(a, b, c)
        assertEquals("bca", e.moverCapa(a.id, 9).activa.capas.joinToString("") { it.nombre })
        assertEquals("acb", e.moverCapa("c", -1).activa.capas.joinToString("") { it.nombre })
        assertEquals("cab", e.moverCapa("c", -9).activa.capas.joinToString("") { it.nombre })
        assertEquals(e, e.moverCapa("no existe", 1))
    }

    @Test fun nuncaQuedaSinEscenas() {
        var e = estudioInicial()
        val primera = e.activaId
        e = e.borrarEscena(primera)
        assertEquals("Ya vuelvo", e.activa.nombre)
        assertEquals(e, e.borrarEscena(e.activaId))
        assertEquals(1, e.siguiente().escenas.size)
    }

    @Test fun encajarYLlenar() {
        val cuadrada = a.copy(ancho = 100f, alto = 100f, giro = 30f)
        assertEquals(1080f, cuadrada.encajada(false).ancho, .1f)
        assertEquals(1920f, cuadrada.encajada(true).alto, .1f)
        val alargada = a.copy(ancho = 300f, alto = 100f)
        assertEquals(640f, alargada.encajada(false).alto, .1f)
        assertEquals(3240f, alargada.encajada(true).ancho, .1f)
        assertEquals(1f, a.pantallaEncajada(true, 16f / 9).ancho / LIENZO_ANCHO, .001f)
        assertEquals(1.28f, a.pantallaEncajada(true, 2460f / 1080).ancho / LIENZO_ANCHO, .01f)
    }

    @Test fun escalarTieneLimites() {
        assertEquals(LADO_MINIMO, a.escalada(0.0001f).alto, .01f)
        assertEquals(LIENZO_ANCHO * 4, a.escalada(9999f).ancho, .1f)
        assertEquals(2f, a.escalada(.5f).let { it.ancho / it.alto }, .001f)
    }

    @Test fun imanPegaCercaYNoLejos() {
        val i = a.copy(x = 107f, y = 545f).iman(10f)
        assertEquals(-7f, i.dx, .01f); assertEquals(0f, i.guiaX)
        assertEquals(-5f, i.dy, .01f); assertEquals(540f, i.guiaY)
        assertNull(a.copy(x = 300f).iman(10f).guiaX)
        assertEquals(90f, giroConIman(87f)); assertEquals(-170f, giroConIman(190f), .01f)
    }

    @Test fun guardarYLeerDevuelveLoMismo() {
        val e = estudio(a.copy(contenido = "ñ \"#\" [x]\nb", color = -123, fondo = true, giro = 12.5f, opacidad = .5f), b)
        assertEquals(e, estudioDeJson(e.aJson()))
        assertEquals(estudioInicial().escenas.size, estudioDeJson(estudioInicial().aJson()).escenas.size)
    }

    @Test fun archivoDañadoLanza() {
        for (malo in listOf("", "{}", "{\"escenas\":[],\"activa\":\"x\"}", "[1]"))
            assertThrows(Exception::class.java) { estudioDeJson(malo) }
    }

    @Test fun duplicarNoComparteIdentidad() {
        val e = Escena("e", listOf(a, b)); val d = e.duplicada("copia")
        assertTrue(d.id != e.id && d.capas.none { x -> e.capas.any { it.id == x.id } })
    }
}
