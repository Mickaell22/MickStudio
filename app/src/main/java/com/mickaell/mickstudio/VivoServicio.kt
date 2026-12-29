package com.mickaell.mickstudio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.gl.render.filters.`object`.ImageFilterRender
import com.pedro.encoder.input.sources.audio.MixAudioSource
import com.pedro.encoder.input.sources.video.ScreenSource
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
private const val CADA_MS = 10_000L

/**
 * Captura la pantalla con el audio del juego y el microfono, pone una imagen encima, graba
 * y transmite a varios destinos. Se codifica una sola vez para todo.
 */
class VivoServicio : Service() {

    companion object {
        const val DETENER = "detener"
        @Volatile var estado = "Listo. Para medir temperatura, desenchufa el telefono: cargar tambien calienta."
        @Volatile var activo = false
            private set
    }

    private class Lectura(
        val temperatura: Double, val bateria: Int, val enchufado: Boolean,
        val termico: Int, val margen: Float, val memoriaMb: Long,
    )

    private class Prueba(val minutos: Int, val base: String) {
        val mp4 = File("$base.mp4")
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
    private var prueba: Prueba? = null
    private var destinos = emptyList<Destino>()

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        muestreo = Handler(HandlerThread("muestreo").apply { start() }.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == DETENER) {
            if (prueba != null) terminar("detenida a mano") else if (!activo) stopSelf()
        } else if (!activo && intent != null) {
            activo = true
            estado = "Empezando..."
            try {
                startForeground(
                    1, notificacion(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                        if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
                )
                empezar(intent)
            } catch (e: Exception) {
                Log.e(TAG, "empezar", e)
                estado = "No se pudo empezar: ${e.message}"
                cerrar()
            }
        }
        // El permiso de pantalla no se puede reutilizar: si Android mata el servicio, no revive.
        return START_NOT_STICKY
    }

    private fun notificacion(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("vivo", "En vivo", NotificationManager.IMPORTANCE_LOW))
        val abrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val detener = PendingIntent.getService(
            this, 0, Intent(this, VivoServicio::class.java).setAction(DETENER), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, "vivo")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("MickStudio esta capturando la pantalla")
            .setContentIntent(abrir)
            .addAction(Notification.Action.Builder(null, "Detener", detener).build())
            .build()
    }

    private fun empezar(intent: Intent) {
        val carpeta = getExternalFilesDir(null) ?: error("no hay almacenamiento")
        val p = Prueba(
            intent.getIntExtra("minutos", 30),
            File(carpeta, SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())).path
        )
        val necesarios = (BITRATE + AUDIO_BITRATE) / 8L * 60 * p.minutos * 12 / 10
        if (carpeta.usableSpace < necesarios) error("hacen falta ${necesarios / 1_000_000} MB libres")

        @Suppress("DEPRECATION")
        val permiso = intent.getParcelableExtra<Intent>("permiso") ?: error("falta el permiso de pantalla")
        val pantalla = getSystemService(MediaProjectionManager::class.java)
            .getMediaProjection(android.app.Activity.RESULT_OK, permiso) ?: error("Android nego la captura")
        proyeccion = pantalla
        destinos = intent.getStringArrayListExtra("destinos").orEmpty().mapIndexed(::Destino)

        val alCortarse = object : MediaProjection.Callback() {
            override fun onStop() = fallo("Android corto la captura de pantalla")
        }
        // MultiStream exige al menos un destino aunque solo se grabe; sin conectar no hace nada.
        val avisos = destinos.ifEmpty { listOf(Destino(0, "")) }
        val s = MultiStream(
            this, avisos.toTypedArray<ConnectChecker>(), null, null, null,
            ScreenSource(this, pantalla, alCortarse), MixAudioSource(pantalla)
        )
        stream = s
        // Por hardware o nada: caer a software en silencio invalidaria la medicion.
        s.forceCodecType(CodecUtil.CodecType.HARDWARE, CodecUtil.CodecType.FIRST_COMPATIBLE_FOUND)
        if (!s.prepareVideo(ANCHO, ALTO, BITRATE, FPS) || !s.prepareAudio(48_000, true, AUDIO_BITRATE)) {
            error("el telefono no acepta ${ANCHO}x$ALTO a $FPS fps por hardware")
        }
        s.getGlInterface().apply {
            // Una pantalla quieta no entrega cuadros, y las plataformas cortan un vivo sin video.
            // Al doble: RootEncoder suma lo que tarda en dibujar a cada espera y a FPS daba 27.
            // El limitador de fps descarta lo que sobra.
            setForceRender(true, FPS * 2)
            setFilter(ImageFilterRender().apply {
                setImage(imagen())
                setScale(10f, 10f * ANCHO / ALTO)
                setPosition(88f, 3f)
            })
        }

        p.csv.writeText("segundo,temp_bateria_c,estado_termico,margen_termico,bateria_pct,enchufado,memoria_mb,bitrate_pedido,destinos\n")
        prueba = p
        s.startRecord(p.mp4.path, listener = object : RecordController.Listener {
            override fun onStatusChange(status: RecordController.Status) {
                if (status == RecordController.Status.RECORDING) {
                    p.inicioMs = SystemClock.elapsedRealtime()
                    muestreo.post { muestrear(p) }
                }
            }
            override fun onError(e: Exception?) = fallo("escritura: $e")
        })
        destinos.forEach { it.conectar(s) }
        principal.postDelayed(cadaSegundo, 1000)
        // Si el codificador nunca entrega un cuadro, no quedarse "grabando" para siempre.
        principal.postDelayed({ if (prueba === p && p.inicioMs == 0L) fallo("el codificador no entrego video") }, CADA_MS)
    }

    private fun imagen(): Bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also {
        val lienzo = Canvas(it)
        val pincel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC1E88E5.toInt() }
        lienzo.drawCircle(256f, 256f, 250f, pincel)
        pincel.color = Color.WHITE
        pincel.textSize = 220f
        pincel.textAlign = Paint.Align.CENTER
        lienzo.drawText("MS", 256f, 335f, pincel)
    }

    /** Un destino RTMP. Todo se toca en el hilo principal salvo lo marcado como volatil. */
    private inner class Destino(val indice: Int, private val url: String) : ConnectChecker {
        @Volatile var conectado = false
        @Volatile var subidaBps = 0L
        @Volatile var enviados = 0L
        @Volatile var descartados = 0L
        @Volatile var conexiones = 0
        @Volatile var abandonado = false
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
            abandonado -> "SIN CONEXION, se agotaron los reintentos"
            conectado -> "en vivo, %.1f Mbps, %d descartados".format(subidaBps / 1e6, descartados)
            else -> "conectando"
        }

        fun resumen() = "$nombre: $conexiones conexiones, $enviados cuadros enviados, $descartados descartados por la red"

        override fun onConnectionSuccess() {
            principal.post {
                conectado = true
                conexiones++
                // RootEncoder no repone los reintentos al reconectar: se agotarian en un vivo largo.
                if (prueba != null) red.setReTries(REINTENTOS)
                Log.i(TAG, "$nombre conectado, vez $conexiones")
            }
        }

        override fun onConnectionFailed(reason: String) {
            principal.post {
                if (prueba == null) return@post
                conectado = false
                subidaBps = 0
                // La URL lleva la clave: nunca va a pantalla ni a logs.
                Log.w(TAG, "$nombre sin conexion: ${ocultarClave(reason, url)}")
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
            val p = prueba ?: return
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
            principal.postDelayed(this, 1000)
        }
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

    private fun muestrear(p: Prueba) {
        if (prueba !== p) return
        val l = leer()
        p.lecturas += l
        val pasaron = SystemClock.elapsedRealtime() - p.inicioMs
        val s = pasaron / 1000
        val redes = destinos.joinToString(";") { "${if (it.conectado) 1 else 0}/${it.subidaBps}/${it.enviados}/${it.descartados}" }
        p.csv.appendText("$s,${l.temperatura},${l.termico},${l.margen},${l.bateria},${if (l.enchufado) 1 else 0},${l.memoriaMb},${p.bitrate},$redes\n")
        estado = buildString {
            append("%d:%02d de %d min\nBateria: %.1f C, %d%%\nEstado termico: %d de 6".format(s / 60, s % 60, p.minutos, l.temperatura, l.bateria, l.termico))
            if (l.enchufado) append("\nENCHUFADO: la temperatura no vale")
            destinos.forEach { append("\n").append(it.linea()) }
        }
        val falta = p.minutos * 60_000L - pasaron
        when {
            l.termico >= PowerManager.THERMAL_STATUS_CRITICAL -> fallo("calor critico")
            falta <= 0 -> principal.post { if (prueba === p) terminar("completa") }
            else -> muestreo.postDelayed({ muestrear(p) }, minOf(CADA_MS, falta))
        }
    }

    private fun fallo(motivo: String) {
        Log.e(TAG, motivo)
        principal.post { terminar("cortada, $motivo") }
    }

    private fun terminar(motivo: String) {
        val p = prueba ?: return
        destinos.filter { it.conectado }.forEach { it.contar() }
        prueba = null
        estado = "Analizando el archivo..."
        stream!!.stopRecord()
        destinos.forEach { stream!!.stopStream(MultiType.RTMP, it.indice) }
        stream!!.release()
        proyeccion?.stop()
        muestreo.post {
            val resumen = try {
                resumir(p, motivo)
            } catch (e: Exception) {
                Log.e(TAG, "resumir", e)
                "Prueba $motivo, pero el MP4 no se puede leer: ${e.message}"
            }
            File("${p.base}.txt").writeText(resumen + "\n")
            Log.i(TAG, resumen)
            estado = resumen
            principal.post { cerrar() }
        }
    }

    private fun cerrar() {
        principal.removeCallbacks(cadaSegundo)
        prueba = null
        runCatching { stream?.release() }
        stream = null
        runCatching { proyeccion?.stop() }
        proyeccion = null
        activo = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** El archivo manda: lo que no llego al MP4 se perdio, sin importar en que etapa. */
    private fun resumir(p: Prueba, motivo: String): String {
        val archivo = ContadorCuadros(FPS)
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(p.mp4.path)
            val pista = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/")
            }
            extractor.selectTrack(pista)
            val marcas = ArrayList<Long>(p.minutos * 60 * FPS)
            while (extractor.sampleTime >= 0) {
                marcas += extractor.sampleTime
                extractor.advance()
            }
            marcas.sort()
            marcas.forEach(archivo::nuevo)
        } finally {
            extractor.release()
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
        muestreo.looper.quitSafely()
        super.onDestroy()
    }
}
