package com.mickaell.mickstudio

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** El mezclador. Los volumenes quedan para la proxima vez; el silencio no, para no empezar mudo sin saberlo. */
object Sonido {
    /** Mas de 1 amplifica: el microfono suele quedar por debajo del juego. */
    const val MAXIMO = 2f

    var juego by mutableFloatStateOf(1f)
        private set
    var microfono by mutableFloatStateOf(1f)
        private set
    var silenciado by mutableStateOf(false)
        private set
    /** Lo pone [VivoServicio] mientras hay algo que mezclar. */
    var alCambiar: (() -> Unit)? = null
    private var ajustes: SharedPreferences? = null

    fun abrir(ctx: Context) {
        val a = ctx.getSharedPreferences("sonido", Context.MODE_PRIVATE).also { ajustes = it }
        juego = a.getFloat("juego", 1f)
        microfono = a.getFloat("microfono", 1f)
    }

    fun poner(juego: Float = this.juego, microfono: Float = this.microfono) {
        this.juego = juego.coerceIn(0f, MAXIMO)
        this.microfono = microfono.coerceIn(0f, MAXIMO)
        ajustes?.edit()?.putFloat("juego", this.juego)?.putFloat("microfono", this.microfono)?.apply()
        alCambiar?.invoke()
    }

    fun silenciar(si: Boolean) {
        silenciado = si
        alCambiar?.invoke()
    }
}
