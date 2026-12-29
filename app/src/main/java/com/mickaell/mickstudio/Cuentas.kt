package com.mickaell.mickstudio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.concurrent.thread

/** Con que se transmite a una plataforma. [toString] no muestra la clave, por si termina en un log. */
class Cuenta(val servidor: String, val clave: String, val nombre: String = "") {
    override fun toString() = "Cuenta($nombre)"
}

fun cuentasAJson(cuentas: Map<String, Cuenta>): String = JSONObject().apply {
    cuentas.forEach { (id, c) -> put(id, JSONObject().put("servidor", c.servidor).put("clave", c.clave).put("nombre", c.nombre)) }
}.toString()

fun cuentasDeJson(texto: String): Map<String, Cuenta> = JSONObject(texto).let { o ->
    o.keys().asSequence().associateWith { id -> o.getJSONObject(id).let { Cuenta(it.getString("servidor"), it.getString("clave"), it.getString("nombre")) } }
}

/** Claves de transmision cifradas con una llave de Android Keystore, que no sale del telefono. */
object Cuentas {
    const val TWITCH = "twitch"
    const val KICK = "kick"
    private const val LLAVE = "cuentas"

    var todas by mutableStateOf(emptyMap<String, Cuenta>())
        private set
    private var archivo: AtomicFile? = null

    fun abrir(ctx: Context) {
        if (archivo != null) return
        val a = AtomicFile(File(ctx.filesDir, "cuentas.bin")).also { archivo = it }
        if (!a.baseFile.exists()) return
        try {
            val datos = a.readFully()
            val cifra = Cipher.getInstance("AES/GCM/NoPadding")
            cifra.init(Cipher.DECRYPT_MODE, llave(), GCMParameterSpec(128, datos, 0, 12))
            todas = cuentasDeJson(String(cifra.doFinal(datos, 12, datos.size - 12)))
        } catch (e: Exception) {
            // Sin su llave el archivo no sirve para nada: solo queda volver a conectar.
            Log.e("MickStudio", "cuentas.bin ilegible: ${e.javaClass.simpleName}")
            Taller.mensaje = "No se pudieron leer tus cuentas guardadas. Vuelve a conectarlas."
        }
    }

    fun poner(id: String, cuenta: Cuenta) = guardar(todas + (id to cuenta))
    fun quitar(id: String) = guardar(todas - id)

    private fun guardar(nuevas: Map<String, Cuenta>) {
        todas = nuevas
        val a = archivo ?: return
        try {
            val cifra = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, llave()) }
            val datos = cifra.iv + cifra.doFinal(cuentasAJson(nuevas).toByteArray())
            val salida = a.startWrite()
            try {
                salida.write(datos)
                a.finishWrite(salida)
            } catch (e: IOException) {
                a.failWrite(salida)
                throw e
            }
        } catch (e: Exception) {
            Log.e("MickStudio", "no se guardaron las cuentas: ${e.javaClass.simpleName}")
            Taller.mensaje = "No se pudo guardar el cambio en tus cuentas. Vale hasta que cierres la app."
        }
    }

    private fun llave(): SecretKey {
        val almacen = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (almacen.getKey(LLAVE, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(LLAVE, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
            )
        }.generateKey()
    }
}

/**
 * Inicio de sesion de Twitch con codigo: la persona lo aprueba en el navegador y la app nunca ve
 * su contraseña. Solo se usa para traer la clave de transmision; el permiso se devuelve enseguida,
 * asi no hay tokens que guardar ni renovar.
 */
object SesionTwitch {
    val disponible = BuildConfig.TWITCH_CLIENT_ID.isNotEmpty()
    private const val PERMISO = "channel:read:stream_key"
    private val principal = Handler(Looper.getMainLooper())

    /** Codigo que se esta esperando que aprueben, o null. */
    var codigo by mutableStateOf<String?>(null)
        private set
    /** Por que no se pudo conectar; se muestra en el mismo dialogo, que taparia un aviso de abajo. */
    var error by mutableStateOf<String?>(null)
        private set
    @Volatile private var intento = 0

    fun cancelar() {
        intento++
        codigo = null
        error = null
    }

    fun fallar(motivo: String) {
        cancelar()
        error = motivo
    }

    fun empezar(abrirNavegador: (String) -> Unit) {
        cancelar()
        val mio = intento
        codigo = ""
        thread(name = "twitch") {
            val fallo = try {
                entrar(mio, abrirNavegador)
                null
            } catch (e: Exception) {
                Log.w("MickStudio", "inicio de sesion en Twitch: ${e.javaClass.simpleName}")
                if (e is Rechazo) e.message else "No se pudo hablar con Twitch. Revisa tu conexión."
            }
            principal.post { if (mio == intento) { codigo = null; error = fallo } }
        }
    }

    private class Rechazo(mensaje: String) : Exception(mensaje)

    private fun entrar(mio: Int, abrirNavegador: (String) -> Unit) {
        val id = "client_id" to BuildConfig.TWITCH_CLIENT_ID
        val (estado, pedido) = pedir("https://id.twitch.tv/oauth2/device", listOf(id, "scopes" to PERMISO))
        if (estado != 200) throw Rechazo("Twitch no aceptó la app (error $estado).")
        val pagina = pedido.getString("verification_uri")
        // Se abre una direccion que llega de la red: solo si es de verdad de Twitch.
        if (!pagina.startsWith("https://www.twitch.tv/")) throw Rechazo("Twitch respondió algo inesperado.")
        principal.post { if (mio == intento) { codigo = pedido.getString("user_code"); abrirNavegador(pagina) } }

        val vence = System.currentTimeMillis() + pedido.getLong("expires_in") * 1000
        val espera = pedido.optLong("interval", 5).coerceIn(1, 30) * 1000
        while (System.currentTimeMillis() < vence) {
            Thread.sleep(espera)
            if (mio != intento) return
            val (e, r) = try {
                pedir("https://id.twitch.tv/oauth2/token", listOf(id, "scopes" to PERMISO, "device_code" to pedido.getString("device_code"),
                    "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"))
            } catch (_: IOException) {
                continue // al estar el navegador delante, Android puede cortar la red un momento
            }
            when {
                e == 200 -> return traerClave(mio, r.getString("access_token"))
                e >= 500 || r.optString("message") == "authorization_pending" -> continue
                else -> throw Rechazo("No se autorizó la conexión con Twitch.")
            }
        }
        throw Rechazo("El código de Twitch venció. Vuelve a intentarlo.")
    }

    private fun traerClave(mio: Int, token: String) {
        try {
            val (e1, u) = pedir("https://api.twitch.tv/helix/users", null, token)
            val usuario = u.optJSONArray("data")?.optJSONObject(0)
            if (e1 != 200 || usuario == null) throw Rechazo("Twitch no dijo de quién es la cuenta (error $e1).")
            val (e2, k) = pedir("https://api.twitch.tv/helix/streams/key?broadcaster_id=${usuario.getString("id")}", null, token)
            val clave = k.optJSONArray("data")?.optJSONObject(0)?.optString("stream_key").orEmpty()
            if (e2 == 403) throw Rechazo("Twitch todavía no te deja transmitir. Activa la verificación en dos pasos en tu cuenta.")
            if (e2 != 200 || clave.isEmpty()) throw Rechazo("Twitch no entregó la clave de transmisión (error $e2).")
            val nombre = usuario.getString("display_name")
            principal.post { if (mio == intento) Cuentas.poner(Cuentas.TWITCH, Cuenta(SERVIDOR_TWITCH, clave, nombre)) }
        } finally {
            try {
                pedir("https://id.twitch.tv/oauth2/revoke", listOf("client_id" to BuildConfig.TWITCH_CLIENT_ID, "token" to token))
            } catch (_: Exception) {
                // Vence solo en unas horas.
            }
        }
    }

    private fun pedir(url: String, formulario: List<Pair<String, String>>?, token: String? = null): Pair<Int, JSONObject> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            if (token != null) {
                c.setRequestProperty("Authorization", "Bearer $token")
                c.setRequestProperty("Client-Id", BuildConfig.TWITCH_CLIENT_ID)
            }
            if (formulario != null) {
                c.doOutput = true
                c.outputStream.use { s ->
                    s.write(formulario.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }.toByteArray())
                }
            }
            val estado = c.responseCode
            val texto = (if (estado < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            return estado to (runCatching { JSONObject(texto) }.getOrNull() ?: JSONObject())
        } finally {
            c.disconnect()
        }
    }
}
