package com.mickaell.mickstudio

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia

/** El editor. Los permisos los pide [CapturaActivity] y el trabajo lo hace [VivoServicio]. */
class MainActivity : ComponentActivity() {

    companion object {
        /** Con la app a la vista, el control flotante solo estorba. */
        var alFrente = false
            private set
    }

    private val pedirImagen = registerForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) Taller.agregarImagen(this, uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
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
            grabar = { startActivity(CapturaActivity.intent(this, CapturaActivity.GRABAR)) },
            transmitir = { Accesos.recordar(this, it); startActivity(CapturaActivity.intent(this, CapturaActivity.TRANSMITIR)) },
            retomar = { startActivity(CapturaActivity.intent(this, VivoServicio.RETOMAR)) },
            flotante = { si ->
                Flotante.elegir(this, si)
                // Con una captura en marcha ya deberia haber permiso; si no, este Android no lo presta.
                if (si && VivoServicio.hayPantalla && !Settings.canDrawOverlays(this)) pedirBurbuja(this)
            },
            burbujaSiempre = { si ->
                Flotante.elegirSiempre(this, si)
                // Sin una captura en marcha Android no presta el permiso: lo tiene que dar la persona.
                if (si && !Settings.canDrawOverlays(this)) pedirBurbuja(this)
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
            chat = { startActivity(Intent(this, ChatActivity::class.java)) },
            compartirInforme = { Registro.compartir(this) },
            detener = { startService(Intent(this, VivoServicio::class.java).setAction(VivoServicio.DETENER)) },
        )
        setContent { Tema { PantallaEstudio(maxOf(lado.x, lado.y).toFloat() / minOf(lado.x, lado.y), acciones) } }
    }

    override fun onStart() {
        super.onStart()
        alFrente = true
        Flotante.actualizar(this)
        atender()
    }

    override fun onStop() {
        super.onStop()
        alFrente = false
        Flotante.actualizar(this)
        Accesos.publicar(this)
    }

    /** La burbuja o un acceso directo quisieron transmitir y falta elegir a donde. */
    private fun atender() {
        if (intent.action != CapturaActivity.TRANSMITIR) return
        // Se consume: volver a la app no debe abrirlo otra vez.
        intent = Intent(this, MainActivity::class.java)
        if (VivoServicio.vivo == null) Accesos.pedirDestinos = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (alFrente) atender()
        // Banco de pruebas: transmitir a un servidor propio sin pasar por el formulario.
        opcion("destinos")?.let { d ->
            val prueba = CapturaActivity.intent(this, CapturaActivity.TRANSMITIR)
                .putStringArrayListExtra("destinos", ArrayList(d.split(','))).putExtra("grabar", opcion("grabar") != null)
            opcion("minutos")?.toIntOrNull()?.let { prueba.putExtra("minutos", it.coerceIn(1, 240)) }
            startActivity(prueba)
        }
    }

    /** Opciones de prueba por adb. Fuera de depuracion otra app podria elegir el destino. */
    private fun opcion(nombre: String): String? =
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) intent.getStringExtra(nombre) else null
}
