package com.mickaell.mickstudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatTest {
    @Test fun leeTwitch() {
        val m = LineaIrc("@color=#FF69B4;display-name=Ana;id=abc;mod=0 :ana!ana@ana.tmi.twitch.tv PRIVMSG #canal :hola: que tal :)").mensaje()!!
        assertEquals(listOf("abc", "Ana", 0xFFFF69B4.toInt(), "hola: que tal :)"), listOf(m.id, m.autor, m.color, m.texto))
        val sinNombre = LineaIrc("@color=;display-name=;id=1 :ana!ana@x PRIVMSG #c :\u0001ACTION baila\u0001").mensaje()!!
        assertEquals(listOf("ana", null, "baila"), listOf(sinNombre.autor, sinNombre.color, sinNombre.texto))
    }

    @Test fun otrasLineasDeTwitch() {
        assertEquals("PING" to "tmi.twitch.tv", LineaIrc("PING :tmi.twitch.tv").let { it.comando to it.texto })
        val borrado = LineaIrc("@login=ana;target-msg-id=abc :tmi.twitch.tv CLEARMSG #canal :hola")
        assertEquals("CLEARMSG" to "abc", borrado.comando to borrado.etiquetas["target-msg-id"])
        assertEquals("", LineaIrc(":tmi.twitch.tv CLEARCHAT #canal").texto)
        assertNull(LineaIrc("").mensaje())
    }

    @Test fun leeKickDelMasViejoAlMasNuevo() {
        fun m(id: String, texto: String) = """{"id":"$id","content":"$texto","sender":{"username":"Leo","identity":{"color":"#00FF00"}}}"""
        val r = mensajesDeKick("""{"data":{"messages":[${m("2", "va [emote:37226:KEKW] bien")},${m("1", "hola")}]}}""")
        assertEquals(listOf("1" to "hola", "2" to "va KEKW bien"), r.map { it.id to it.texto })
    }

    @Test fun entiendeElCanal() {
        assertEquals(listOf("mick_22", "mick", "mick"), listOf(" Mick_22 ", "https://kick.com/mick/", "@mick").map(::canalDe))
        assertNull(canalDe("mi canal"))
        assertNull(canalDe(""))
    }
}
