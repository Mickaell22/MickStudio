package com.mickaell.mickstudio

import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Lo que se puede hacer sin abrir la app: desde la burbuja o manteniendo apretado el icono. */
object Accesos {
    var salida by mutableStateOf<Salida?>(null)
        private set
    /** Falta elegir a donde: la pantalla principal abre el formulario. */
    var pedirDestinos by mutableStateOf(false)

    fun abrir(ctx: Context) {
        val a = ajustes(ctx)
        if (a.contains("twitch")) salida = Salida(
            a.getBoolean("twitch", false), a.getBoolean("kick", false), a.getBoolean("prueba", true), a.getBoolean("grabar", false)
        )
    }

    fun recordar(ctx: Context, s: Salida) {
        salida = s
        ajustes(ctx).edit().putBoolean("twitch", s.twitch).putBoolean("kick", s.kick)
            .putBoolean("prueba", s.prueba).putBoolean("grabar", s.grabar).apply()
    }

    private fun ajustes(ctx: Context) = ctx.getSharedPreferences("salida", Context.MODE_PRIVATE)

    fun nombreTransmitir() = salida?.nombre(Cuentas.todas) ?: "Transmitir"

    /** El texto dice a donde saldria, asi que se rehace al dejar la app: ahi se cambian las cuentas. */
    fun publicar(ctx: Context) {
        fun acceso(accion: String, nombre: String, icono: Int) = ShortcutInfo.Builder(ctx, accion)
            .setShortLabel(nombre).setIcon(Icon.createWithResource(ctx, icono))
            .setIntent(CapturaActivity.intent(ctx, accion)).build()
        ctx.getSystemService(ShortcutManager::class.java).dynamicShortcuts = listOf(
            acceso(CapturaActivity.TRANSMITIR, nombreTransmitir(), R.drawable.ic_acceso_vivo),
            acceso(CapturaActivity.GRABAR, "Grabar", R.drawable.ic_acceso_grabar),
            acceso(CapturaActivity.BURBUJA, "Mostrar burbuja", R.drawable.ic_acceso_burbuja),
        )
    }
}
