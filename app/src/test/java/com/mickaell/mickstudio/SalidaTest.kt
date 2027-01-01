package com.mickaell.mickstudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SalidaTest {
    private val cuentas = mapOf(Cuentas.TWITCH to Cuenta("rtmps://t/app", "aaa"), Cuentas.KICK to Cuenta("rtmps://k/app", "bbb"))

    @Test fun repiteLoElegido() {
        val s = Salida(twitch = true, kick = true, prueba = true, grabar = false)
        assertEquals(listOf("rtmps://t/app/aaa?bandwidthtest=true", "rtmps://k/app/bbb"), s.destinos(cuentas))
        assertEquals("Transmitir a Twitch (prueba) y Kick", s.nombre(cuentas))
        assertEquals("Transmitir a Twitch", s.copy(kick = false, prueba = false).nombre(cuentas))
    }

    @Test fun sinLaCuentaNoSale() {
        val s = Salida(twitch = true, kick = false, prueba = false, grabar = false)
        assertEquals(emptyList<String>(), s.destinos(cuentas - Cuentas.TWITCH))
        assertNull(s.nombre(cuentas - Cuentas.TWITCH))
    }
}
