package com.mickaell.mickstudio

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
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
import kotlin.math.roundToInt

/**
 * Burbuja sobre el juego para manejar el vivo sin salir; con [siempre], tambien para empezarlo. Android lo captura como a cualquier
 * ventana: se ve en el vivo, por eso es chico y translucido.
 *
 * Android presta el permiso mientras dura la captura y lo retira al terminar, asi que no hay que
 * pedirlo. Si la captura se corta el boton se va, salvo que la persona lo haya dado en los ajustes.
 * Para verla fuera del vivo si hace falta darlo. Mientras hay una ventana a la vista Android no
 * congela la app, asi que no necesita un servicio; si la cierra igual, vuelve con el acceso directo.
 *
 * En vivo, mientras esta visible la pantalla no se apaga sola: desde Android 16 bloquearla corta la captura.
 */
object Flotante {
    var querido by mutableStateOf(true)
        private set
    var siempre by mutableStateOf(false)
        private set
    /** Se escondio a mano: vuelve al abrir la app o con el acceso directo. */
    private var oculta = false
    private var vista: Boton? = null

    fun abrir(ctx: Context) {
        querido = ajustes(ctx).getBoolean("flotante", true)
        siempre = ajustes(ctx).getBoolean("siempre", false)
    }

    fun elegir(ctx: Context, si: Boolean) {
        querido = si
        ajustes(ctx).edit().putBoolean("flotante", si).apply()
    }

    fun elegirSiempre(ctx: Context, si: Boolean) {
        siempre = si
        oculta = false
        ajustes(ctx).edit().putBoolean("siempre", si).apply()
    }

    private fun ajustes(ctx: Context) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    /** Deja el boton como corresponda ahora. Se puede llamar cuantas veces haga falta. */
    fun actualizar(ctx: Context) {
        val v = vista
        if (MainActivity.alFrente) oculta = false
        val toca = VivoServicio.vivo != null || (siempre && !oculta)
        if (querido && toca && Settings.canDrawOverlays(ctx) && !MainActivity.alFrente) {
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
            BANDERAS, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; y = dp(120) }
        private val lista = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
        private val panel = ScrollView(ctx).apply { addView(lista); background = fondo(0xF01B201E.toInt(), 16); visibility = GONE }
        private val luz = View(ctx)
        private var visto = ""
        private val estado = TextView(ctx).apply {
            setTextColor(0xFFADB7B2.toInt())
            textSize = 13f
            setPadding(dp(14), dp(8), dp(14), dp(6))
            fontFeatureSettings = "tnum"
        }
        /** El primer toque en "Terminar" solo avisa: un toque de mas no puede cortar el vivo. */
        private var porTerminar = false
        private val olvidar = Runnable { porTerminar = false; refrescar() }

        init {
            orientation = HORIZONTAL
            val circulo = FrameLayout(ctx).apply {
                addView(View(ctx).apply { background = fondo(0x99101312.toInt(), 22) }, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
                addView(luz, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
                contentDescription = "Burbuja de MickStudio"
                setOnClickListener { if (panel.visibility == GONE) { refrescar(); panel.visibility = VISIBLE } else cerrar() }
                setOnTouchListener(Arrastre())
                // Pegada al borde, arrastrarla seria el gesto "atras" de Android y cerraria el juego.
                addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.systemGestureExclusionRects = listOf(Rect(0, 0, v.width, v.height)) }
            }
            addView(circulo, LayoutParams(dp(52), dp(52)))
            addView(panel, LayoutParams(dp(248), LayoutParams.WRAP_CONTENT))
            refrescar()
        }

        /** Un toque afuera, o en el hueco debajo del circulo. */
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (panel.visibility == VISIBLE) { cerrar(); refrescar() }
            return true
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
            val vivo = VivoServicio.vivo
            val corte = vivo?.corte
            val banderas = BANDERAS or if (vivo != null) Ventana.FLAG_KEEP_SCREEN_ON else 0
            if (banderas != lugar.flags) {
                lugar.flags = banderas
                if (isAttachedToWindow) runCatching { ventanas.updateViewLayout(this, lugar) }
            }
            estado.text = vivo?.let { (listOf(it.estado(SystemClock.elapsedRealtime())) + it.destinos).joinToString("\n") } ?: "Fuera del aire"
            val ahora = "${estudio.activaId}|${estudio.escenas.map { it.id + it.nombre }}|${Sonido.silenciado}|${Sonido.juego}|${Sonido.microfono}|$corte|${vivo != null}|$porTerminar|${Accesos.nombreTransmitir()}"
            if (ahora == visto) return
            visto = ahora
            luz.background = fondo(if (vivo == null) GRIS else if (corte == null) ROJO else AMBAR, 7)
            lista.removeAllViews()
            lista.addView(estado)
            if (corte != null) fila("Volver a capturar", null, AMBAR) { pedir(VivoServicio.RETOMAR) }
            for (e in estudio.escenas) fila(e.nombre, null, if (e.id != estudio.activaId) null else if (vivo != null) ROJO else VERDE) { Taller.activar(e.id); refrescar() }
            if (vivo == null) {
                fila(Accesos.nombreTransmitir(), R.drawable.ic_acceso_vivo, null) { pedir(CapturaActivity.TRANSMITIR) }
                fila("Grabar", R.drawable.ic_acceso_grabar, null) { pedir(CapturaActivity.GRABAR) }
            }
            val mic = !Sonido.silenciado
            if (vivo != null) fila(if (mic) "Silenciar micrófono" else "Activar micrófono", if (mic) R.drawable.ic_mic else R.drawable.ic_mic_off, null) {
                Sonido.silenciar(mic)
                refrescar()
            }
            if (vivo != null) {
                volumen("Juego", Sonido.juego) { Sonido.poner(juego = it) }
                volumen("Micrófono", Sonido.microfono) { Sonido.poner(microfono = it) }
            }
            fila("Abrir MickStudio", R.drawable.ic_edit, null) {
                cerrar()
                context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            if (vivo == null) fila("Ocultar burbuja", R.drawable.ic_visibility_off, null) { oculta = true; actualizar(context) }
            else fila(if (porTerminar) "¿Seguro? Toca otra vez" else "Terminar", R.drawable.ic_stop, if (porTerminar) ROJO else null) {
                removeCallbacks(olvidar)
                if (porTerminar) {
                    cerrar()
                    context.startService(Intent(context, VivoServicio::class.java).setAction(VivoServicio.DETENER))
                } else {
                    porTerminar = true
                    postDelayed(olvidar, 4000)
                    refrescar()
                }
            }
        }

        private fun volumen(nombre: String, valor: Float, alCambiar: (Float) -> Unit) {
            val f = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(44), 0, 0, 0) }
            f.addView(TextView(context).apply { text = "$nombre ${(valor * 100).roundToInt()}%"; textSize = 15f; setTextColor(Color.WHITE); maxLines = 1 }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            for ((signo, paso, accion) in listOf(Triple("−", -1, "Bajar"), Triple("+", 1, "Subir"))) f.addView(TextView(context).apply {
                text = signo
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(VERDE)
                contentDescription = "$accion $nombre"
                setOnClickListener { alCambiar(((valor * 10).roundToInt() + paso) / 10f); refrescar() }
            }, LayoutParams(dp(44), dp(48)))
            lista.addView(f, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        private fun cerrar() { panel.visibility = GONE; porTerminar = false }

        private fun pedir(accion: String) {
            cerrar()
            context.startActivity(CapturaActivity.intent(context, accion))
        }

        private fun fila(texto: String, icono: Int?, marca: Int?, alTocar: () -> Unit) {
            val f = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(14), 0)
                minimumHeight = dp(48)
                setOnClickListener { alTocar() }
                if (marca == ROJO && icono == null) contentDescription = "$texto, al aire"
            }
            val dibujo: View = if (icono != null) ImageView(context).apply { setImageResource(icono); if (icono != R.drawable.ic_acceso_vivo && icono != R.drawable.ic_acceso_grabar) setColorFilter(marca ?: GRIS) }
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

    /** Deja pasar el teclado y los toques al juego, y avisa de los de afuera para cerrar el panel. */
    private const val BANDERAS = Ventana.FLAG_NOT_FOCUSABLE or Ventana.FLAG_WATCH_OUTSIDE_TOUCH
    private val GRIS = 0xFFADB7B2.toInt()
    private val VERDE = 0xFF72DF9B.toInt()
    private val ROJO = 0xFFFF5449.toInt()
    private val AMBAR = 0xFFFFC04D.toInt()
}
