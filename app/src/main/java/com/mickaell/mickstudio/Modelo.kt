package com.mickaell.mickstudio

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Las capas se miden en pixeles de este lienzo, sin importar a que tamaño se vea o transmita. */
const val LIENZO_ANCHO = 1920f
const val LIENZO_ALTO = 1080f
const val LADO_MINIMO = 24f

enum class Tipo { PANTALLA, IMAGEN, TEXTO, COLOR }

/**
 * Inmutable: cada cambio crea una copia, y asi deshacer es volver a la anterior.
 * [x] e [y] son el centro. [contenido] es el archivo de la imagen o el texto escrito.
 */
data class Capa(
    val tipo: Tipo,
    val nombre: String,
    val x: Float = LIENZO_ANCHO / 2,
    val y: Float = LIENZO_ALTO / 2,
    val ancho: Float = LIENZO_ANCHO,
    val alto: Float = LIENZO_ALTO,
    val giro: Float = 0f,
    val opacidad: Float = 1f,
    val visible: Boolean = true,
    val bloqueada: Boolean = false,
    val contenido: String = "",
    val color: Int = -1,
    val fondo: Boolean = false,
    val id: String = nuevoId(),
)

/** [capas] va de atras hacia adelante: la ultima tapa a las demas. */
data class Escena(val nombre: String, val capas: List<Capa>, val id: String = nuevoId())

data class Estudio(val escenas: List<Escena>, val activaId: String) {
    val activa: Escena get() = escenas.first { it.id == activaId }

    fun cambiarActiva(cambio: (Escena) -> Escena) =
        copy(escenas = escenas.map { if (it.id == activaId) cambio(it) else it })

    fun cambiarCapa(id: String, cambio: (Capa) -> Capa) =
        cambiarActiva { e -> e.copy(capas = e.capas.map { if (it.id == id) cambio(it) else it }) }

    /** [pasos] positivo la trae hacia adelante. */
    fun moverCapa(id: String, pasos: Int) = cambiarActiva { e ->
        val desde = e.capas.indexOfFirst { it.id == id }
        if (desde < 0) return@cambiarActiva e
        val lista = e.capas.toMutableList()
        val capa = lista.removeAt(desde)
        lista.add((desde + pasos).coerceIn(0, lista.size), capa)
        e.copy(capas = lista)
    }

    /** Siempre queda al menos una escena; si se borra la activa, sigue la vecina. */
    fun borrarEscena(id: String): Estudio {
        if (escenas.size < 2) return this
        val i = escenas.indexOfFirst { it.id == id }
        val quedan = escenas.filter { it.id != id }
        return Estudio(quedan, if (id == activaId) quedan[min(max(i, 0), quedan.lastIndex)].id else activaId)
    }

    fun siguiente() = copy(activaId = escenas[(escenas.indexOfFirst { it.id == activaId } + 1) % escenas.size].id)
}

fun nuevoId(): String = UUID.randomUUID().toString()

fun Escena.duplicada(nombre: String) = Escena(nombre, capas.map { it.copy(id = nuevoId()) })

fun estudioInicial(): Estudio {
    val juego = Escena("Juego", listOf(Capa(Tipo.PANTALLA, "Pantalla del juego", bloqueada = true)))
    val pausa = Escena(
        "Ya vuelvo", listOf(
            Capa(Tipo.COLOR, "Fondo", color = 0xFF14201C.toInt(), bloqueada = true),
            Capa(Tipo.TEXTO, "Ya vuelvo", contenido = "Ya vuelvo", ancho = 900f, alto = 220f),
        )
    )
    return Estudio(listOf(juego, pausa), juego.id)
}

// --- Geometria: la usan el editor y el compositor, asi lo que se ve es lo que sale ---

/** Esquinas arriba-izq, arriba-der, abajo-izq, abajo-der como x,y en pixeles del lienzo. */
fun Capa.esquinas(): FloatArray {
    val r = Math.toRadians(giro.toDouble())
    val c = cos(r).toFloat()
    val s = sin(r).toFloat()
    val salida = FloatArray(8)
    for (i in 0..3) {
        val dx = if (i % 2 == 0) -ancho / 2 else ancho / 2
        val dy = if (i < 2) -alto / 2 else alto / 2
        salida[i * 2] = x + dx * c - dy * s
        salida[i * 2 + 1] = y + dx * s + dy * c
    }
    return salida
}

fun Capa.contiene(px: Float, py: Float): Boolean {
    val r = Math.toRadians(-giro.toDouble())
    val dx = px - x
    val dy = py - y
    return abs(dx * cos(r) - dy * sin(r)) <= ancho / 2 && abs(dx * sin(r) + dy * cos(r)) <= alto / 2
}

/** La capa que se toca en ese punto: la de mas adelante que se vea y no este bloqueada. */
fun Escena.capaEn(px: Float, py: Float): Capa? =
    capas.lastOrNull { it.visible && !it.bloqueada && it.contiene(px, py) }

/** Agranda o achica sin deformar, entre un minimo tocable y cuatro lienzos. */
fun Capa.escalada(factor: Float): Capa {
    val f = factor.coerceIn(LADO_MINIMO / min(ancho, alto), max(1f, LIENZO_ANCHO * 4 / max(ancho, alto)))
    return copy(ancho = ancho * f, alto = alto * f)
}

/** Centrada y sin giro: entera dentro del lienzo, o tapandolo todo si [llenar]. */
fun Capa.encajada(llenar: Boolean, proporcion: Float = ancho / alto): Capa {
    val porAncho = (LIENZO_ANCHO / proporcion >= LIENZO_ALTO) == llenar
    val w = if (porAncho) LIENZO_ANCHO else LIENZO_ALTO * proporcion
    return copy(x = LIENZO_ANCHO / 2, y = LIENZO_ALTO / 2, ancho = w, alto = w / proporcion, giro = 0f)
}

/**
 * La captura siempre es 16:9; si el telefono es mas alargado trae franjas negras. Para llenar
 * hay que agrandarla hasta que las franjas queden fuera del lienzo.
 */
fun Capa.pantallaEncajada(llenar: Boolean, proporcionTelefono: Float): Capa {
    val lienzo = LIENZO_ANCHO / LIENZO_ALTO
    val f = if (llenar) max(proporcionTelefono / lienzo, lienzo / proporcionTelefono) else 1f
    return copy(x = LIENZO_ANCHO / 2, y = LIENZO_ALTO / 2, ancho = LIENZO_ANCHO * f, alto = LIENZO_ALTO * f, giro = 0f)
}

/** Resultado de pegar a guias: cuanto correr y por donde pasa cada guia, si la hay. */
class Iman(val dx: Float, val dy: Float, val guiaX: Float?, val guiaY: Float?)

/** Pega bordes y centro de la capa a los bordes y centro del lienzo. */
fun Capa.iman(tolerancia: Float): Iman {
    val e = esquinas()
    fun eje(desde: Int, centro: Float, largo: Float): Pair<Float, Float?> {
        val lados = listOf(e[desde], e[desde + 2], e[desde + 4], e[desde + 6])
        val mejor = listOf(
            0f - lados.min() to 0f, largo - lados.max() to largo, largo / 2 - centro to largo / 2
        ).minBy { abs(it.first) }
        return if (abs(mejor.first) <= tolerancia) mejor else 0f to null
    }
    val (dx, gx) = eje(0, x, LIENZO_ANCHO)
    val (dy, gy) = eje(1, y, LIENZO_ALTO)
    return Iman(dx, dy, gx, gy)
}

fun giroConIman(giro: Float): Float {
    val g = ((giro + 180f) % 360f + 360f) % 360f - 180f
    return listOf(-180f, -90f, 0f, 90f, 180f).firstOrNull { abs(it - g) < 4f } ?: g
}

// --- Guardado ---

fun Estudio.aJson(): String = JSONObject()
    .put("version", 1)
    .put("activa", activaId)
    .put("escenas", JSONArray(escenas.map { e ->
        JSONObject().put("id", e.id).put("nombre", e.nombre).put("capas", JSONArray(e.capas.map { c ->
            JSONObject().put("id", c.id).put("tipo", c.tipo.name).put("nombre", c.nombre)
                .put("x", c.x.toDouble()).put("y", c.y.toDouble())
                .put("ancho", c.ancho.toDouble()).put("alto", c.alto.toDouble())
                .put("giro", c.giro.toDouble()).put("opacidad", c.opacidad.toDouble())
                .put("visible", c.visible).put("bloqueada", c.bloqueada)
                .put("contenido", c.contenido).put("color", c.color).put("fondo", c.fondo)
        }))
    })).toString()

/** Lanza si el texto no sirve: quien llama decide que hacer con el archivo dañado. */
fun estudioDeJson(texto: String): Estudio {
    fun JSONArray.objetos() = (0 until length()).map(::getJSONObject)
    val o = JSONObject(texto)
    val escenas = o.getJSONArray("escenas").objetos().map { e ->
        Escena(e.getString("nombre"), e.getJSONArray("capas").objetos().map { c ->
            Capa(
                tipo = Tipo.valueOf(c.getString("tipo")), nombre = c.getString("nombre"),
                x = c.getDouble("x").toFloat(), y = c.getDouble("y").toFloat(),
                ancho = c.getDouble("ancho").toFloat().coerceAtLeast(1f),
                alto = c.getDouble("alto").toFloat().coerceAtLeast(1f),
                giro = c.getDouble("giro").toFloat(), opacidad = c.getDouble("opacidad").toFloat(),
                visible = c.getBoolean("visible"), bloqueada = c.getBoolean("bloqueada"),
                contenido = c.getString("contenido"), color = c.getInt("color"),
                fondo = c.getBoolean("fondo"), id = c.getString("id"),
            )
        }, e.getString("id"))
    }
    require(escenas.isNotEmpty()) { "sin escenas" }
    val activa = o.getString("activa")
    return Estudio(escenas, if (escenas.any { it.id == activa }) activa else escenas[0].id)
}
