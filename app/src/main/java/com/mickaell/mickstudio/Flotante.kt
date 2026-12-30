package com.mickaell.mickstudio

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.WindowManager.LayoutParams as Ventana
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs

/**
 * Boton sobre el juego para cambiar de escena sin salir. Android lo captura como a cualquier
 * ventana: se ve en el vivo, por eso es chico y translucido.
 *
 * Android presta el permiso mientras dura la captura y lo retira al terminar, asi que no hay que
 * pedirlo. Si la captura se corta el boton se va, salvo que la persona lo haya dado en los ajustes.
 *
 * Mientras esta visible la pantalla no se apaga sola: desde Android 16 bloquearla corta la captura.
 */
object Flotante {
    var querido by mutableStateOf(true)
        private set
    private var vista: Boton? = null

    fun abrir(ctx: Context) {
        querido = ajustes(ctx).getBoolean("flotante", true)
    }

    fun elegir(ctx: Context, si: Boolean) {
        querido = si
        ajustes(ctx).edit().putBoolean("flotante", si).apply()
    }

    private fun ajustes(ctx: Context) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    /** Deja el boton como corresponda ahora. Se puede llamar cuantas veces haga falta. */
    fun actualizar(ctx: Context) {
        val v = vista
        if (querido && Settings.canDrawOverlays(ctx) && VivoServicio.vivo != null && !MainActivity.alFrente) {
            if (v == null) vista = Boton(ctx.applicationContext).also { if (!it.mostrar()) vista = null } else v.refrescar()
        } else if (v != null) {
            v.sacar()
            vista = null
        }
    }

    @SuppressLint("ViewConstructor")
    private class Boton(ctx: Context) : LinearLayout(ctx) {
        private val ventanas = ctx.getSystemService(WindowManager::class.java)
        private val lugar = Ventana(
            Ventana.WRAP_CONTENT, Ventana.WRAP_CONTENT, Ventana.TYPE_APPLICATION_OVERLAY,
            Ventana.FLAG_NOT_FOCUSABLE or Ventana.FLAG_KEEP_SCREEN_ON, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; y = dp(120) }
        private val lista = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
        private val panel = ScrollView(ctx).apply { addView(lista); background = fondo(0xF01B201E.toInt(), 16); visibility = GONE }
        private val luz = View(ctx)
        private var visto = ""

        init {
            orientation = HORIZONTAL
            val circulo = FrameLayout(ctx).apply {
                addView(View(ctx).apply { background = fondo(0x99101312.toInt(), 22) }, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
                addView(luz, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
                contentDescription = "Escenas de MickStudio"
                setOnClickListener { panel.visibility = if (panel.visibility == GONE) VISIBLE else GONE }
                setOnTouchListener(Arrastre())
            }
            addView(circulo, LayoutParams(dp(52), dp(52)))
            addView(panel, LayoutParams(dp(220), LayoutParams.WRAP_CONTENT))
            refrescar()
        }

        fun mostrar() = try {
            ventanas.addView(this, lugar)
            true
        } catch (e: RuntimeException) {
            // El permiso puede retirarse entre la consulta y este momento.
            Registro.anota("sin control flotante: ${e.javaClass.simpleName}")
            false
        }

        fun sacar() { runCatching { ventanas.removeView(this) } }

        /** Se llama cada segundo: solo rehace el panel si algo cambio, para no perder un toque. */
        fun refrescar() {
            val estudio = Taller.estudio
            val corte = VivoServicio.vivo?.corte
            val ahora = "${estudio.activaId}|${estudio.escenas.map { it.id + it.nombre }}|${VivoServicio.microfono}|$corte"
            if (ahora == visto) return
            visto = ahora
            luz.background = fondo(if (corte == null) ROJO else AMBAR, 7)
            lista.removeAllViews()
            if (corte != null) fila("Volver a capturar", null, AMBAR) { cerrar(); context.startActivity(MainActivity.retomar(context)) }
            for (e in estudio.escenas) fila(e.nombre, null, if (e.id == estudio.activaId) ROJO else null) { Taller.activar(e.id); refrescar() }
            val mic = VivoServicio.microfono
            fila(if (mic) "Silenciar micrófono" else "Activar micrófono", if (mic) R.drawable.ic_mic else R.drawable.ic_mic_off, null) {
                VivoServicio.ponerMicrofono(!mic)
                refrescar()
            }
            fila("Abrir MickStudio", R.drawable.ic_edit, null) {
                cerrar()
                context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }

        private fun cerrar() { panel.visibility = GONE }

        private fun fila(texto: String, icono: Int?, marca: Int?, alTocar: () -> Unit) {
            val f = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(14), 0)
                minimumHeight = dp(48)
                setOnClickListener { alTocar() }
                if (marca == ROJO) contentDescription = "$texto, al aire"
            }
            val dibujo: View = if (icono != null) ImageView(context).apply { setImageResource(icono); setColorFilter(0xFFADB7B2.toInt()) }
                else View(context).apply { if (marca != null) background = fondo(marca, 5) }
            f.addView(dibujo, LayoutParams(dp(if (icono != null) 20 else 10), dp(if (icono != null) 20 else 10)).apply {
                marginEnd = dp(if (icono != null) 10 else 15); marginStart = dp(if (icono != null) 0 else 5)
            })
            f.addView(TextView(context).apply {
                text = texto
                textSize = 15f
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            lista.addView(f, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        /** Arrastrar mueve; tocar sin mover abre. */
        private inner class Arrastre : OnTouchListener {
            private val tolerancia = ViewConfiguration.get(context).scaledTouchSlop
            private var x0 = 0f
            private var y0 = 0f
            private var x = 0
            private var y = 0
            private var moviendo = false

            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; x = lugar.x; y = lugar.y; moviendo = false }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - x0
                        val dy = e.rawY - y0
                        if (abs(dx) > tolerancia || abs(dy) > tolerancia) moviendo = true
                        if (moviendo) {
                            val limite = resources.displayMetrics
                            lugar.x = (x + dx.toInt()).coerceIn(0, (limite.widthPixels - v.width).coerceAtLeast(0))
                            lugar.y = (y + dy.toInt()).coerceIn(0, (limite.heightPixels - v.height).coerceAtLeast(0))
                            runCatching { ventanas.updateViewLayout(this@Boton, lugar) }
                        }
                    }
                    MotionEvent.ACTION_UP -> if (!moviendo) v.performClick()
                }
                return true
            }
        }

        private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
        private fun fondo(color: Int, radio: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radio).toFloat() }
    }

    private val ROJO = 0xFFFF5449.toInt()
    private val AMBAR = 0xFFFFC04D.toInt()
}
