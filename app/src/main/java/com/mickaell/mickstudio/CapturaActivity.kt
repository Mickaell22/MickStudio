package com.mickaell.mickstudio

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult

/**
 * No se ve: pide los permisos de Android encima de lo que haya, el juego o la app, le pasa el
 * resultado a [VivoServicio] y se cierra. Solo una actividad puede pedirlos.
 */
class CapturaActivity : ComponentActivity() {

    companion object {
        const val TRANSMITIR = "transmitir"
        const val GRABAR = "grabar"
        const val BURBUJA = "burbuja"

        fun intent(ctx: Context, accion: String): Intent = Intent(ctx, CapturaActivity::class.java).setAction(accion).addFlags(
            // Desde afuera va en su propia tarea, para volver al juego y no a la app.
            if (ctx is Activity) Intent.FLAG_ACTIVITY_SINGLE_TOP else Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        )
    }

    private val pedirPermisos = registerForActivityResult(RequestMultiplePermissions()) {
        if (tieneMicrofono()) pedirPantalla()
        else salir("Android exige el permiso de micrófono para capturar el audio del juego. Actívalo en los ajustes de la app.")
    }

    private val pedirCaptura = registerForActivityResult(StartActivityForResult()) { r ->
        val permiso = r.data
        val retomar = intent.action == VivoServicio.RETOMAR
        if (r.resultCode != RESULT_OK || permiso == null) {
            salir(if (retomar) "El vivo sigue sin tu pantalla." else "Sin permiso para capturar la pantalla no se puede empezar.")
        } else {
            val pedido = Intent(this, VivoServicio::class.java).putExtra("permiso", permiso)
            if (retomar) startService(pedido.setAction(VivoServicio.RETOMAR)) else startForegroundService(
                pedido.putExtra("grabar", graba()).putStringArrayListExtra("destinos", ArrayList(destinos()))
                    .putExtra("minutos", intent.getIntExtra("minutos", 0)).putExtra("medir", intent.hasExtra("minutos"))
            )
            salir(null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Si Android la rehizo, el permiso ya esta pedido y su respuesta viene en camino.
        if (savedInstanceState != null) return
        val vivo = VivoServicio.vivo
        when {
            intent.action == BURBUJA -> mostrarBurbuja()
            intent.action == VivoServicio.RETOMAR -> if (vivo?.corte != null) pedirPantalla() else salir(null)
            vivo != null -> salir(if (vivo.transmite) "Ya estás transmitiendo." else "Ya estás grabando.")
            intent.action == TRANSMITIR && destinos().isEmpty() -> {
                startActivity(Intent(this, MainActivity::class.java).setAction(TRANSMITIR).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                salir(null)
            }
            tieneMicrofono() -> pedirPantalla()
            else -> pedirPermisos.launch(listOfNotNull(
                Manifest.permission.RECORD_AUDIO,
                if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null
            ).toTypedArray())
        }
    }

    private fun mostrarBurbuja() {
        Flotante.elegir(this, true)
        Flotante.elegirSiempre(this, true)
        if (Settings.canDrawOverlays(this)) return salir(null)
        pedirBurbuja(this)
        salir(null)
    }

    /** Lo que se elige en la app; la lista a mano es del banco de pruebas de [MainActivity]. */
    private fun destinos(): List<String> = if (intent.action != TRANSMITIR) emptyList()
        else intent.getStringArrayListExtra("destinos") ?: Accesos.salida?.destinos(Cuentas.todas).orEmpty()

    private fun graba() = intent.action == GRABAR || intent.getBooleanExtra("grabar", intent.getStringArrayListExtra("destinos") == null && Accesos.salida?.grabar == true)

    private fun tieneMicrofono() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Desde Android 14 se podria elegir "una sola app", y al salir de ella se corta: se pide la pantalla entera. */
    private fun pedirPantalla() {
        val m = getSystemService(MediaProjectionManager::class.java)
        pedirCaptura.launch(
            if (Build.VERSION.SDK_INT >= 34) m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else m.createScreenCaptureIntent()
        )
    }

    private fun salir(mensaje: String?) {
        mensaje?.let { avisar(this, it) }
        finish()
        Flotante.actualizar(this)
    }
}

/** Con la app a la vista, abajo en su pantalla; si no, encima del juego. */
fun avisar(ctx: Context, texto: String) {
    if (MainActivity.alFrente) Taller.mensaje = texto
    else Toast.makeText(ctx.applicationContext, texto, Toast.LENGTH_LONG).show()
}

fun pedirBurbuja(ctx: Activity) {
    try {
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
        Toast.makeText(ctx.applicationContext, "Permite a MickStudio mostrarse sobre otras apps.", Toast.LENGTH_LONG).show()
    } catch (_: ActivityNotFoundException) {
        avisar(ctx, "Permite a MickStudio mostrarse sobre otras apps en los ajustes de Android.")
    }
}
