package com.mickaell.mickstudio

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

private const val GRIS = 0xFFADB7B2.toInt()
private const val FONDO = 0xFF101312.toInt()
private const val ELEGIDA = 0xFF2A332F.toInt()

private fun logo(plataforma: String) = if (plataforma == Cuentas.TWITCH) R.drawable.ic_twitch else R.drawable.ic_kick

/**
 * Chats con una pestaña por plataforma y otra con todos. "Todos" solo se lee; en la de cada
 * plataforma va su chat oficial, donde se escribe con la cuenta de uno. La usan la app y el panel
 * flotante; ahi [alCerrar] es null, y el fondo lo pone el panel para que se vea el juego.
 */
@SuppressLint("ViewConstructor")
class ChatVista(ctx: Context, private val alCerrar: (() -> Unit)?) : LinearLayout(ctx) {
    private val pestanas = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(4), dp(4), dp(4)) }
    private val cuerpo = FrameLayout(ctx)
    private val aviso = TextView(ctx).apply { setTextColor(GRIS); textSize = 13f; sombra(this); setPadding(dp(12), dp(4), dp(12), dp(4)) }
    private val lista = ListView(ctx).apply {
        divider = null
        isStackFromBottom = true
        // Sigue a lo ultimo salvo que se haya subido a leer.
        transcriptMode = ListView.TRANSCRIPT_MODE_NORMAL
        selector = android.graphics.drawable.ColorDrawable(0)
        adapter = Mensajes()
    }
    private var web: WebView? = null
    /** Null es "Todos". */
    var elegida: String? = null
        private set
    /** Cambio la pestaña: la de una plataforma necesita mas alto para escribir. */
    var alElegir: (() -> Unit)? = null
    private val refrescar: () -> Unit = {
        (lista.adapter as BaseAdapter).notifyDataSetChanged()
        avisar()
    }

    init {
        orientation = VERTICAL
        if (alCerrar != null) setBackgroundColor(FONDO) else pestanas.setPadding(dp(8), 0, dp(6), 0)
        addView(pestanas, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(aviso, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(cuerpo, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        elegir(null)
    }

    /** Con el teclado abierto en horizontal apenas queda lugar para la caja donde se escribe. */
    fun sinPestanas(si: Boolean) { pestanas.visibility = if (si) GONE else VISIBLE }

    /** Para mover la ventana flotante desde la barra. */
    fun arrastrarCon(quien: OnTouchListener) = pestanas.setOnTouchListener(quien)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Chat.alCambiar += refrescar
        Chat.seguir(this)
        elegir(elegida)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        Chat.alCambiar -= refrescar
        Chat.dejar(this)
        soltarWeb()
    }

    private var deLaPagina = 1f

    /** La pagina oficial trae su propio fondo: se aclara entera, pero nunca tanto que no se lea. */
    fun opacar(porciento: Int) {
        deLaPagina = 0.7f + porciento * 0.003f
        web?.alpha = deLaPagina
    }

    fun pedirTeclado() {
        web?.let { if (it.hasWindowFocus() && it.onCheckIsTextEditor()) context.getSystemService(InputMethodManager::class.java).showSoftInput(it, 0) }
    }

    /** Si la caja queda elegida, el proximo toque para leer abriria el teclado. */
    fun soltarTeclado() { web?.evaluateJavascript("document.activeElement && document.activeElement.blur()", null) }

    private fun soltarWeb() {
        web?.let { cuerpo.removeView(it); it.destroy() }
        web = null
    }

    private fun elegir(plataforma: String?) {
        val canal = plataforma?.let(Chat::canal)
        elegida = plataforma.takeIf { canal != null }
        pestanas.removeAllViews()
        pestana("Todos", null, elegida == null) { elegir(null) }
        for (p in listOf(Cuentas.TWITCH, Cuentas.KICK)) if (Chat.canal(p) != null)
            pestana(if (p == Cuentas.TWITCH) "Twitch" else "Kick", logo(p), elegida == p) { elegir(p) }
        pestanas.addView(View(context), LayoutParams(0, 1, 1f))
        pestana("Canales", R.drawable.ic_edit, false) { pedirCanales() }
        alCerrar?.let { pestana("Cerrar chat", R.drawable.ic_cerrar, false, it) }
        cuerpo.removeAllViews()
        soltarWeb()
        cuerpo.addView(if (elegida == null) lista else pagina(elegida!!, canal!!).also { web = it })
        avisar()
        alElegir?.invoke()
    }

    private fun avisar() {
        aviso.text = when {
            Chat.canal(Cuentas.TWITCH) == null && Chat.canal(Cuentas.KICK) == null -> "Toca el lápiz y pon el nombre de tus canales."
            elegida != null -> ""
            Chat.problemas.isNotEmpty() -> Chat.problemas.entries.joinToString("\n") { (p, t) -> "${if (p == Cuentas.TWITCH) "Twitch" else "Kick"}: $t" }
            Chat.mensajes.isEmpty() -> "Todavía no hay mensajes."
            else -> ""
        }
        aviso.visibility = if (aviso.text.isEmpty()) GONE else VISIBLE
    }

    private fun pestana(nombre: String, icono: Int?, activa: Boolean, alTocar: () -> Unit) {
        val alto = dp(if (alCerrar != null) 48 else 40)
        val v: View = if (icono == null) TextView(context).apply {
            text = nombre
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(12), 0)
            sombra(this)
        } else ImageView(context).apply {
            setImageResource(icono)
            setPadding(alto / 4, alto / 4, alto / 4, alto / 4)
            if (icono == R.drawable.ic_edit || icono == R.drawable.ic_cerrar) setColorFilter(if (alCerrar != null) GRIS else Color.WHITE)
        }
        v.contentDescription = nombre
        v.isSelected = activa
        if (activa) v.background = android.graphics.drawable.GradientDrawable().apply { setColor(if (alCerrar != null) ELEGIDA else 0x40FFFFFF); cornerRadius = dp(12).toFloat() }
        v.setOnClickListener { alTocar() }
        pestanas.addView(v, LayoutParams(if (icono == null) LayoutParams.WRAP_CONTENT else alto, alto))
    }

    /** Un dialogo con teclado necesita una actividad: desde la burbuja se abre la pantalla del chat. */
    private fun pedirCanales() {
        val actividad = context as? Activity ?: return context.startActivity(
            Intent(context, ChatActivity::class.java).setAction(ChatActivity.CANALES).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        fun campo(nombre: String, valor: String?) = EditText(actividad).apply {
            hint = nombre
            setText(valor)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            isSingleLine = true
        }
        val twitch = campo("Canal de Twitch", Chat.canal(Cuentas.TWITCH))
        val kick = campo("Canal de Kick", Chat.canal(Cuentas.KICK))
        val campos = LinearLayout(actividad).apply { orientation = VERTICAL; setPadding(dp(24), dp(8), dp(24), 0); addView(twitch); addView(kick) }
        val d = AlertDialog.Builder(actividad).setTitle("Tus canales")
            .setMessage("El nombre que va en la dirección de tu canal. Deja vacío el que no uses.")
            .setView(campos).setNegativeButton("Cancelar", null).setPositiveButton("Guardar", null).show()
        // Se vino desde el panel solo para esto: se vuelve al juego.
        if (actividad.intent.action == ChatActivity.CANALES) d.setOnDismissListener { actividad.finish() }
        // Aparte, para que un nombre imposible no cierre el dialogo.
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val malo = listOf(twitch, kick).filter { it.text.isNotBlank() && canalDe(it.text.toString()) == null }
            malo.forEach { it.error = "Solo letras, números y guiones" }
            if (malo.isEmpty()) {
                // Vacio y no null: null volveria a tomar el nombre de la cuenta.
                Chat.ponerCanales(canalDe(twitch.text.toString()).orEmpty(), canalDe(kick.text.toString()).orEmpty())
                d.dismiss()
                elegir(null)
            }
        }
    }

    fun abrirCanales() = pedirCanales()

    /** El chat oficial. La sesion queda en las cookies de la app, igual que en un navegador. */
    @SuppressLint("SetJavaScriptEnabled")
    private fun pagina(plataforma: String, canal: String) = WebView(context).apply {
        setBackgroundColor(FONDO)
        alpha = deLaPagina
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webViewClient = object : WebViewClient() {
            /** Sin esto, si la pagina revienta Android cierra toda la app, con el vivo. */
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
                Registro.anota("se cerro el chat de $plataforma")
                if (v === web) elegir(null) else v.destroy()
                return true
            }

            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val sitio = r.url.host.orEmpty()
                if (!r.isForMainFrame || (r.url.scheme == "https" && listOf("twitch.tv", "kick.com").any { sitio == it || sitio.endsWith(".$it") })) return false
                // Un enlace del chat se abre afuera: aca esta la sesion de la persona.
                if (r.url.scheme == "https" || r.url.scheme == "http") try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.url.toString())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: ActivityNotFoundException) {
                }
                return true
            }
        }
        loadUrl(if (plataforma == Cuentas.TWITCH) "https://www.twitch.tv/popout/$canal/chat?darkpopout" else "https://kick.com/popout/$canal/chat")
    }

    private inner class Mensajes : BaseAdapter() {
        override fun getCount() = Chat.mensajes.size
        override fun getItem(i: Int) = Chat.mensajes[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun isEnabled(i: Int) = false
        override fun getView(i: Int, vieja: View?, padre: ViewGroup): View {
            val fila = vieja as? LinearLayout ?: LinearLayout(context).apply {
                setPadding(dp(12), dp(3), dp(12), dp(3))
                addView(ImageView(context), LayoutParams(dp(15), dp(15)).apply { marginEnd = dp(8); topMargin = dp(3) })
                addView(TextView(context).apply { textSize = if (alCerrar != null) 15f else 14f; setTextColor(Color.WHITE); sombra(this) }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            val m = getItem(i)
            (fila.getChildAt(0) as ImageView).apply { setImageResource(logo(m.plataforma)); contentDescription = m.plataforma }
            (fila.getChildAt(1) as TextView).text = SpannableStringBuilder(m.autor).apply {
                setSpan(ForegroundColorSpan(legible(m.color ?: Color.WHITE)), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append("  ").append(m.texto)
            }
            return fila
        }
    }

    /** Cada uno elige su color y hay azules que no se leen sobre negro. */
    private fun legible(color: Int): Int {
        val falta = 0.45f - Color.luminance(color)
        if (falta <= 0) return color
        val t = (falta * 1.3f).coerceAtMost(0.6f)
        fun c(x: Int) = (x + (255 - x) * t).toInt()
        return Color.rgb(c(Color.red(color)), c(Color.green(color)), c(Color.blue(color)))
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
}

/** Con el fondo casi transparente, el texto se lee igual sobre un juego claro. */
fun sombra(t: TextView) = t.setShadowLayer(4f, 0f, 1f, 0xE6000000.toInt())

/** El chat a pantalla completa. Conviene iniciar sesion aca, antes de salir en vivo. */
class ChatActivity : Activity() {
    companion object { const val CANALES = "canales" }

    private lateinit var vista: ChatVista

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vista = ChatVista(this) { finish() }
        window.decorView.setBackgroundColor(FONDO)
        // Desde Android 15 la app llega a los bordes: hay que dejar lugar a las barras y al teclado.
        window.decorView.setOnApplyWindowInsetsListener { _, i ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val b = i.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout() or android.view.WindowInsets.Type.ime())
                vista.setPadding(b.left, b.top, b.right, b.bottom)
            }
            i
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        setContentView(vista)
        if (intent.action == CANALES || (Chat.canal(Cuentas.TWITCH) == null && Chat.canal(Cuentas.KICK) == null)) vista.post { if (!isFinishing) vista.abrirCanales() }
    }

    override fun onStart() { super.onStart(); aLaVista = true; Flotante.actualizar(this) }
    override fun onStop() { super.onStop(); aLaVista = false; Flotante.actualizar(this) }
}

/** Con el chat a pantalla completa, la burbuja encima estorba. */
var aLaVista = false
    private set
