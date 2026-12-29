package com.mickaell.mickstudio

import kotlin.math.roundToInt

/**
 * Cuenta cuadros y detecta los que faltan mirando los huecos entre marcas de tiempo.
 * No crea objetos por cuadro. Escribe un solo hilo; los demas solo leen.
 */
class ContadorCuadros(private val fps: Int) {
    @Volatile var cuadros = 0
        private set
    @Volatile var perdidos = 0
        private set
    @Volatile var peorHuecoMs = 0.0
        private set
    private var primeroUs = 0L
    @Volatile private var ultimoUs = 0L

    fun nuevo(us: Long) {
        if (cuadros == 0) {
            primeroUs = us
        } else {
            val hueco = us - ultimoUs
            perdidos += ((hueco * fps / 1e6).roundToInt() - 1).coerceAtLeast(0)
            peorHuecoMs = maxOf(peorHuecoMs, hueco / 1000.0)
        }
        ultimoUs = us
        cuadros++
    }

    /** Si la camara baja de fps por falta de luz no hay huecos, pero se nota aca. */
    val fpsReal: Double
        get() = if (cuadros < 2) 0.0 else (cuadros - 1) * 1e6 / (ultimoUs - primeroUs)

    val duracionS: Double
        get() = if (cuadros < 2) 0.0 else (ultimoUs - primeroUs) / 1e6

    val porcentajePerdido: Double
        get() = if (cuadros == 0) 0.0 else perdidos * 100.0 / (cuadros + perdidos)
}

/** Con la red atascada baja 20%; sin atasco recupera 5% por segundo hasta el maximo. */
fun siguienteBitrate(actual: Int, atascado: Boolean, minimo: Int, maximo: Int): Int =
    (if (atascado) actual / 5 * 4 else actual + actual / 20).coerceIn(minimo, maximo)
