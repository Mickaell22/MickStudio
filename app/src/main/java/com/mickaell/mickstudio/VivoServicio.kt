package com.mickaell.mickstudio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.KeyguardManager
import android.app.Service
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.SurfaceTexture
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaScannerConnection
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.MixAudioSource
import com.pedro.encoder.input.sources.video.ScreenSource
import com.pedro.encoder.input.sources.video.VideoSource
import com.pedro.encoder.utils.CodecUtil
import com.pedro.library.base.recording.RecordController
import com.pedro.library.multiple.MultiStream
import com.pedro.library.multiple.MultiType
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "MickStudio"
private const val ANCHO = 1920
private const val ALTO = 1080
private const val FPS = 30
private const val BITRATE = 6_000_000 // lo habitual en Twitch
private const val BITRATE_MINIMO = 1_000_000
private const val AUDIO_BITRATE = 128_000
private const val REINTENTOS = 20
private const val ESPERA_REINTENTO_MS = 3_000L
private const val CONEXION_ESTABLE_MS = 10_000L
private const val CADA_MS = 10_000L
private const val ESPERA_RETOMAR_MS = 5 * 60_000L
private const val ESPACIO_MINIMO = 500_000_000L

/** Reemplaza a la captura mientras no la hay. Se orienta igual que ella para que la salida no gire. */
private class SinPantalla : VideoSource() {
    private var andando = false
    override fun create(width: Int, height: Int, fps: Int, rotation: Int) = true
    override fun start(surfaceTexture: SurfaceTexture) { this.surfaceTexture = surfaceTexture; andando = true }
    override fun stop() { andando = false }
    override fun release() {}
    override fun isRunning() = andando
    override fun getOrientationConfig() = OrientationConfig(
        cameraOrientation = 0, isPortrait = (rotation == 90 || rotation == 270) != (height > width), forced = OrientationForced.NONE
    )
}

/**
 * Captura la pantalla con el audio del juego y el microfono, compone la escena activa de
 * [Taller], y graba y transmite a varios destinos. Se codifica una sola vez para todo.
 */
class VivoServicio : Service() {

    companion object {
        const val DETENER = "detener"
        const val SIGUIENTE = "siguiente"
        const val RETOMAR = "retomar"

        /** Sin captura, la capa de la pantalla no se dibuja. La lee el hilo de GL. */
        @Volatile var hayPantalla = false
            private set

        /** Null cuando no se graba ni se transmite. */
        var vivo by mutableStateOf<Vivo?>(null)
            private set
    }

    /** [corte]: por que se perdio la captura, si el vivo sigue sin ella. */
    class Vivo(
        val empezo: Long, val transmite: Boolean, val graba: Boolean, val destinos: List<String>, val conectados: Int,
        val corte: String? = null,
    ) {
        fun estado(ahora: Long): String {
            val s = (ahora - empezo).coerceAtLeast(0) / 1000
            val tiempo = "  %d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
            return when {
                empezo == 0L -> "Empezando…"
                corte != null -> "Sin tu pantalla$tiempo"
                !transmite -> "Grabando$tiempo"
                conectados == 0 -> "Conectando…"
                else -> "En vivo$tiempo"
            }
        }
    }

    private class Lectura(
        val temperatura: Double, val bateria: Int, val enchufado: Boolean,
        val termico: Int, val margen: Float, val memoriaMb: Long,
    )

    private class Sesion(val minutos: Int, @Volatile var graba: Boolean, val medir: Boolean, val base: String, val mp4: File) {
        val csv = File("$base.csv")
        @Volatile var inicioMs = 0L
        @Volatile var bitrate = BITRATE
        var bitrateMinimo = BITRATE
        // Solo las toca el hilo de muestreo.
        val lecturas = mutableListOf<Lectura>()
    }

    private val principal = Handler(Looper.getMainLooper())
    private lateinit var muestreo: Handler
    private var stream: MultiStream? = null
    private var proyeccion: MediaProjection? = null
    private var sesion: Sesion? = null
    private var mezcla: MixAudioSource? = null
    private var corte: String? = null
    private var destinos = emptyList<Destino>()

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        muestreo = Handler(HandlerThread("muestreo").apply { start() }.looper)
        Sonido.alCambiar = ::aplicarSonido
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == DETENER) {
            if (sesion != null) terminar("detenida a mano") else if (vivo == null) stopSelf()
        } else if (intent?.action == SIGUIENTE) {
            if (vivo != null) Taller.activar(Taller.estudio.siguiente().activaId) else stopSelf()
        } else if (intent?.action == RETOMAR) {
            if (sesion != null) retomar(intent) else if (vivo == null) stopSelf()
        } else if (vivo == null && intent != null) {
            Sonido.silenciar(false)
            vivo = Vivo(0, !intent.getStringArrayListExtra("destinos").isNullOrEmpty(), intent.getBooleanExtra("grabar", false), emptyList(), 0)
            try {
                alFrente()
                empezar(intent)
            } catch (e: Exception) {
                Log.e(TAG, "empezar", e)
                Registro.anota("no empezo: ${e.javaClass.simpleName}")
                avisar(this, "No se pudo empezar: ${e.message}")
                cerrar()
            }
        }
        // El permiso de pantalla no se puede reutilizar: si Android mata el servicio, no revive.
        return START_NOT_STICKY
    }

    private fun alFrente() = startForeground(
        1, notificacion(),
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
            if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
    )

    private fun notificacion(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("vivo", "En vivo", NotificationManager.IMPORTANCE_LOW))
        val abrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun accion(nombre: String, accion: String) = Notification.Action.Builder(
            null, nombre,
            PendingIntent.getService(this, 0, Intent(this, VivoServicio::class.java).setAction(accion), PendingIntent.FLAG_IMMUTABLE)
        ).build()
        return Notification.Builder(this, "vivo")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("MickStudio está capturando la pantalla")
            .setContentIntent(abrir)
            .addAction(accion("Siguiente escena", SIGUIENTE))
            .addAction(accion("Detener", DETENER))
            .build()
    }

    private fun empezar(intent: Intent) {
        val privada = getExternalFilesDir(null) ?: error("no hay almacenamiento")
        // Android 10 no deja escribir con ruta en la carpeta publica; ahi queda en la de la app.
        val publica = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "MickStudio")
        val carpeta = if (Build.VERSION.SDK_INT >= 30 && (publica.isDirectory || publica.mkdirs())) publica else privada
        val nombre = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val p = Sesion(
            intent.getIntExtra("minutos", 0), intent.getBooleanExtra("grabar", false),
            intent.getBooleanExtra("medir", false), File(privada, nombre).path, File(carpeta, "$nombre.mp4")
        )
        if (p.graba) {
            val necesarios = ESPACIO_MINIMO + (BITRATE + AUDIO_BITRATE) / 8L * 60 * p.minutos * 12 / 10
            if (carpeta.usableSpace < necesarios) error("hacen falta ${necesarios / 1_000_000} MB libres")
        }

        val pantalla = captura(intent)
        proyeccion = pantalla
        destinos = intent.getStringArrayListExtra("destinos").orEmpty().mapIndexed(::Destino)

        // MultiStream exige al menos un destino aunque solo se grabe; sin conectar no hace nada.
        val avisos = destinos.ifEmpty { listOf(Destino(0, "")) }
        val s = MultiStream(
            this, avisos.toTypedArray<ConnectChecker>(), null, null, null,
            ScreenSource(this, pantalla, alCortarse(pantalla)), MixAudioSource(pantalla).also { mezcla = it }
        )
        stream = s
        aplicarSonido()
        hayPantalla = true
        Registro.anota("empieza: ${destinos.size} destinos, graba=${p.graba}, flotante=${Flotante.querido}, permiso=${Settings.canDrawOverlays(this)}")
        // Por hardware o nada: caer a software en silencio invalidaria la medicion.
        val emulador = BuildConfig.DEBUG && Build.HARDWARE == "ranchu"
        s.forceCodecType(if (emulador) CodecUtil.CodecType.FIRST_COMPATIBLE_FOUND else CodecUtil.CodecType.HARDWARE, CodecUtil.CodecType.FIRST_COMPATIBLE_FOUND)
        if (!s.prepareVideo(ANCHO, ALTO, BITRATE, FPS) || !s.prepareAudio(48_000, true, AUDIO_BITRATE)) {
            error("el teléfono no acepta ${ANCHO}x$ALTO a $FPS fps por hardware")
        }
        s.getGlInterface().apply {
            // Una pantalla quieta no entrega cuadros, y las plataformas cortan un vivo sin video.
            // Al doble: RootEncoder suma lo que tarda en dibujar a cada espera y a FPS daba 27.
            // El limitador de fps descarta lo que sobra.
            setForceRender(true, FPS * 2)
            setFilter(EscenaRender())
        }

        if (p.medir) p.csv.writeText("segundo,temp_bateria_c,estado_termico,margen_termico,bateria_pct,enchufado,memoria_mb,bitrate_pedido,destinos\n")
        sesion = p
        if (p.graba) s.startRecord(p.mp4.path, listener = object : RecordController.Listener {
            override fun onStatusChange(status: RecordController.Status) {
                if (status == RecordController.Status.RECORDING) arranco(p)
            }
            override fun onError(e: Exception?) = fallo("escritura: $e")
        })
        destinos.forEach { it.conectar(s) }
        if (destinos.isNotEmpty()) Chat.seguir(this)
        if (!p.graba) arranco(p)
        principal.postDelayed(cadaSegundo, 1000)
        // Si el codificador nunca entrega un cuadro, no quedarse "grabando" para siempre.
        principal.postDelayed({ if (sesion === p && p.inicioMs == 0L) fallo("el codificador no entregó video") }, CADA_MS)
    }

    private fun captura(intent: Intent): MediaProjection {
        @Suppress("DEPRECATION")
        val permiso = intent.getParcelableExtra<Intent>("permiso") ?: error("falta el permiso de pantalla")
        return getSystemService(MediaProjectionManager::class.java)
            .getMediaProjection(android.app.Activity.RESULT_OK, permiso) ?: error("Android negó la captura")
    }

    private fun alCortarse(cual: MediaProjection) = object : MediaProjection.Callback() {
        override fun onStop() {
            principal.post { if (sesion != null && proyeccion === cual) seCorto() }
        }
    }

    /**
     * Android corta la captura al bloquear la pantalla (desde Android 16), si otra app empieza a
     * capturar o si se toca "dejar de compartir". El vivo sigue con el resto de la escena y en
     * silencio, por si la persona no se entero, hasta que vuelva a dar permiso.
     */
    private fun seCorto() {
        val p = sesion ?: return
        val bloqueada = !getSystemService(PowerManager::class.java).isInteractive ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val motivo = if (bloqueada) "se bloqueó la pantalla" else "otra app empezó a capturar o se dejó de compartir la pantalla"
        Registro.anota("captura cortada a los ${(SystemClock.elapsedRealtime() - p.inicioMs) / 1000} s: $motivo")
        if (destinos.none { !it.abandonado }) return terminar("cortada, $motivo")
        proyeccion = null
        mezcla = null
        hayPantalla = false
        corte = motivo
        try {
            stream!!.changeVideoSource(SinPantalla())
            stream!!.changeAudioSource(MicrophoneSource().apply { mute() })
        } catch (e: Exception) {
            Log.e(TAG, "seguir sin pantalla", e)
            return terminar("cortada, $motivo")
        }
        publicarEstado()
        avisarCorte(motivo)
        principal.postDelayed(rendirse, ESPERA_RETOMAR_MS)
    }

    private val rendirse = Runnable { corte?.let { terminar("cortada, $it") } }

    private fun retomar(intent: Intent) {
        if (corte == null) return
        try {
            alFrente()
            val pantalla = captura(intent)
            proyeccion = pantalla
            stream!!.changeVideoSource(ScreenSource(this, pantalla, alCortarse(pantalla)))
            stream!!.changeAudioSource(MixAudioSource(pantalla).also { mezcla = it })
            aplicarSonido()
            hayPantalla = true
            corte = null
            principal.removeCallbacks(rendirse)
            getSystemService(NotificationManager::class.java).cancel(2)
            Registro.anota("captura retomada")
            publicarEstado()
        } catch (e: Exception) {
            Log.e(TAG, "retomar", e)
            Registro.anota("no se pudo retomar: ${e.javaClass.simpleName}")
            val fallida = proyeccion
            proyeccion = null
            runCatching { fallida?.stop() }
            avisar(this, "No se pudo volver a capturar. Inténtalo otra vez.")
        }
    }

    private fun avisarCorte(motivo: String) {
        val avisos = getSystemService(NotificationManager::class.java)
        avisos.createNotificationChannel(NotificationChannel("cortes", "Captura cortada", NotificationManager.IMPORTANCE_HIGH))
        avisos.notify(
            2, Notification.Builder(this, "cortes")
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("El vivo sigue, pero sin tu pantalla")
                .setContentText("Toca para volver a capturar: $motivo.")
                .setContentIntent(PendingIntent.getActivity(this, 1, CapturaActivity.intent(this, RETOMAR), PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true).build()
        )
    }

    /** Solo el microfono: `mute()` de la mezcla calla tambien el juego. */
    private fun aplicarSonido() {
        val m = mezcla ?: return
        m.microphoneVolume = if (Sonido.silenciado) 0f else Sonido.microfono
        m.internalVolume = Sonido.juego
    }

    private fun arranco(p: Sesion) {
        if (p.inicioMs != 0L) return
        p.inicioMs = SystemClock.elapsedRealtime()
        muestreo.post { muestrear(p) }
    }

    /** Un destino RTMP. Todo se toca en el hilo principal salvo lo marcado como volatil. */
    private inner class Destino(val indice: Int, private val url: String) : ConnectChecker {
        @Volatile var conectado = false
        @Volatile var subidaBps = 0L
        @Volatile var enviados = 0L
        @Volatile var descartados = 0L
        @Volatile var conexiones = 0
        @Volatile var abandonado = false
        @Volatile var fallo = false
        val nombre = when {
            "bandwidthtest" in url -> "Twitch (prueba)"
            url.startsWith("rtmps://ingest.global-contribute") -> "Twitch"
            else -> "Destino ${indice + 1}"
        }
        val red get() = stream!!.getStreamClient(MultiType.RTMP, indice)

        fun conectar(s: MultiStream) {
            red.setReTries(REINTENTOS)
            s.startStream(MultiType.RTMP, indice, url)
        }

        /** Los contadores de RootEncoder vuelven a cero al reconectar; aca se acumulan. */
        fun contar() {
            enviados += red.getSentVideoFrames()
            descartados += red.getDroppedVideoFrames()
            red.resetSentVideoFrames()
            red.resetDroppedVideoFrames()
        }

        fun linea() = "$nombre: " + when {
            abandonado -> "sin conexión, revisa la clave o la red"
            conectado -> "%.1f Mbps".format(subidaBps / 1e6) + if (descartados > 0) ", $descartados cuadros perdidos" else ""
            // Una clave mala se ve igual que un corte: la plataforma cuelga sin decir por que.
            fallo -> if (conexiones == 0) "no conecta, revisa la clave o la red" else "reconectando"
            else -> "conectando"
        }

        fun resumen() = "$nombre: $conexiones conexiones, $enviados cuadros enviados, $descartados descartados por la red"

        override fun onConnectionSuccess() {
            principal.post {
                conectado = true
                conexiones++
                // RootEncoder no repone los reintentos al reconectar: se agotarian en un vivo largo.
                // Se espera a que dure: con una clave mala el servidor acepta y corta, y seria eterno.
                val esta = conexiones
                principal.postDelayed({ if (sesion != null && conectado && conexiones == esta) red.setReTries(REINTENTOS) }, CONEXION_ESTABLE_MS)
                Registro.anota("$nombre conectado, vez $conexiones")
            }
        }

        override fun onConnectionFailed(reason: String) {
            principal.post {
                if (sesion == null) return@post
                conectado = false
                fallo = true
                subidaBps = 0
                // La URL lleva la clave: nunca va a pantalla ni a logs.
                Registro.anota("$nombre sin conexion: ${ocultarClave(reason, url)}")
                // Los otros destinos y la grabacion siguen aunque este se caiga del todo.
                if (!red.reTry(ESPERA_REINTENTO_MS, reason)) {
                    abandonado = true
                    stream!!.stopStream(MultiType.RTMP, indice)
                }
            }
        }

        override fun onNewBitrate(bitrate: Long) { if (conectado) subidaBps = bitrate }
        override fun onConnectionStarted(url: String) {}
        override fun onDisconnect() {}
        override fun onAuthError() {}
        override fun onAuthSuccess() {}
    }

    private val cadaSegundo = object : Runnable {
        override fun run() {
            val p = sesion ?: return
            val s = stream ?: return
            val conectados = destinos.filter { it.conectado }
            conectados.forEach { it.contar() }
            // Hay un solo codificador: el destino mas lento decide la calidad de todos.
            if (conectados.isNotEmpty()) {
                val nuevo = siguienteBitrate(p.bitrate, conectados.any { it.red.hasCongestion(10f) }, BITRATE_MINIMO, BITRATE)
                if (nuevo != p.bitrate) {
                    p.bitrate = nuevo
                    p.bitrateMinimo = minOf(p.bitrateMinimo, nuevo)
                    s.setVideoBitrateOnFly(nuevo)
                }
            }
            publicarEstado()
            principal.postDelayed(this, 1000)
        }
    }

    private fun publicarEstado() {
        val p = sesion ?: return
        vivo = Vivo(p.inicioMs, destinos.isNotEmpty(), p.graba, destinos.map { it.linea() }, destinos.count { it.conectado }, corte)
        Flotante.actualizar(this)
    }

    private fun leer(): Lectura {
        val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))!!
        val energia = getSystemService(PowerManager::class.java)
        return Lectura(
            temperatura = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0,
            bateria = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / b.getIntExtra(BatteryManager.EXTRA_SCALE, 100),
            enchufado = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
            termico = energia.currentThermalStatus,
            // 1.0 = el sistema empieza a frenar. NaN si el telefono no lo informa.
            margen = if (Build.VERSION.SDK_INT >= 30) energia.getThermalHeadroom(0) else Float.NaN,
            memoriaMb = Debug.getPss() / 1024,
        )
    }

    private fun muestrear(p: Sesion) {
        if (sesion !== p) return
        val l = leer()
        p.lecturas += l
        val pasaron = SystemClock.elapsedRealtime() - p.inicioMs
        val s = pasaron / 1000
        val redes = destinos.joinToString(";") { "${if (it.conectado) 1 else 0}/${it.subidaBps}/${it.enviados}/${it.descartados}" }
        if (p.medir) p.csv.appendText("$s,${l.temperatura},${l.termico},${l.margen},${l.bateria},${if (l.enchufado) 1 else 0},${l.memoriaMb},${p.bitrate},$redes\n")
        // 0 minutos = hasta que se detenga a mano.
        val falta = if (p.minutos == 0) Long.MAX_VALUE else p.minutos * 60_000L - pasaron
        when {
            l.termico >= PowerManager.THERMAL_STATUS_CRITICAL -> fallo("el teléfono se calentó demasiado")
            p.graba && p.mp4.parentFile!!.usableSpace < ESPACIO_MINIMO / 2 -> principal.post { sinEspacio(p) }
            falta <= 0 -> principal.post { if (sesion === p) terminar("completa") }
            else -> muestreo.postDelayed({ muestrear(p) }, minOf(CADA_MS, falta))
        }
    }

    /** Sin lugar se cierra la grabacion antes de que se rompa. Si hay un vivo, el vivo sigue. */
    private fun sinEspacio(p: Sesion) {
        if (sesion !== p) return
        if (destinos.none { !it.abandonado }) return terminar("cortada, no queda espacio libre")
        stream!!.stopRecord()
        p.graba = false
        publicar(p)
        avisar(this, "Se llenó el teléfono: la grabación se cerró y el vivo sigue.")
        muestreo.postDelayed({ muestrear(p) }, CADA_MS)
    }

    private fun publicar(p: Sesion) = MediaScannerConnection.scanFile(this, arrayOf(p.mp4.path), arrayOf("video/mp4"), null)

    private fun fallo(motivo: String) {
        Log.e(TAG, motivo)
        principal.post { terminar("cortada, $motivo") }
    }

    private fun terminar(motivo: String) {
        val p = sesion ?: return
        destinos.filter { it.conectado }.forEach { it.contar() }
        sesion = null
        Registro.anota("termina a los ${(SystemClock.elapsedRealtime() - p.inicioMs) / 1000} s: $motivo, termico max ${p.lecturas.maxOfOrNull { it.termico }}" +
            destinos.joinToString("") { "; ${it.resumen()}" })
        if (p.graba) stream!!.stopRecord()
        destinos.forEach { stream!!.stopStream(MultiType.RTMP, it.indice) }
        stream!!.release()
        proyeccion?.stop()
        if (p.graba) publicar(p)
        val aviso = when {
            motivo.startsWith("cortada") -> "Se detuvo: ${motivo.removePrefix("cortada, ")}." + if (p.graba) " Lo grabado hasta ahí quedó guardado." else ""
            p.graba -> "Grabación guardada en ${p.mp4.parentFile?.parentFile?.name}/${p.mp4.parentFile?.name}."
            else -> "Transmisión terminada."
        }
        muestreo.post {
            if (p.medir) {
                val resumen = try {
                    resumir(p, motivo)
                } catch (e: Exception) {
                    Log.e(TAG, "resumir", e)
                    "Prueba $motivo, pero el MP4 no se puede leer: ${e.message}"
                }
                File("${p.base}.txt").writeText(resumen + "\n")
                Log.i(TAG, resumen)
            }
            principal.post {
                avisar(this, aviso)
                // Un corte tiene que verse aunque nadie mirara el aviso sobre el juego.
                if (motivo.startsWith("cortada")) Taller.mensaje = aviso
                cerrar()
            }
        }
    }

    private fun cerrar() {
        principal.removeCallbacks(cadaSegundo)
        sesion = null
        runCatching { stream?.release() }
        stream = null
        runCatching { proyeccion?.stop() }
        proyeccion = null
        mezcla = null
        corte = null
        hayPantalla = false
        principal.removeCallbacks(rendirse)
        getSystemService(NotificationManager::class.java).cancel(2)
        vivo = null
        Chat.dejar(this)
        Flotante.actualizar(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** El archivo manda: lo que no llego al MP4 se perdio, sin importar en que etapa. */
    private fun resumir(p: Sesion, motivo: String): String {
        val archivo = ContadorCuadros(FPS)
        if (p.graba) {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(p.mp4.path)
                val pista = (0 until extractor.trackCount).first {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/")
                }
                extractor.selectTrack(pista)
                val marcas = ArrayList<Long>()
                while (extractor.sampleTime >= 0) {
                    marcas += extractor.sampleTime
                    extractor.advance()
                }
                marcas.sort()
                marcas.forEach(archivo::nuevo)
            } finally {
                extractor.release()
            }
        }
        p.lecturas += leer()
        val l = p.lecturas
        return """
            Prueba $motivo
            Equipo: ${Build.MODEL}, Android ${Build.VERSION.RELEASE}
            Video: ${ANCHO}x$ALTO, $FPS fps, ${BITRATE / 1_000_000} Mbps, ${p.mp4.length() / 1_000_000} MB
            Duracion: %.1f s de %d s
            Archivo: %d cuadros, %d perdidos (%.3f%%), %.2f fps reales, peor hueco %.0f ms
            Temperatura de bateria: %.1f C al empezar, %.1f C maxima, %.1f C al final
            Estado termico maximo: %d de 6
            Bateria: %d%% a %d%%%s
            Memoria: %d MB al empezar, %d MB maxima
            Bitrate minimo pedido: ${p.bitrateMinimo / 1000} kbps
        """.trimIndent().format(
            archivo.duracionS, p.minutos * 60,
            archivo.cuadros, archivo.perdidos, archivo.porcentajePerdido, archivo.fpsReal, archivo.peorHuecoMs,
            l.first().temperatura, l.maxOf { it.temperatura }, l.last().temperatura,
            l.maxOf { it.termico },
            l.first().bateria, l.last().bateria, if (l.any { it.enchufado }) " (estuvo ENCHUFADO)" else "",
            l.first().memoriaMb, l.maxOf { it.memoriaMb },
        ) + destinos.joinToString("") { "\n" + it.resumen() }
    }

    override fun onDestroy() {
        Sonido.alCambiar = null
        muestreo.looper.quitSafely()
        super.onDestroy()
    }
}
