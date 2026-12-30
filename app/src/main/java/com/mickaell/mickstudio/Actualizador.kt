package com.mickaell.mickstudio

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

class Version(val numero: String, val url: String, val sha256: String, val bytes: Long, val notas: String)

private fun partes(version: String) = version.removePrefix("v").split('.').map { it.toIntOrNull() ?: -1 }

/** Compara numero a numero: 0.10.0 es mas nueva que 0.9.1. Algo que no sea una version nunca lo es. */
fun esMasNueva(otra: String, actual: String): Boolean {
    val a = partes(otra)
    val b = partes(actual)
    if (-1 in a) return false
    for (i in 0 until maxOf(a.size, b.size)) {
        val d = (a.getOrNull(i) ?: 0) - (b.getOrNull(i) ?: 0)
        if (d != 0) return d > 0
    }
    return false
}

/** La version publicada mas nueva que [actual], o null. Cuenta las de prueba: `releases/latest` las saltea. */
fun versionNueva(json: String, actual: String, repo: String): Version? {
    var mejor: Version? = null
    val lista = JSONArray(json)
    for (i in 0 until lista.length()) {
        val r = lista.getJSONObject(i)
        val numero = r.getString("tag_name").removePrefix("v")
        if (r.optBoolean("draft") || !esMasNueva(numero, mejor?.numero ?: actual)) continue
        val archivos = r.getJSONArray("assets")
        for (j in 0 until archivos.length()) {
            val a = archivos.getJSONObject(j)
            val url = a.getString("browser_download_url")
            val suma = a.optString("digest")
            if (!url.startsWith("https://github.com/$repo/releases/download/") || !url.endsWith(".apk") || !suma.startsWith("sha256:")) continue
            mejor = Version(numero, url, suma.removePrefix("sha256:"), a.getLong("size"), r.optString("body").replace("\r", "").substringBefore("## Instalar").replace(Regex("(?m)^#+ *|\\*\\*|`"), "").trim())
            break
        }
    }
    return mejor
}

/**
 * Trae versiones nuevas de los releases de GitHub. Android pide confirmar y solo acepta un APK
 * firmado con la misma llave, asi que un archivo cambiado no puede reemplazar a la app.
 */
object Actualizador {
    var nueva by mutableStateOf<Version?>(null)
        private set
    /** De 0 a 1 mientras descarga; null si no. */
    var avance by mutableStateOf<Float?>(null)
        private set
    var error by mutableStateOf<String?>(null)
    private var buscando = false
    private var buscada = false
    @Volatile private var intento = 0
    private val principal = Handler(Looper.getMainLooper())

    /** Al abrir la app se busca una vez y en silencio; [aMano], siempre y contando el resultado. */
    fun buscar(aMano: Boolean) {
        if (buscando || (buscada && !aMano)) return
        buscando = true
        buscada = true
        thread(name = "buscar version") {
            val r = runCatching {
                val c = abrir("https://api.github.com/repos/${BuildConfig.REPO}/releases?per_page=20")
                try {
                    if (c.responseCode != 200) throw IOException("estado ${c.responseCode}")
                    versionNueva(c.inputStream.bufferedReader().use { it.readText() }, BuildConfig.VERSION_NAME, BuildConfig.REPO)
                } finally {
                    c.disconnect()
                }
            }
            principal.post {
                buscando = false
                r.onSuccess {
                    nueva = it
                    if (aMano && it == null) Taller.mensaje = "Ya tienes la última versión (${BuildConfig.VERSION_NAME})."
                }.onFailure {
                    Registro.anota("buscar version: ${it.javaClass.simpleName}")
                    if (aMano) Taller.mensaje = "No se pudo buscar la actualización. Revisa tu conexión."
                }
            }
        }
    }

    fun cancelar() {
        intento++
        avance = null
        error = null
    }

    fun instalar(ctx: Context) {
        val v = nueva ?: return
        // Instalar cierra la app: cortaria el vivo.
        if (avance != null || VivoServicio.vivo != null) return
        cancelar()
        val mio = intento
        avance = 0f
        thread(name = "descargar version") {
            val fallo = try {
                descargar(ctx.applicationContext, v, mio)
                null
            } catch (e: Exception) {
                Registro.anota("actualizar a ${v.numero}: ${e.javaClass.simpleName}")
                if (e is Danado) "La descarga llegó dañada. Inténtalo otra vez." else "No se pudo descargar. Revisa tu conexión y el espacio libre."
            }
            principal.post { if (mio == intento) { avance = null; error = fallo } }
        }
    }

    private class Danado : Exception()

    private fun descargar(ctx: Context, v: Version, mio: Int) {
        val instalador = ctx.packageManager.packageInstaller
        // Lo que quedo de un intento cortado ocupa lugar.
        instalador.mySessions.forEach { runCatching { instalador.abandonSession(it.sessionId) } }
        val pedido = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(v.bytes)
        }
        val id = instalador.createSession(pedido)
        var entregada = false
        val c = abrir(v.url)
        try {
            if (c.responseCode != 200) throw IOException("estado ${c.responseCode}")
            instalador.openSession(id).use { sesion ->
                val suma = MessageDigest.getInstance("SHA-256")
                var van = 0L
                sesion.openWrite("app", 0, v.bytes).use { salida ->
                    c.inputStream.use { entrada ->
                        val trozo = ByteArray(64 * 1024)
                        while (true) {
                            if (mio != intento) return
                            val n = entrada.read(trozo)
                            if (n < 0) break
                            van += n
                            if (van > v.bytes) throw Danado()
                            salida.write(trozo, 0, n)
                            suma.update(trozo, 0, n)
                            val parte = van.toFloat() / v.bytes
                            principal.post { if (mio == intento && avance != null) avance = parte }
                        }
                    }
                    sesion.fsync(salida)
                }
                if (van != v.bytes || suma.digest().joinToString("") { "%02x".format(it) } != v.sha256) throw Danado()
                val aviso = PendingIntent.getBroadcast(
                    ctx, id, Intent(ctx, ResultadoInstalacion::class.java),
                    // Android agrega el resultado al Intent: tiene que poder modificarse.
                    PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                )
                if (mio != intento) return
                sesion.commit(aviso.intentSender)
                entregada = true
            }
        } finally {
            c.disconnect()
            if (!entregada) runCatching { instalador.abandonSession(id) }
        }
    }

    private fun abrir(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 15_000
        setRequestProperty("User-Agent", "MickStudio")
    }
}

/** Android contesta aca: primero pide que la persona confirme y despues dice como salio. */
class ResultadoInstalacion : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (val estado = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirmar = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                ctx.startActivity(confirmar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> {
                Registro.anota("instalar: estado $estado")
                Actualizador.error = when (estado) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> "No se instaló: se canceló la confirmación."
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "No hay espacio para instalarla."
                    PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                        "Esta copia de la app tiene otra firma. Hay que desinstalarla e instalar la nueva."
                    else -> "Android no pudo instalarla."
                }
            }
        }
    }
}
