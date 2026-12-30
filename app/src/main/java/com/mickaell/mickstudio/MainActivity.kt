package com.mickaell.mickstudio

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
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

    companion object {
        /** Con la app a la vista, el control flotante solo estorba. */
        var alFrente = false
            private set

        fun retomar(ctx: Context): Intent =
            Intent(ctx, MainActivity::class.java).setAction(VivoServicio.RETOMAR).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private var retomando = false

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
            Taller.mensaje = if (retomando) "El vivo sigue sin tu pantalla." else "Sin permiso para capturar la pantalla no se puede empezar."
        } else if (retomando) {
            startService(Intent(this, VivoServicio::class.java).setAction(VivoServicio.RETOMAR).putExtra("permiso", permiso))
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
        retomando = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        Registro.abrir(applicationContext)
        Flotante.abrir(applicationContext)
        Taller.abrir(applicationContext)
        Cuentas.abrir(applicationContext)
        Actualizador.buscar(aMano = false)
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
            retomar = ::retomarCaptura,
            flotante = { si ->
                Flotante.elegir(this, si)
                // Con una captura en marcha ya deberia haber permiso; si no, este Android no lo presta.
                if (si && VivoServicio.hayPantalla && !Settings.canDrawOverlays(this)) try {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } catch (_: ActivityNotFoundException) {
                    Taller.mensaje = "Permite a MickStudio mostrarse sobre otras apps en los ajustes de Android."
                }
            },
            actualizar = {
                if (packageManager.canRequestPackageInstalls()) Actualizador.instalar(this) else try {
                    // Primero el permiso: al darlo, Android puede reiniciar la app y perder la descarga.
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                    Actualizador.error = "Permite instalar apps desde MickStudio y vuelve a tocar Actualizar."
                } catch (_: ActivityNotFoundException) {
                    Actualizador.error = "Permite instalar apps desde MickStudio en los ajustes de Android."
                }
            },
            compartirInforme = { Registro.compartir(this) },
            detener = { startService(Intent(this, VivoServicio::class.java).setAction(VivoServicio.DETENER)) },
        )
        setContent { Tema { PantallaEstudio(maxOf(lado.x, lado.y).toFloat() / minOf(lado.x, lado.y), acciones) } }
    }

    override fun onStart() {
        super.onStart()
        alFrente = true
        Flotante.actualizar(this)
        if (intent.action == VivoServicio.RETOMAR) {
            // Se consume: girar o volver a la app no debe pedirlo otra vez.
            intent = Intent(this, MainActivity::class.java)
            retomarCaptura()
        }
    }

    override fun onStop() {
        super.onStop()
        alFrente = false
        Flotante.actualizar(this)
    }

    private fun retomarCaptura() {
        if (VivoServicio.vivo?.corte == null || retomando) return
        retomando = true
        pedirPantalla()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (alFrente && intent.action == VivoServicio.RETOMAR) {
            setIntent(Intent(this, MainActivity::class.java))
            retomarCaptura()
        }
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

    /** Desde Android 14 se podria elegir "una sola app", y al salir de ella se corta: se pide la pantalla entera. */
    private fun pedirPantalla() {
        val m = getSystemService(MediaProjectionManager::class.java)
        pedirCaptura.launch(
            if (Build.VERSION.SDK_INT >= 34) m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else m.createScreenCaptureIntent()
        )
    }
}
