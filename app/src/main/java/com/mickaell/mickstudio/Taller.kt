package com.mickaell.mickstudio

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.concurrent.Executors

/**
 * Las escenas que se editan y se transmiten. Hay una sola copia para la pantalla y el
 * servicio: lo que se toca en el editor sale en vivo en el cuadro siguiente, como en OBS.
 * Se modifica solo desde el hilo principal; [enEscena] se puede leer desde cualquiera.
 */
object Taller {
    private const val PASOS = 100
    private lateinit var archivo: File
    private lateinit var carpetaImagenes: File
    private val disco = Executors.newSingleThreadExecutor()

    var estudio by mutableStateOf(estudioInicial())
        private set
    var elegidaId by mutableStateOf<String?>(null)
    var mensaje by mutableStateOf<String?>(null)
    var puedeDeshacer by mutableStateOf(false)
        private set
    var puedeRehacer by mutableStateOf(false)
        private set

    @Volatile var enEscena: Escena = estudio.activa
        private set

    private val pasado = ArrayDeque<Estudio>()
    private val futuro = ArrayDeque<Estudio>()
    private var antesDelGesto: Estudio? = null

    val elegida: Capa? get() = estudio.activa.capas.firstOrNull { it.id == elegidaId }

    fun abrir(contexto: Context) {
        if (::archivo.isInitialized) return
        archivo = File(contexto.filesDir, "estudio.json")
        carpetaImagenes = File(contexto.filesDir, "imagenes").apply { mkdirs() }
        if (archivo.exists()) {
            try {
                poner(estudioDeJson(archivo.readText()))
            } catch (e: Exception) {
                Log.e("MickStudio", "estudio.json dañado", e)
                // No pisar lo que habia: puede rescatarse.
                archivo.renameTo(File(contexto.filesDir, "estudio-dañado.json"))
                mensaje = "No se pudieron leer tus escenas. Se empezó de nuevo y se guardó una copia."
            }
        }
        // Las medidas de un texto dependen de la tipografia del telefono: sin esto sale estirado.
        else poner(estudio.copy(escenas = estudio.escenas.map { e ->
            e.copy(capas = e.capas.map { if (it.tipo == Tipo.TEXTO) Imagenes.conTexto(it, it.contenido, it.color, it.fondo) else it })
        }))
        limpiarImagenes()
        Imagenes.precargar(estudio)
    }

    private fun poner(e: Estudio) {
        estudio = e
        enEscena = e.activa
        puedeDeshacer = pasado.isNotEmpty()
        puedeRehacer = futuro.isNotEmpty()
    }

    /** Un cambio completo: se puede deshacer y queda guardado. */
    fun cambiar(cambio: (Estudio) -> Estudio) {
        val nuevo = cambio(estudio)
        if (nuevo == estudio) return
        recordar(estudio)
        poner(nuevo)
        guardar()
    }

    /** Cambio de paso (arrastrar, deslizar). Todo el gesto cuenta como uno solo al deshacer. */
    fun durante(cambio: (Estudio) -> Estudio) {
        if (antesDelGesto == null) antesDelGesto = estudio
        poner(cambio(estudio))
    }

    fun terminarGesto() {
        val antes = antesDelGesto ?: return
        antesDelGesto = null
        if (antes == estudio) return
        recordar(antes)
        poner(estudio)
        guardar()
    }

    private fun recordar(e: Estudio) {
        pasado.addLast(e)
        if (pasado.size > PASOS) pasado.removeFirst()
        futuro.clear()
    }

    fun deshacer() = saltar(pasado, futuro)
    fun rehacer() = saltar(futuro, pasado)

    private fun saltar(de: ArrayDeque<Estudio>, a: ArrayDeque<Estudio>) {
        terminarGesto()
        val e = de.removeLastOrNull() ?: return
        a.addLast(estudio)
        // Deshacer una edicion no debe cambiar la escena que esta en vivo, salvo que ya no exista.
        poner(if (e.escenas.any { it.id == estudio.activaId }) e.copy(activaId = estudio.activaId) else e)
        guardar()
    }

    /** Cambiar de escena es operar, no editar: no entra en deshacer. */
    fun activar(id: String) {
        terminarGesto()
        if (estudio.escenas.none { it.id == id }) return
        elegidaId = null
        poner(estudio.copy(activaId = id))
        guardar()
    }

    fun agregar(capa: Capa) {
        cambiar { it.cambiarActiva { e -> e.copy(capas = e.capas + capa) } }
        elegidaId = capa.id
    }

    fun agregarImagen(contexto: Context, uri: Uri) {
        val app = contexto.applicationContext
        val escenaId = estudio.activaId
        disco.execute {
            val capa = try {
                val destino = File(carpetaImagenes, nuevoId() + ".png")
                val mapa = Imagenes.importar(app, uri, destino)
                Capa(Tipo.IMAGEN, "Imagen", ancho = mapa.width.toFloat(), alto = mapa.height.toFloat(), contenido = destino.path)
                    .encajada(false).escalada(.5f)
            } catch (e: Exception) {
                Log.e("MickStudio", "importar imagen", e)
                null
            }
            app.mainExecutor.execute {
                if (capa == null) mensaje = "No se pudo abrir esa imagen. Prueba con un PNG o JPG."
                else if (estudio.activaId == escenaId) agregar(capa)
                else cambiar { s -> s.copy(escenas = s.escenas.map { if (it.id == escenaId) it.copy(capas = it.capas + capa) else it }) }
            }
        }
    }

    private fun guardar() {
        Imagenes.precargar(estudio)
        val foto = estudio
        disco.execute {
            try {
                // Escribir aparte y renombrar: un corte a la mitad no deja las escenas rotas.
                val temporal = File(archivo.path + ".tmp")
                temporal.writeText(foto.aJson())
                check(temporal.renameTo(archivo)) { "no se pudo renombrar" }
            } catch (e: Exception) {
                Log.e("MickStudio", "guardar", e)
                mensaje = "No se pudieron guardar los cambios. Revisa el espacio libre."
            }
        }
    }

    /** Solo al abrir, cuando no hay historial: durante el uso deshacer puede traer una imagen de vuelta. */
    private fun limpiarImagenes() {
        val usadas = estudio.escenas.flatMap { it.capas }.map { it.contenido }.toSet()
        disco.execute { carpetaImagenes.listFiles()?.filter { it.path !in usadas }?.forEach { it.delete() } }
    }
}
