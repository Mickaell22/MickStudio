package com.mickaell.mickstudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActualizadorTest {
    private fun release(tag: String, url: String = "https://github.com/a/b/releases/download/$tag/x.apk", borrador: Boolean = false, suma: String = "sha256:ab") =
        """{"tag_name":"$tag","draft":$borrador,"prerelease":true,"body":"## Hola\n- **uno**\n\n## Instalar\nno va","assets":[{"browser_download_url":"$url","digest":"$suma","size":5}]}"""

    private fun buscar(vararg r: String) = versionNueva(r.joinToString(",", "[", "]"), "0.2.0", "a/b")

    @Test fun comparaPorNumero() {
        assertTrue(esMasNueva("v0.10.0", "0.9.1"))
        assertTrue(esMasNueva("0.2.0.1", "0.2.0"))
        assertFalse(esMasNueva("0.2.0", "0.2.0"))
        assertFalse(esMasNueva("0.2", "0.2.0"))
        assertFalse(esMasNueva("prueba", "0.2.0"))
    }

    @Test fun eligeLaMasNueva() {
        val v = buscar(release("v0.3.0"), release("v0.10.0"), release("v0.1.0"))!!
        assertEquals(listOf("0.10.0", "ab", "Hola\n- uno"), listOf(v.numero, v.sha256, v.notas))
    }

    @Test fun ignoraLoQueNoSirve() {
        assertNull(buscar(release("v0.2.0")))
        assertNull(buscar(release("v0.3.0", borrador = true)))
        assertNull(buscar(release("v0.3.0", url = "https://otro.com/a/b/x.apk")))
        assertNull(buscar(release("v0.3.0", suma = "null")))
        assertNull(buscar())
    }
}
