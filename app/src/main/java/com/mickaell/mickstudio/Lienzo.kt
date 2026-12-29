package com.mickaell.mickstudio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

/** Aire alrededor del lienzo, para que las manijas de una capa a pantalla completa se alcancen. */
val MARGEN_LIENZO = 16.dp

/** Donde cae el lienzo 16:9 dentro del espacio que haya. */
private class Marco(tamaño: Size, margen: Float) {
    val escala = max(.01f, min((tamaño.width - margen * 2) / LIENZO_ANCHO, (tamaño.height - margen * 2) / LIENZO_ALTO))
    val origen = Offset((tamaño.width - LIENZO_ANCHO * escala) / 2, (tamaño.height - LIENZO_ALTO * escala) / 2)
    fun aLienzo(p: Offset) = (p - origen) / escala
    fun aVista(x: Float, y: Float) = origen + Offset(x, y) * escala
}

@Composable
fun Lienzo(proporcionTelefono: Float, modifier: Modifier = Modifier) {
    val escena = Taller.estudio.activa
    val elegida = Taller.elegida
    val version = Imagenes.version
    val acento = MaterialTheme.colorScheme.primary
    val medidor = rememberTextMeasurer()
    val estiloPantalla = MaterialTheme.typography.titleSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    var guias by remember { mutableStateOf<Pair<Float?, Float?>>(null to null) }

    Canvas(
        modifier
            .semantics {
                contentDescription = "Lienzo de la escena ${escena.nombre}, ${escena.capas.count { it.visible }} capas visibles. " +
                    "Las capas también se ajustan desde la lista."
            }
            .pointerInput(Unit) {
                val alcance = 28.dp.toPx()
                awaitEachGesture {
                    val toque = awaitFirstDown()
                    val marco = Marco(Size(size.width.toFloat(), size.height.toFloat()), MARGEN_LIENZO.toPx())
                    val p = marco.aLienzo(toque.position)
                    val previa = Taller.elegida?.takeIf { it.visible && !it.bloqueada }
                    val esquina = previa?.esquinas()?.let { e ->
                        (0..3).map { it to (marco.aVista(e[it * 2], e[it * 2 + 1]) - toque.position).getDistance() }
                            .minBy { it.second }.takeIf { it.second < alcance }?.first
                    }
                    val tocada = Taller.estudio.activa.capaEn(p.x, p.y)
                    // Arrastrar mueve la elegida aunque otra la tape: si no, seria imposible agarrarla.
                    var inicio = if (previa != null && (esquina != null || previa.contiene(p.x, p.y))) previa else tocada
                    var corrido = Offset.Zero
                    var zoom = 1f
                    var giro = 0f
                    var moviendo = false
                    try {
                        do {
                            val evento = awaitPointerEvent()
                            corrido += evento.calculatePan()
                            zoom *= evento.calculateZoom()
                            giro += evento.calculateRotation()
                            // Con dos dedos alcanza con tener una elegida: en capas chicas no entran.
                            if (evento.changes.count { it.pressed } > 1 && inicio == null) inicio = previa
                            if (!moviendo && (corrido.getDistance() > viewConfiguration.touchSlop || abs(zoom - 1) > .03f || abs(giro) > 8f)) {
                                moviendo = true
                                inicio?.let { Taller.elegidaId = it.id }
                            }
                            val base = inicio
                            if (moviendo && base != null) {
                                val nueva = if (esquina != null && zoom == 1f) {
                                    guias = null to null
                                    base.desdeEsquina(esquina, corrido / marco.escala)
                                } else {
                                    // Los primeros grados no cuentan: al pellizcar siempre se gira un poco.
                                    val g = if (abs(giro) < 8f) 0f else giro - 8f * sign(giro)
                                    val libre = base.copy(
                                        x = base.x + corrido.x / marco.escala, y = base.y + corrido.y / marco.escala,
                                        giro = if (g == 0f) base.giro else giroConIman(base.giro + g)
                                    ).escalada(zoom)
                                    val iman = libre.iman(8.dp.toPx() / marco.escala)
                                    guias = iman.guiaX to iman.guiaY
                                    libre.copy(x = libre.x + iman.dx, y = libre.y + iman.dy)
                                }
                                Taller.durante { it.cambiarCapa(base.id) { nueva } }
                                evento.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (evento.changes.any { it.pressed })
                        if (!moviendo && esquina == null) Taller.elegidaId = tocada?.id
                    } finally {
                        guias = null to null
                        Taller.terminarGesto()
                    }
                }
            }
    ) {
        version // redibuja cuando termina de cargar una imagen
        val marco = Marco(size, MARGEN_LIENZO.toPx())
        val lado = Size(LIENZO_ANCHO, LIENZO_ALTO) * marco.escala
        drawRect(Color.Black, marco.origen, lado)
        clipRect(marco.origen.x, marco.origen.y, marco.origen.x + lado.width, marco.origen.y + lado.height) {
            escena.capas.forEach { if (it.visible) capa(it, marco, proporcionTelefono, medidor, estiloPantalla) }
        }
        guias.first?.let { x -> drawLine(acento, marco.aVista(x, 0f), marco.aVista(x, LIENZO_ALTO), 1.5.dp.toPx()) }
        guias.second?.let { y -> drawLine(acento, marco.aVista(0f, y), marco.aVista(LIENZO_ANCHO, y), 1.5.dp.toPx()) }
        if (elegida != null && elegida.visible) seleccion(elegida, marco, acento)
    }
}

/** Escala dejando quieta la esquina opuesta a la que se arrastra. */
private fun Capa.desdeEsquina(i: Int, corrido: Offset): Capa {
    val e = esquinas()
    val fija = Offset(e[(3 - i) * 2], e[(3 - i) * 2 + 1])
    val diagonal = Offset(e[i * 2], e[i * 2 + 1]) - fija
    val hasta = diagonal + corrido
    val nueva = escalada((hasta.x * diagonal.x + hasta.y * diagonal.y) / diagonal.getDistanceSquared())
    val centro = fija + (Offset(x, y) - fija) * (nueva.ancho / ancho)
    return nueva.copy(x = centro.x, y = centro.y)
}

private fun DrawScope.capa(c: Capa, marco: Marco, proporcionTelefono: Float, medidor: TextMeasurer, estilo: TextStyle) {
    val centro = marco.aVista(c.x, c.y)
    val w = c.ancho * marco.escala
    val h = c.alto * marco.escala
    val esquina = centro - Offset(w / 2, h / 2)
    withTransform({ rotate(c.giro, centro) }) {
        if (c.tipo == Tipo.PANTALLA) {
            // La captura es 16:9 y trae franjas negras si el telefono es mas alargado.
            drawRect(Color.Black, esquina, Size(w, h), alpha = c.opacidad)
            val util = if (proporcionTelefono > w / h) Size(w, w / proporcionTelefono) else Size(h * proporcionTelefono, h)
            val origen = centro - Offset(util.width / 2, util.height / 2)
            drawRect(Color(0xFF26332E), origen, util, alpha = c.opacidad)
            val rotulo = medidor.measure("Pantalla del juego", estilo)
            if (rotulo.size.width < util.width) drawText(rotulo, topLeft = centro - Offset(rotulo.size.width / 2f, rotulo.size.height / 2f))
        } else Imagenes.de(c.dibujo)?.let {
            drawImage(
                it.asImageBitmap(), dstOffset = IntOffset(esquina.x.roundToInt(), esquina.y.roundToInt()),
                dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)), alpha = c.opacidad
            )
        }
    }
}

private fun DrawScope.seleccion(c: Capa, marco: Marco, acento: Color) {
    val e = c.esquinas()
    val puntos = (0..3).map { marco.aVista(e[it * 2], e[it * 2 + 1]) }
    val borde = Path().apply {
        moveTo(puntos[0].x, puntos[0].y)
        for (i in listOf(1, 3, 2)) lineTo(puntos[i].x, puntos[i].y)
        close()
    }
    drawPath(borde, Color.Black.copy(alpha = .5f), style = Stroke(4.dp.toPx()))
    drawPath(borde, acento, style = Stroke(2.dp.toPx()))
    if (!c.bloqueada) puntos.forEach {
        drawCircle(Color(0xFF06301A), 8.dp.toPx(), it)
        drawCircle(acento, 6.dp.toPx(), it)
    }
}
