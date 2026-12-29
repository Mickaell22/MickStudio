package com.mickaell.mickstudio

import org.junit.Assert.assertEquals
import org.junit.Test

class MedicionTest {
    private fun contar(marcas: List<Long>) = ContadorCuadros(30).apply { marcas.forEach(::nuevo) }

    @Test fun sinHuecosNoHayPerdidos() {
        // 30 fps con 3 ms de temblor en las marcas.
        val c = contar((0L until 300).map { it * 1_000_000 / 30 + (it % 2) * 3000 })
        assertEquals(300, c.cuadros)
        assertEquals(0, c.perdidos)
        assertEquals(30.0, c.fpsReal, 0.1)
    }

    @Test fun cuentaCadaCuadroQueFalta() {
        val faltan = setOf(10L, 50L, 51L, 52L)
        val c = contar((0L until 100).filter { it !in faltan }.map { it * 1_000_000 / 30 })
        assertEquals(4, c.perdidos)
        assertEquals(133.3, c.peorHuecoMs, 0.1)
        assertEquals(4.0, c.porcentajePerdido, 0.01)
    }

    @Test fun bajarDeFpsNoEsPerderPeroSeVe() {
        val c = contar((0L until 240).map { it * 1_000_000 / 24 })
        assertEquals(0, c.perdidos)
        assertEquals(24.0, c.fpsReal, 0.1)
    }

    @Test fun vacioNoRompe() {
        val c = ContadorCuadros(30)
        assertEquals(0.0, c.fpsReal, 0.0)
        assertEquals(0.0, c.porcentajePerdido, 0.0)
    }

    @Test fun elBitrateBajaConAtascoYSeRecuperaSinPasarse() {
        var b = 6_000_000
        repeat(20) { b = siguienteBitrate(b, true, 1_000_000, 6_000_000) }
        assertEquals(1_000_000, b)
        repeat(60) { b = siguienteBitrate(b, false, 1_000_000, 6_000_000) }
        assertEquals(6_000_000, b)
    }
}
