package com.mickaell.mickstudio

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult

/** Pide permisos y abre las pantallas de Android; el trabajo lo hace [VivoServicio]. */
class MainActivity : ComponentActivity() {

    private var destinos = emptyList<String>()
    private var grabar = false

    private val pedirImagen = registerForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) Taller.agregarImagen(this, uri)
    }

    private val pedirPermisos = registerForActivityResult(RequestMultiplePermissions()) {
        if (tieneMicrofono()) pedirPantalla()
        else Taller.mensaje = "Android exige el permiso de micrófono para capturar el audio del juego. Actívalo en los ajustes de la app."
    }

    private val pedirCaptura = registerForActivityResult(StartActivityForResult()) { r ->
        val permiso = r.data
        if (r.resultCode != RESULT_OK || permiso == null) {
            Taller.mensaje = "Sin permiso para capturar la pantalla no se puede empezar."
        } else if (destinos.isEmpty() && !grabar) {
            // Android cerro la app mientras se pedia el permiso y se perdio lo elegido.
            Taller.mensaje = "Android reinició la app mientras pedía permiso. Vuelve a intentarlo."
        } else {
            val medir = opcion("minutos")
            startForegroundService(
                Intent(this, VivoServicio::class.java)
                    .putExtra("permiso", permiso)
                    .putExtra("grabar", grabar)
                    .putExtra("minutos", medir?.toIntOrNull()?.coerceIn(1, 240) ?: 0)
                    .putExtra("medir", medir != null)
                    .putStringArrayListExtra("destinos", ArrayList(destinos))
            )
        }
        destinos = emptyList()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        Taller.abrir(applicationContext)
        Cuentas.abrir(applicationContext)
        val lado = Point().also {
            @Suppress("DEPRECATION")
            getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(it)
        }
        val acciones = Acciones(
            elegirImagen = { pedirImagen.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
            abrirNavegador = { url ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: ActivityNotFoundException) {
                    SesionTwitch.fallar("No hay un navegador para abrir Twitch. Pega tu clave a mano.")
                }
            },
            grabar = { empezar(emptyList(), true) },
            transmitir = ::empezar,
            detener = { startService(Intent(this, VivoServicio::class.java).setAction(VivoServicio.DETENER)) },
        )
        setContent { Tema { PantallaEstudio(maxOf(lado.x, lado.y).toFloat() / minOf(lado.x, lado.y), acciones) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Banco de pruebas: transmitir a un servidor propio sin pasar por el formulario.
        opcion("destinos")?.let { if (VivoServicio.vivo == null) empezar(it.split(','), opcion("grabar") != null) }
    }

    /** Opciones de prueba por adb. Fuera de depuracion otra app podria elegir el destino. */
    private fun opcion(nombre: String): String? =
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) intent.getStringExtra(nombre) else null

    private fun tieneMicrofono() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun empezar(a: List<String>, conGrabacion: Boolean) {
        destinos = a
        grabar = conGrabacion
        val pedidos = listOfNotNull(
            Manifest.permission.RECORD_AUDIO,
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null
        )
        if (tieneMicrofono()) pedirPantalla() else pedirPermisos.launch(pedidos.toTypedArray())
    }

    private fun pedirPantalla() =
        pedirCaptura.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
}
