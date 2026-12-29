package com.mickaell.mickstudio

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

private const val MINUTOS = 30
private const val PEDIR_PANTALLA = 1
private const val TWITCH = "rtmps://ingest.global-contribute.live-video.net/app"

/** Solo botones y estado: el trabajo lo hace [VivoServicio], que sigue mientras se juega. */
class MainActivity : Activity() {

    private lateinit var texto: TextView
    private lateinit var grabar: Button
    private lateinit var transmitir: Button
    private var destinos = arrayListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        texto = TextView(this).apply { textSize = 16f }
        grabar = Button(this).apply {
            setOnClickListener {
                if (VivoServicio.activo) startService(Intent(this@MainActivity, VivoServicio::class.java).setAction(VivoServicio.DETENER))
                else pedirPantalla(arrayListOf())
            }
        }
        transmitir = Button(this).apply {
            text = "Transmitir"
            setOnClickListener {
                val deAdb = opcion("destinos")
                if (deAdb != null) pedirPantalla(ArrayList(deAdb.split(','))) else pedirDestinos()
            }
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(48, 48, 48, 48)
                addView(grabar)
                addView(transmitir)
                addView(texto, LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            })
        })
        val permisos = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (permisos.isNotEmpty()) requestPermissions(permisos.toTypedArray(), 0)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        refrescar.run()
    }

    override fun onPause() {
        texto.removeCallbacks(refrescar)
        super.onPause()
    }

    private val refrescar = object : Runnable {
        override fun run() {
            texto.text = VivoServicio.estado
            grabar.text = if (VivoServicio.activo) "Detener" else "Solo grabar ${minutos()} min"
            transmitir.isEnabled = !VivoServicio.activo
            texto.removeCallbacks(this)
            texto.postDelayed(this, 1000)
        }
    }

    /** Duracion en minutos; se cambia con `adb shell am start ... --ei minutos 2`. */
    private fun minutos() = intent.getIntExtra("minutos", MINUTOS).coerceIn(1, 240)

    /** Opciones de prueba por adb. Fuera de depuracion otra app podria elegir el destino. */
    private fun opcion(nombre: String): String? =
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) intent.getStringExtra(nombre) else null

    /**
     * Las claves no se guardan ni se escriben en ningun lado: se piden cada vez.
     * ponytail: guardarlas cifradas con Keystore llega con los perfiles.
     */
    private fun pedirDestinos() {
        fun campo(pista: String, tipo: Int) = EditText(this).apply {
            hint = pista
            inputType = InputType.TYPE_CLASS_TEXT or tipo
            isSaveEnabled = false
        }
        val claveTwitch = campo("Clave de Twitch", InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val sinSalir = CheckBox(this).apply {
            text = "Twitch: solo probar, sin salir en vivo"
            isChecked = true
        }
        val servidorKick = campo("Servidor de Kick: rtmps://...", InputType.TYPE_TEXT_VARIATION_URI)
        val claveKick = campo("Clave de Kick (sale EN VIVO)", InputType.TYPE_TEXT_VARIATION_PASSWORD)
        AlertDialog.Builder(this)
            .setTitle("Transmitir a")
            .setView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(48, 16, 48, 0)
                listOf(claveTwitch, sinSalir, servidorKick, claveKick).forEach(::addView)
            })
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Seguir") { _, _ ->
                val lista = arrayListOf<String>()
                val twitch = claveTwitch.text.toString().trim()
                if (twitch.isNotEmpty()) lista += destino(TWITCH, twitch + if (sinSalir.isChecked) "?bandwidthtest=true" else "")!!
                val kick = claveKick.text.toString().trim()
                if (kick.isNotEmpty()) {
                    lista += destino(servidorKick.text.toString(), kick) ?: run {
                        VivoServicio.estado = "El servidor de Kick no es valido: copialo entero desde tu panel, empieza con rtmps://"
                        return@setPositiveButton
                    }
                }
                if (lista.isEmpty()) VivoServicio.estado = "Falta la clave de al menos un destino." else pedirPantalla(lista)
            }
            .show()
    }

    private fun pedirPantalla(a: ArrayList<String>) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            VivoServicio.estado = "Sin permiso de microfono Android no deja capturar el audio del juego. Se activa en los ajustes de la app."
            return
        }
        destinos = a
        startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), PEDIR_PANTALLA)
    }

    @Deprecated("La version nueva exige androidx.activity")
    override fun onActivityResult(pedido: Int, resultado: Int, datos: Intent?) {
        if (pedido != PEDIR_PANTALLA) return
        if (resultado != RESULT_OK || datos == null) {
            VivoServicio.estado = "No diste permiso para capturar la pantalla."
            return
        }
        startForegroundService(
            Intent(this, VivoServicio::class.java)
                .putExtra("permiso", datos)
                .putExtra("minutos", minutos())
                .putStringArrayListExtra("destinos", destinos)
        )
        destinos = arrayListOf()
    }
}
