package com.mickaell.mickstudio

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

class Mensaje(val id: String, val plataforma: String, val autor: String, val color: Int?, val texto: String)

private fun colorDe(hex: String) = Regex("#([0-9A-Fa-f]{6})").matchEntire(hex)?.let { it.groupValues[1].toInt(16) or (0xFF shl 24) }

/** Una linea de IRC: etiquetas, comando y lo que sigue. */
class LineaIrc(linea: String) {
    private val resto = if (linea.startsWith("@")) linea.substringAfter(' ') else linea
    val etiquetas: Map<String, String> = if (!linea.startsWith("@")) emptyMap() else linea.drop(1).substringBefore(' ')
        .split(';').associate { it.substringBefore('=') to it.substringAfter('=', "") }
    private val origen = if (resto.startsWith(":")) resto.drop(1).substringBefore(' ') else ""
    private val orden = if (resto.startsWith(":")) resto.substringAfter(' ') else resto
    val comando = orden.substringBefore(' ')
    val texto = orden.substringAfter(" :", "")

    fun mensaje(): Mensaje? {
        if (comando != "PRIVMSG") return null
        val autor = etiquetas["display-name"].orEmpty().ifBlank { origen.substringBefore('!') }
        // "/me hola" llega envuelto en \u0001ACTION ...\u0001
        val limpio = texto.removePrefix("\u0001ACTION ").removeSuffix("\u0001")
        return Mensaje(etiquetas["id"].orEmpty(), Cuentas.TWITCH, autor, colorDe(etiquetas["color"].orEmpty()), limpio)
    }
}

/** Del mas viejo al mas nuevo, al reves de como los manda Kick. */
fun mensajesDeKick(json: String): List<Mensaje> {
    val lista = JSONObject(json).getJSONObject("data").getJSONArray("messages")
    return (lista.length() - 1 downTo 0).mapNotNull { i ->
        val m = lista.getJSONObject(i)
        val autor = m.optJSONObject("sender") ?: return@mapNotNull null
        Mensaje(
            m.getString("id"), Cuentas.KICK, autor.getString("username"), colorDe(autor.optJSONObject("identity")?.optString("color").orEmpty()),
            // Los emotes llegan como [emote:123:nombre].
            m.optString("content").replace(Regex("\\[emote:\\d+:([^\\]]*)]"), "$1")
        )
    }
}

/** Acepta el nombre, @nombre o la direccion del canal. Null si no es un nombre posible. */
fun canalDe(texto: String): String? = texto.trim().trimEnd('/').substringAfterLast('/').removePrefix("@").lowercase()
    .takeIf { Regex("[a-z0-9_-]{2,40}").matches(it) }

/**
 * Los chats de todas las plataformas en una sola lista, sin iniciar sesion. Escribir se hace en el
 * chat oficial de cada una (ver [ChatVista]): Kick exige para eso un secreto que no puede ir en la app.
 * Se toca desde el hilo principal; cada lector corre en el suyo mientras [vuelta] no cambie.
 */
object Chat {
    private const val GUARDADOS = 200
    private const val CADA_KICK_MS = 3_000L
    private const val ESPERA_MS = 5_000L

    val mensajes = ArrayDeque<Mensaje>()
    /** Por que una plataforma no trae mensajes, si no los trae. */
    val problemas = mutableMapOf<String, String>()
    val alCambiar = mutableSetOf<() -> Unit>()

    private val quienes = mutableSetOf<Any>()
    private val principal = Handler(Looper.getMainLooper())
    private var ajustes: SharedPreferences? = null
    @Volatile private var vuelta = 0

    fun abrir(ctx: Context) { ajustes = ctx.getSharedPreferences("chat", Context.MODE_PRIVATE) }

    /** Sin nada puesto vale el nombre con el que se inicio sesion. */
    fun canal(plataforma: String): String? = (ajustes?.getString(plataforma, null) ?: Cuentas.todas[plataforma]?.nombre)?.let(::canalDe)

    fun ponerCanales(twitch: String?, kick: String?) {
        ajustes?.edit()?.putString(Cuentas.TWITCH, twitch)?.putString(Cuentas.KICK, kick)?.apply()
        mensajes.clear()
        problemas.clear()
        if (quienes.isNotEmpty()) empezar()
        avisar()
    }

    /** Lee mientras a alguien le sirva: una ventana de chat abierta o un vivo en marcha. */
    fun seguir(quien: Any) { if (quienes.add(quien) && quienes.size == 1) empezar() }
    fun dejar(quien: Any) { if (quienes.remove(quien) && quienes.isEmpty()) vuelta++ }

    private fun empezar() {
        val mia = ++vuelta
        canal(Cuentas.TWITCH)?.let { c -> lector(mia, Cuentas.TWITCH) { leerTwitch(mia, c) } }
        canal(Cuentas.KICK)?.let { c -> lector(mia, Cuentas.KICK) { leerKick(mia, c) } }
    }

    private fun avisar() = alCambiar.toList().forEach { it() }

    private fun enPrincipal(mia: Int, accion: () -> Unit) { principal.post { if (mia == vuelta) { accion(); avisar() } } }

    private fun problema(mia: Int, plataforma: String, texto: String?) = enPrincipal(mia) {
        if (texto == null) problemas -= plataforma else problemas[plataforma] = texto
    }

    private fun agregar(mia: Int, nuevos: List<Mensaje>) = enPrincipal(mia) {
        for (m in nuevos) if (m.id.isEmpty() || mensajes.none { it.id == m.id }) mensajes.addLast(m)
        while (mensajes.size > GUARDADOS) mensajes.removeFirst()
    }

    private class CanalInexistente : Exception()

    private fun lector(mia: Int, plataforma: String, leer: () -> Unit) = thread(name = "chat $plataforma", isDaemon = true) {
        while (mia == vuelta) {
            try {
                leer()
            } catch (e: CanalInexistente) {
                return@thread problema(mia, plataforma, "ese canal no existe")
            } catch (e: Exception) {
                if (mia == vuelta) {
                    Registro.anota("chat $plataforma: ${e.javaClass.simpleName}")
                    problema(mia, plataforma, "sin conexión, reintentando")
                }
            }
            if (mia == vuelta) Thread.sleep(ESPERA_MS)
        }
    }

    /** Twitch deja leer por IRC con un nombre "justinfan" y sin contraseña. */
    private fun leerTwitch(mia: Int, canal: String) {
        (SSLSocketFactory.getDefault().createSocket() as SSLSocket).use { s ->
            // Un SSLSocket suelto no comprueba que el certificado sea de quien dice ser.
            s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            s.connect(InetSocketAddress("irc.chat.twitch.tv", 6697), 10_000)
            s.soTimeout = 1_000
            val salida = s.outputStream
            fun decir(t: String) { salida.write("$t\r\n".toByteArray()); salida.flush() }
            decir("CAP REQ :twitch.tv/tags twitch.tv/commands")
            decir("NICK justinfan${(10_000..99_999).random()}")
            decir("JOIN #$canal")
            val entrada = s.inputStream
            val junto = java.io.ByteArrayOutputStream()
            val trozo = ByteArray(8192)
            var ultimo = System.nanoTime()
            while (mia == vuelta) {
                val n = try {
                    entrada.read(trozo)
                } catch (_: java.net.SocketTimeoutException) {
                    // Twitch saluda cada 5 minutos: mas silencio que eso es una conexion muerta.
                    if (System.nanoTime() - ultimo > 360_000_000_000) throw IOException("sin señales")
                    continue
                }
                if (n < 0) throw IOException("cerrado")
                ultimo = System.nanoTime()
                for (i in 0 until n) {
                    if (trozo[i] != '\n'.code.toByte()) { junto.write(trozo[i].toInt()); continue }
                    val l = LineaIrc(junto.toString("UTF-8").trimEnd('\r'))
                    junto.reset()
                    when (l.comando) {
                        "PING" -> decir("PONG :${l.texto}")
                        "ROOMSTATE" -> problema(mia, Cuentas.TWITCH, null)
                        "RECONNECT" -> return
                        // Lo que borra un moderador tambien sale de aca: la lista puede estar en el vivo.
                        "CLEARMSG" -> enPrincipal(mia) { mensajes.removeAll { it.id == l.etiquetas["target-msg-id"] } }
                        "CLEARCHAT" -> enPrincipal(mia) {
                            mensajes.removeAll { it.plataforma == Cuentas.TWITCH && (l.texto.isEmpty() || it.autor.equals(l.texto, true)) }
                        }
                        else -> l.mensaje()?.let { agregar(mia, listOf(it)) }
                    }
                }
            }
        }
    }

    /**
     * ponytail: se pregunta cada 3 s a la direccion que usa la propia pagina de Kick. No esta
     * documentada y puede cambiar. Lo oficial son webhooks, que necesitan un servidor.
     */
    private fun leerKick(mia: Int, canal: String) {
        val id = JSONObject(pedir("https://kick.com/api/v2/channels/$canal")).getLong("id")
        while (mia == vuelta) {
            agregar(mia, mensajesDeKick(pedir("https://kick.com/api/v2/channels/$id/messages")))
            problema(mia, Cuentas.KICK, null)
            Thread.sleep(CADA_KICK_MS)
        }
    }

    private fun pedir(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            c.setRequestProperty("User-Agent", "MickStudio")
            c.setRequestProperty("Accept", "application/json")
            if (c.responseCode == 404) throw CanalInexistente()
            if (c.responseCode != 200) throw IOException("estado ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
