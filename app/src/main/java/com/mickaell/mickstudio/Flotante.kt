package com.mickaell.mickstudio

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.Size
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams as Ventana
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Burbuja sobre el juego que se abre en un panel para manejar el vivo sin salir; con [siempre],
 * tambien para empezarlo. Android lo captura como a cualquier ventana: se ve en el vivo, por eso es
 * chico y translucido.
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
    private var vista: Flota? = null
    /** Con el panel abierto o reducido a la burbuja. */
    private var abierto = false
    /** Lo que muestra el panel. Empieza en el chat de todas las plataformas. */
    private var seccion = Seccion.CHAT
    /** Opacidad del fondo del panel, en %. El texto no se aclara: tiene que leerse sobre el juego. */
    private var opacidad = 60

    private enum class Seccion { CHAT, ESCENAS, SONIDO, FONDO }

    fun abrir(ctx: Context) {
        querido = ajustes(ctx).getBoolean("flotante", true)
        siempre = ajustes(ctx).getBoolean("siempre", false)
        opacidad = ajustes(ctx).getInt("opacidad", 60)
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

    /** Deja la ventana como corresponda ahora. Se puede llamar cuantas veces haga falta. */
    fun actualizar(ctx: Context) {
        val v = vista
        if (MainActivity.alFrente) oculta = false
        val toca = VivoServicio.vivo != null || (siempre && !oculta)
        if (querido && toca && Settings.canDrawOverlays(ctx) && !MainActivity.alFrente && !aLaVista) {
            if (v != null) v.refrescar()
            else vista = (if (abierto) Panel(ctx.applicationContext) else Burbuja(ctx.applicationContext)).takeIf { it.mostrar() }
        } else if (v != null) {
            v.sacar()
            vista = null
        }
    }

    private fun abrirPanel(ctx: Context, si: Boolean) {
        abierto = si
        vista?.sacar()
        vista = null
        actualizar(ctx)
    }

    /** Lo que queda para una ventana, sin las barras del sistema ni la camara. */
    private fun area(ctx: Context): Size {
        val m = ctx.resources.displayMetrics
        if (Build.VERSION.SDK_INT < 30) return Size(m.widthPixels, m.heightPixels - (24 * m.density).toInt())
        val w = ctx.getSystemService(WindowManager::class.java).currentWindowMetrics
        val i = w.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        return Size(w.bounds.width() - i.left - i.right, w.bounds.height() - i.top - i.bottom)
    }

    /** Una ventana sobre las demas apps. */
    @SuppressLint("ViewConstructor")
    private abstract class Flota(ctx: Context, ancho: Int, alto: Int) : FrameLayout(ctx) {
        private val ventanas = ctx.getSystemService(WindowManager::class.java)
        protected val lugar = Ventana(ancho, alto, Ventana.TYPE_APPLICATION_OVERLAY, 0, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.TOP or Gravity.START; @Suppress("DEPRECATION")
                softInputMode = if (Build.VERSION.SDK_INT >= 30) Ventana.SOFT_INPUT_ADJUST_RESIZE else Ventana.SOFT_INPUT_ADJUST_PAN }

        abstract fun refrescar()

        /**
         * Sin [foco], el teclado y los botones siguen siendo del juego: una ventana con foco se lo
         * quita, y muchos se pausan.
         */
        protected fun banderas(foco: Boolean) {
            val nuevas = Ventana.FLAG_WATCH_OUTSIDE_TOUCH or
                (if (foco) Ventana.FLAG_NOT_TOUCH_MODAL else Ventana.FLAG_NOT_FOCUSABLE) or
                (if (VivoServicio.vivo != null) Ventana.FLAG_KEEP_SCREEN_ON else 0)
            if (nuevas == lugar.flags) return
            lugar.flags = nuevas
            acomodar()
        }

        protected fun acomodar() { if (isAttachedToWindow) runCatching { ventanas.updateViewLayout(this, lugar) } }

        fun mostrar() = try {
            ventanas.addView(this, lugar)
            true
        } catch (e: RuntimeException) {
            // El permiso puede retirarse entre la consulta y este momento.
            Registro.anota("sin control flotante: ${e.javaClass.simpleName}")
            false
        }

        fun sacar() { runCatching { ventanas.removeView(this) } }

        /** Pegado al borde, arrastrar seria el gesto "atras" de Android y cerraria el juego. */
        protected fun sinGestos(v: View) = v.addOnLayoutChangeListener { w, _, _, _, _, _, _, _, _ ->
            w.systemGestureExclusionRects = listOf(Rect(0, 0, w.width, w.height))
        }

        protected fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
        protected fun fondo(color: Int, radio: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radio).toFloat() }
        protected fun colorVivo() = VivoServicio.vivo.let { if (it == null) GRIS else if (it.corte == null) ROJO else AMBAR }
    }

    /** Arrastrar mueve; tocar sin mover cuenta como un toque. */
    private class Arrastre(private val lugar: Ventana, private val mover: () -> Unit) : View.OnTouchListener {
        private var x0 = 0f
        private var y0 = 0f
        private var x = 0
        private var y = 0
        private var moviendo = false

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val tolerancia = ViewConfiguration.get(v.context).scaledTouchSlop
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val limite = area(v.context)
                    x0 = e.rawX; y0 = e.rawY; moviendo = false
                    // Al girar la pantalla el lugar guardado puede quedar afuera, aunque se vea adentro.
                    x = lugar.x.coerceIn(0, (limite.width - v.rootView.width).coerceAtLeast(0))
                    y = lugar.y.coerceIn(0, (limite.height - v.rootView.height).coerceAtLeast(0))
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - x0
                    val dy = e.rawY - y0
                    if (abs(dx) > tolerancia || abs(dy) > tolerancia) moviendo = true
                    if (moviendo) {
                        val limite = area(v.context)
                        lugar.x = (x + dx.toInt()).coerceIn(0, (limite.width - v.rootView.width).coerceAtLeast(0))
                        lugar.y = (y + dy.toInt()).coerceIn(0, (limite.height - v.rootView.height).coerceAtLeast(0))
                        mover()
                    }
                }
                MotionEvent.ACTION_UP -> if (!moviendo) v.performClick()
            }
            return true
        }
    }

    @SuppressLint("ViewConstructor")
    private class Burbuja(ctx: Context) : Flota(ctx, Ventana.WRAP_CONTENT, Ventana.WRAP_CONTENT) {
        private val luz = View(ctx)

        init {
            lugar.x = burbujaX
            lugar.y = if (burbujaY < 0) dp(120) else burbujaY
            addView(View(ctx).apply { background = fondo(0x99101312.toInt(), 22) }, LayoutParams(dp(44), dp(44), Gravity.CENTER))
            addView(luz, LayoutParams(dp(14), dp(14), Gravity.CENTER))
            minimumWidth = dp(52)
            minimumHeight = dp(52)
            contentDescription = "Burbuja de MickStudio"
            setOnClickListener { abrirPanel(context, true) }
            setOnTouchListener(Arrastre(lugar) { burbujaX = lugar.x; burbujaY = lugar.y; acomodar() })
            sinGestos(this)
            refrescar()
        }

        override fun refrescar() {
            banderas(false)
            luz.background = fondo(colorVivo(), 7)
        }
    }

    private var burbujaX = 0
    private var burbujaY = -1
    private var panelX = -1
    private var panelY = 0

    /** Estado arriba, una seccion en el medio y los botones abajo. Se mueve desde arriba y se agranda desde la esquina. */
    private class Panel(ctx: Context) : Flota(ctx, 0, 0) {
        private val columna = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        private val luz = View(ctx)
        private val estado = texto("", 13f).apply { fontFeatureSettings = "tnum" }
        private val detalle = texto("", 11f).apply { setTextColor(CLARO); fontFeatureSettings = "tnum" }
        private val ocultar = boton(R.drawable.ic_cerrar, "Ocultar burbuja") { oculta = true; abierto = false; actualizar(context) }
        private val franja = texto("", 14f).apply { setPadding(dp(14), dp(10), dp(14), dp(10)) }
        private val cuerpo = FrameLayout(ctx)
        private val botones = LinearLayout(ctx).apply { setPadding(dp(4), 0, dp(26), 0) }
        private val chat = ChatVista(ctx, null)
        private var visto = ""
        private var vistoCuerpo = ""
        /** El primer toque en "Terminar" solo avisa: un toque de mas no puede cortar el vivo. */
        private var porTerminar = false
        private val olvidar = Runnable { porTerminar = false; refrescar() }

        private val arriba: LinearLayout
        /** Hasta donde se ve con el teclado abierto; -1 sin teclado. */
        private var tope = -1

        init {
            arriba = LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(2), 0)
                addView(luz, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) })
                addView(LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; addView(estado); addView(detalle) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(boton(R.drawable.ic_minimizar, "Reducir a la burbuja") { abrirPanel(context, false) }, LinearLayout.LayoutParams(dp(44), dp(44)))
                addView(ocultar, LinearLayout.LayoutParams(dp(44), dp(44)))
                setOnTouchListener(mover())
            }
            chat.arrastrarCon(mover())
            sinGestos(arriba)
            columna.addView(arriba, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))
            columna.addView(franja, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            columna.addView(cuerpo, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            columna.addView(botones, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(46)))
            addView(columna)
            addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_agrandar)
                setColorFilter(CLARO)
                setPadding(dp(4), dp(8), 0, 0)
                contentDescription = "Cambiar tamaño"
                setOnTouchListener(::agrandar)
                sinGestos(this)
            }, LayoutParams(dp(30), dp(34), Gravity.BOTTOM or Gravity.END))
            clipToOutline = true
            reacomodar()
            chat.alElegir = ::reacomodar
            pintar()
            refrescar()
        }

        private fun mover() = Arrastre(lugar) { panelX = lugar.x; panelY = lugar.y; acomodar() }

        private fun medir(ancho: Int, alto: Int) {
            val a = area(context)
            lugar.width = ancho.coerceAtLeast(dp(300)).coerceAtMost(a.width)
            lugar.height = alto.coerceAtLeast(dp(if (escribible()) 420 else 190)).coerceAtMost(a.height)
            // Entero a la vista: si la esquina queda afuera ya no se puede achicar.
            lugar.x = lugar.x.coerceIn(0, a.width - lugar.width)
            lugar.y = lugar.y.coerceIn(0, a.height - lugar.height)
        }

        private fun escribible() = seccion == Seccion.CHAT && chat.elegida != null

        /** Vuelve al lugar y tamaño elegidos, o a lo mas parecido que entre ahora. */
        private fun reacomodar() {
            val a = ajustes(context)
            val ancho = a.getInt("ancho", dp(340))
            lugar.x = if (panelX < 0) (area(context).width - ancho) / 2 else panelX
            lugar.y = panelY
            medir(ancho, a.getInt("alto", dp(270)))
            val justo = tope in 0 until dp(330)
            for (v in listOf(arriba, botones)) v.visibility = if (justo) GONE else VISIBLE
            chat.sinPestanas(justo)
            if (tope >= 0) {
                lugar.height = lugar.height.coerceAtMost(tope)
                lugar.y = lugar.y.coerceAtMost(tope - lugar.height)
            }
            acomodar()
        }

        /** Sube el panel por encima del teclado. Antes de Android 11 no se sabe donde esta y queda lo que haga el sistema. */
        override fun onApplyWindowInsets(i: WindowInsets): WindowInsets {
            if (Build.VERSION.SDK_INT >= 30) {
                // Cuanto mide se pide a la pantalla: lo que llega aca a veces dice visible y alto 0.
                val w = context.getSystemService(WindowManager::class.java).currentWindowMetrics
                val alto = w.windowInsets.getInsets(WindowInsets.Type.ime()).bottom
                val arriba = w.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).top
                val nuevo = if (i.isVisible(WindowInsets.Type.ime()) && alto > 0) (w.bounds.height() - arriba - alto).coerceAtLeast(dp(80)) else -1
                if (nuevo != tope) { tope = nuevo; post(::reacomodar) }
            }
            return super.onApplyWindowInsets(i)
        }

        /** Al girar, lo que entraba a lo alto puede no entrar. */
        override fun onConfigurationChanged(nueva: Configuration) {
            super.onConfigurationChanged(nueva)
            reacomodar()
        }

        private var agarreX = 0f
        private var agarreY = 0f
        private fun agrandar(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { agarreX = lugar.width - e.rawX; agarreY = lugar.height - e.rawY }
                MotionEvent.ACTION_MOVE -> { medir((e.rawX + agarreX).toInt(), (e.rawY + agarreY).toInt()); acomodar() }
                MotionEvent.ACTION_UP -> {
                    panelX = lugar.x; panelY = lugar.y
                    ajustes(context).edit().putInt("ancho", lugar.width).putInt("alto", lugar.height).apply()
                }
            }
            return true
        }

        private fun pintar() {
            background = fondo(((opacidad * 255 / 100) shl 24) or 0x0B0E0D, 16)
            chat.opacar(opacidad)
        }

        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) enfocar(escribible())
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) enfocar(false)
            return super.dispatchTouchEvent(e)
        }

        /** El boton "atras" con el teclado a la vista devuelve el foco al juego. */
        override fun dispatchKeyEvent(e: KeyEvent): Boolean {
            if (e.keyCode == KeyEvent.KEYCODE_BACK) { if (e.action == KeyEvent.ACTION_UP) enfocar(false); return true }
            return super.dispatchKeyEvent(e)
        }

        /** El foco llega despues del toque, y la pagina ya pidio el teclado sin tenerlo: se lo pide de nuevo. */
        override fun onWindowFocusChanged(si: Boolean) {
            super.onWindowFocusChanged(si)
            if (si) postDelayed(chat::pedirTeclado, 300) else chat.soltarTeclado()
        }

        private var enfocado = false
        private fun enfocar(si: Boolean) { enfocado = si; banderas(si) }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            removeCallbacks(olvidar)
        }

        /** Se llama cada segundo: solo rehace lo que cambio, para no perder un toque. */
        override fun refrescar() {
            val vivo = VivoServicio.vivo
            val corte = vivo?.corte
            banderas(enfocado)
            estado.text = vivo?.estado(SystemClock.elapsedRealtime()) ?: "Fuera del aire"
            // Antes de empezar se dice a donde saldria: no es lo mismo la prueba que el canal.
            detalle.text = vivo?.destinos?.joinToString("  ·  ") ?: Accesos.nombreTransmitir()
            detalle.visibility = if (detalle.text.isEmpty()) GONE else VISIBLE
            val ahora = "$seccion|${Sonido.silenciado}|$corte|${vivo != null}|$porTerminar|${Accesos.nombreTransmitir()}"
            if (ahora != visto) { visto = ahora; armar(vivo != null, corte != null) }
            val estudio = Taller.estudio
            val dentro = if (seccion == Seccion.ESCENAS) "${vivo != null}|${estudio.activaId}|${estudio.escenas.map { it.id + it.nombre }}" else "$seccion"
            if (dentro != vistoCuerpo) { vistoCuerpo = dentro; llenar() }
        }

        private fun armar(enVivo: Boolean, cortado: Boolean) {
            luz.background = fondo(colorVivo(), 4)
            ocultar.visibility = if (enVivo) GONE else VISIBLE
            franja.visibility = if (porTerminar || cortado) VISIBLE else GONE
            franja.text = if (porTerminar) "Toca otra vez el botón rojo para terminar" else "Volver a capturar"
            franja.setTextColor(if (porTerminar) Color.WHITE else 0xFF2A1D00.toInt())
            franja.setShadowLayer(0f, 0f, 0f, 0)
            franja.setBackgroundColor(if (porTerminar) 0xFFB3261E.toInt() else AMBAR)
            if (porTerminar) { franja.setOnClickListener(null); franja.isClickable = false } else franja.setOnClickListener { pedir(VivoServicio.RETOMAR) }
            botones.removeAllViews()
            if (enVivo) accion(R.drawable.ic_stop, "Terminar", fondoBoton = ROJO) {
                removeCallbacks(olvidar)
                if (porTerminar) {
                    porTerminar = false
                    context.startService(Intent(context, VivoServicio::class.java).setAction(VivoServicio.DETENER))
                } else {
                    porTerminar = true
                    postDelayed(olvidar, 4000)
                }
                refrescar()
            } else {
                accion(R.drawable.ic_acceso_vivo, Accesos.nombreTransmitir(), propio = true) { pedir(CapturaActivity.TRANSMITIR) }
                accion(R.drawable.ic_acceso_grabar, "Grabar", propio = true) { pedir(CapturaActivity.GRABAR) }
            }
            ver(R.drawable.ic_chat, "Chat", Seccion.CHAT)
            ver(R.drawable.ic_escenas, "Escenas", Seccion.ESCENAS)
            val mudo = Sonido.silenciado
            if (enVivo) accion(if (mudo) R.drawable.ic_mic_off else R.drawable.ic_mic, if (mudo) "Activar micrófono" else "Silenciar micrófono", color = if (mudo) ROJO else Color.WHITE) {
                Sonido.silenciar(!mudo)
                refrescar()
            }
            ver(R.drawable.ic_mezclador, "Volumen", Seccion.SONIDO)
            ver(R.drawable.ic_opacidad, "Opacidad del fondo", Seccion.FONDO)
            accion(R.drawable.ic_abrir_app, "Abrir MickStudio") {
                context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }

        private fun llenar() {
            cuerpo.removeAllViews()
            reacomodar()
            if (seccion == Seccion.CHAT) return cuerpo.addView(chat)
            enfocar(false)
            val lista = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(4), dp(14), dp(4)) }
            cuerpo.addView(ScrollView(context).apply { addView(lista) })
            when (seccion) {
                Seccion.ESCENAS -> for (e in Taller.estudio.escenas) lista.addView(texto(e.nombre, 15f).apply {
                    val activa = e.id == Taller.estudio.activaId
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), 0, dp(12), 0)
                    isSelected = activa
                    if (activa) { background = fondo(ACTIVO, 12); contentDescription = e.nombre + if (VivoServicio.vivo != null) ", al aire" else ", elegida" }
                    setOnClickListener { Taller.activar(e.id); refrescar() }
                }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))
                Seccion.SONIDO -> {
                    val tope = (Sonido.MAXIMO * 10).toInt()
                    barra(lista, "Juego", 0, tope, 10, (Sonido.juego * 10).roundToInt()) { Sonido.poner(juego = it / 10f) }
                    barra(lista, "Micrófono", 0, tope, 10, (Sonido.microfono * 10).roundToInt()) { Sonido.poner(microfono = it / 10f) }
                }
                // Con menos de 20% ya no se distingue donde esta el panel.
                else -> barra(lista, "Opacidad del fondo", 4, 20, 5, opacidad / 5) {
                    opacidad = it * 5
                    ajustes(context).edit().putInt("opacidad", opacidad).apply()
                    pintar()
                }
            }
        }

        private fun barra(lista: LinearLayout, nombre: String, desde: Int, hasta: Int, paso: Int, valor: Int, alCambiar: (Int) -> Unit) {
            val titulo = texto("$nombre  ${valor * paso}%", 14f).apply { setPadding(0, dp(8), 0, 0); fontFeatureSettings = "tnum" }
            lista.addView(titulo)
            lista.addView(SeekBar(context).apply {
                min = desde
                max = hasta
                progress = valor
                contentDescription = nombre
                progressTintList = ColorStateList.valueOf(VERDE)
                thumbTintList = ColorStateList.valueOf(Color.WHITE)
                progressBackgroundTintList = ColorStateList.valueOf(CLARO)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(b: SeekBar, n: Int, persona: Boolean) {
                        if (!persona) return
                        titulo.text = "$nombre  ${n * paso}%"
                        alCambiar(n)
                    }
                    override fun onStartTrackingTouch(b: SeekBar) = Unit
                    override fun onStopTrackingTouch(b: SeekBar) = Unit
                })
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(40)))
        }

        /** Android no deja tocar el permiso de captura con algo encima. */
        private fun pedir(accion: String) {
            val ctx = context
            abrirPanel(ctx, false)
            ctx.startActivity(CapturaActivity.intent(ctx, accion))
        }

        private fun ver(icono: Int, nombre: String, cual: Seccion) = accion(icono, nombre, activo = seccion == cual) {
            seccion = if (seccion == cual) Seccion.CHAT else cual
            refrescar()
        }

        private fun accion(icono: Int, nombre: String, activo: Boolean = false, propio: Boolean = false, color: Int = Color.WHITE, fondoBoton: Int? = null, alTocar: () -> Unit) {
            val b = boton(icono, nombre, alTocar).apply {
                if (propio) { clearColorFilter(); setPadding(dp(5), dp(5), dp(5), dp(5)) } else setColorFilter(color)
                isSelected = activo
                (fondoBoton ?: ACTIVO.takeIf { activo })?.let { background = fondo(it, 18) }
            }
            botones.addView(FrameLayout(context).apply { addView(b, LayoutParams(dp(36), dp(36), Gravity.CENTER)); setOnClickListener { alTocar() }; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO },
                LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }

        private fun boton(icono: Int, nombre: String, alTocar: () -> Unit) = ImageView(context).apply {
            setImageResource(icono)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = nombre
            setOnClickListener { alTocar() }
        }

        private fun texto(t: String, tamano: Float) = TextView(context).apply {
            text = t
            textSize = tamano
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            sombra(this)
        }
    }

    private val GRIS = 0xFFADB7B2.toInt()
    private val CLARO = 0xFFD5DCD8.toInt()
    private val ACTIVO = 0x40FFFFFF
    private val VERDE = 0xFF72DF9B.toInt()
    private val ROJO = 0xFFFF5449.toInt()
    private val AMBAR = 0xFFFFC04D.toInt()
}
