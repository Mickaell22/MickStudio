package com.mickaell.mickstudio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/** Identifica el dibujo de una capa: dos capas con el mismo dibujo comparten imagen y textura. */
val Capa.dibujo: String
    get() = when (tipo) {
        Tipo.PANTALLA -> ""
        Tipo.IMAGEN -> "i|$contenido"
        Tipo.TEXTO -> "t|$color|$fondo|$contenido"
        Tipo.COLOR -> "c|$color"
    }

/**
 * Cada capa que no es la pantalla se dibuja una vez y se reutiliza en el editor y en el vivo.
 * ponytail: guarda en memoria las imagenes de todas las escenas (hasta 8 MB cada una) para que
 * el cambio de escena no espere al disco. Con decenas de imagenes grandes convendra un limite.
 */
object Imagenes {
    private const val LADO_MAXIMO = 1920
    private const val LETRA = 160f
    private val listas = ConcurrentHashMap<String, Bitmap>()
    private val fondo = Executors.newSingleThreadExecutor()

    /** Cambia cuando termina de cargar algo, para que el editor se redibuje. */
    var version by mutableIntStateOf(0)
        private set

    /** Null mientras carga o si el archivo no se puede leer. Nunca espera al disco. */
    fun de(dibujo: String): Bitmap? = listas[dibujo]

    fun precargar(estudio: Estudio) {
        val capas = estudio.escenas.flatMap { it.capas }.filter { it.tipo != Tipo.PANTALLA }.distinctBy { it.dibujo }
        val claves = capas.map { it.dibujo }.toSet()
        listas.keys.retainAll(claves)
        // Texto y color son inmediatos: al escribir no deben parpadear.
        capas.filter { it.tipo != Tipo.IMAGEN }.forEach { listas.getOrPut(it.dibujo) { dibujar(it) } }
        val faltan = capas.filter { !listas.containsKey(it.dibujo) }
        if (faltan.isNotEmpty()) fondo.execute {
            for (c in faltan) {
                val mapa = BitmapFactory.decodeFile(c.contenido)
                if (mapa == null) Log.e("MickStudio", "no se pudo leer una imagen") else listas[c.dibujo] = mapa
            }
            version++
        }
        version++
    }

    private fun dibujar(c: Capa): Bitmap =
        if (c.tipo == Tipo.COLOR) Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply { eraseColor(c.color) }
        else texto(c.contenido, c.color, c.fondo)

    private fun texto(contenido: String, color: Int, conFondo: Boolean): Bitmap {
        val pincel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = LETRA
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            this.color = color
        }
        val lineas = contenido.ifBlank { " " }.lines()
        val renglon = pincel.fontMetrics.let { it.descent - it.ascent }
        val margen = LETRA * .3f
        val ancho = lineas.maxOf(pincel::measureText) + margen * 2
        val alto = renglon * lineas.size + margen
        // Un texto larguisimo no puede pasar del tamaño de textura que acepta la GPU.
        val f = minOf(1f, 4096f / max(ancho, alto))
        val mapa = Bitmap.createBitmap((ancho * f).roundToInt().coerceAtLeast(1), (alto * f).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val lienzo = Canvas(mapa).apply { scale(f, f) }
        if (conFondo) {
            // Fondo claro u oscuro segun la letra, para que siempre se lea.
            val clara = Color.luminance(color) > .4f
            val caja = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = if (clara) 0xD9101312.toInt() else 0xE6F4F7F5.toInt() }
            lienzo.drawRoundRect(0f, 0f, ancho, alto, margen * .6f, margen * .6f, caja)
        }
        lineas.forEachIndexed { i, l ->
            lienzo.drawText(l, (ancho - pincel.measureText(l)) / 2, margen / 2 + renglon * i - pincel.fontMetrics.ascent, pincel)
        }
        return mapa
    }

    /** Cambia texto o estilo conservando el tamaño de letra que se ve en el lienzo. */
    fun conTexto(capa: Capa, contenido: String, color: Int, conFondo: Boolean): Capa {
        val antes = dibujar(capa)
        val nueva = capa.copy(contenido = contenido, color = color, fondo = conFondo, nombre = contenido.lines().first().take(40))
        val ahora = dibujar(nueva)
        val escala = capa.alto / antes.height
        return nueva.copy(ancho = ahora.width * escala, alto = ahora.height * escala)
    }

    fun nuevoTexto(contenido: String, color: Int, conFondo: Boolean): Capa {
        val base = Capa(Tipo.TEXTO, contenido.lines().first().take(40), contenido = contenido, color = color, fondo = conFondo)
        val mapa = dibujar(base)
        val f = minOf(.8f, LIENZO_ANCHO * .8f / mapa.width, LIENZO_ALTO * .8f / mapa.height)
        return base.copy(ancho = mapa.width * f, alto = mapa.height * f)
    }

    /** Copia la imagen a la app, achicada: la original puede borrarse o dejar de dar permiso. */
    fun importar(contexto: Context, uri: Uri, destino: File): Bitmap {
        val mapa = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contexto.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val f = LADO_MAXIMO.toFloat() / max(info.size.width, info.size.height)
            if (f < 1) d.setTargetSize((info.size.width * f).roundToInt().coerceAtLeast(1), (info.size.height * f).roundToInt().coerceAtLeast(1))
        }
        destino.outputStream().use { check(mapa.compress(Bitmap.CompressFormat.PNG, 100, it)) { "no se pudo guardar" } }
        return mapa
    }
}
