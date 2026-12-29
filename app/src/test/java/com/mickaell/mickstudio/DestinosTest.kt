package com.mickaell.mickstudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DestinosTest {
    @Test fun armaLaUrl() {
        assertEquals("rtmps://a.b:443/app/k1", destino(" rtmps://a.b:443/app/ ", " k1 "))
        assertEquals("rtmps://a.b/app/k1", destino("rtmps://a.b", "k1"))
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
