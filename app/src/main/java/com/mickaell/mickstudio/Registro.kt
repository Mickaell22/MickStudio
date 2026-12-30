package com.mickaell.mickstudio

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Que fue pasando, para que quien prueba pueda mandarlo. Nunca lleva claves ni direcciones. */
object Registro {
    private const val MAXIMO = 60_000L
    private var archivo: File? = null

    fun abrir(ctx: Context) {
        if (archivo != null) return
        val a = File(ctx.filesDir, "registro.txt").also { archivo = it }
        runCatching { if (a.length() > MAXIMO) a.writeText(a.readText().takeLast(MAXIMO.toInt() / 2).substringAfter('\n')) }
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { hilo, e ->
            // Sin el mensaje de la excepcion: podria traer la direccion de un destino.
            anota("CIERRE INESPERADO " + generateSequence(e) { it.cause }.take(4).joinToString(" <- ") { c ->
                c.javaClass.name + c.stackTrace.take(8).joinToString("") { "\n    $it" }
            })
            anterior?.uncaughtException(hilo, e)
        }
    }

    @Synchronized
    fun anota(texto: String) {
        Log.i("MickStudio", texto)
        runCatching { archivo?.appendText(SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date()) + " $texto\n") }
    }

    fun compartir(ctx: Context) {
        val informe = "MickStudio ${BuildConfig.VERSION_NAME}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.DISPLAY})\n\n" +
            (runCatching { archivo?.readText() }.getOrNull()?.takeLast(20_000) ?: "")
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, informe), "Compartir informe"))
    }
}
