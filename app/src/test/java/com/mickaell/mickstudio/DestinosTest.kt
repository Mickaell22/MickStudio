package com.mickaell.mickstudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DestinosTest {
    @Test fun armaLaUrl() {
        assertEquals("rtmps://a.b:443/app/k1", destino(" rtmps://a.b:443/app/ ", " k1 "))
        assertEquals("rtmps://a.b/app/k1", destino("rtmps://a.b", "k1"))
    }

    @Test fun lasCuentasVuelvenIguales() {
        val c = cuentasDeJson(cuentasAJson(mapOf("kick" to Cuenta("rtmps://a.b", "sk_\"ñ", "Mick"))))["kick"]!!
        assertEquals(listOf("rtmps://a.b", "sk_\"ñ", "Mick"), listOf(c.servidor, c.clave, c.nombre))
        assertEquals("Cuenta(Mick)", "$c")
    }

    @Test fun rechazaBasura() {
        assertNull(destino("https://kick.com", "k"))
        assertNull(destino("rtmps://", "k"))
        assertNull(destino("rtmps://a b/app", "k"))
        assertNull(destino("rtmps://a.b/app", "  "))
    }

    @Test fun laClaveNoSaleEnErrores() {
        assertEquals("fallo app/***", ocultarClave("fallo app/live_123", "rtmps://a.b/app/live_123?bandwidthtest=true"))
    }
}
