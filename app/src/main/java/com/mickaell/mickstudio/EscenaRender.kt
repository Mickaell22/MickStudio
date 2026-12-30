package com.mickaell.mickstudio

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.SystemClock
import com.pedro.encoder.input.gl.render.RenderHandler
import com.pedro.encoder.input.gl.render.filters.BaseFilterRender
import com.pedro.encoder.utils.gl.GlUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

private const val FUNDIDO_MS = 300f

private const val VERTICES = """
attribute vec2 aPos; attribute vec2 aUv; varying vec2 vUv;
void main() { gl_Position = vec4(aPos, 0.0, 1.0); vUv = aUv; }
"""

// Los colores vienen premultiplicados. uSolida: la captura no trae una transparencia fiable.
private const val FRAGMENTOS = """
precision mediump float;
uniform sampler2D uTex; uniform float uOpacidad; uniform float uSolida; varying vec2 vUv;
void main() { vec4 c = texture2D(uTex, vUv); c.a = max(c.a, uSolida); gl_FragColor = c * uOpacidad; }
"""

/**
 * Dibuja la escena entera en una sola pasada, con la captura de pantalla como una capa mas.
 * Los filtros de RootEncoder redibujan los 1920x1080 por cada capa y dejan la captura
 * siempre al fondo.
 *
 * Corre en el hilo de GL y no crea objetos por cuadro: los prepara al cambiar la escena.
 */
class EscenaRender : BaseFilterRender() {

    private class Preparada(val escena: Escena) {
        val capas = escena.capas.filter { it.visible && it.opacidad > 0f }.toTypedArray()
        val dibujos = Array(capas.size) { capas[it].dibujo }
        val texturas = IntArray(capas.size)
        val vertices: FloatBuffer = buffer(capas.size * 16)

        init {
            for (c in capas) {
                val e = c.esquinas()
                // La captura llega con el origen abajo; las imagenes, arriba.
                val arriba = if (c.tipo == Tipo.PANTALLA) 1f else 0f
                for (i in 0..3) {
                    vertices.put(e[i * 2] / LIENZO_ANCHO * 2 - 1).put(1 - e[i * 2 + 1] / LIENZO_ALTO * 2)
                    vertices.put(if (i % 2 == 0) 0f else 1f).put(if (i < 2) arriba else 1 - arriba)
                }
            }
        }
    }

    private var programa = 0
    private var aPos = 0
    private var aUv = 0
    private var uOpacidad = 0
    private var uSolida = 0
    private var uTex = 0
    private val texturas = HashMap<String, Int>()
    private val aparte = RenderHandler()
    private val completo = buffer(16).put(floatArrayOf(-1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f, -1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f))
    private var actual: Preparada? = null
    private var anterior: Preparada? = null
    private var cambioMs = 0L

    override fun initGlFilter(context: Context) {
        programa = GlUtil.createProgram(VERTICES, FRAGMENTOS)
        aPos = GLES20.glGetAttribLocation(programa, "aPos")
        aUv = GLES20.glGetAttribLocation(programa, "aUv")
        uOpacidad = GLES20.glGetUniformLocation(programa, "uOpacidad")
        uSolida = GLES20.glGetUniformLocation(programa, "uSolida")
        uTex = GLES20.glGetUniformLocation(programa, "uTex")
        initFBO(width, height, aparte.fboId, aparte.rboId, aparte.texId)
    }

    override fun draw() {
        val escena = Taller.enEscena
        val previa = actual
        if (previa?.escena !== escena) {
            if (previa != null && previa.escena.id != escena.id) {
                anterior = previa
                cambioMs = SystemClock.elapsedRealtime()
            }
            actual = Preparada(escena)
            soltarTexturas()
        }
        val vieja = anterior
        val avance = if (vieja == null) 1f else (SystemClock.elapsedRealtime() - cambioMs) / FUNDIDO_MS

        GLES20.glUseProgram(programa)
        GLES20.glViewport(0, 0, width, height)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform1i(uTex, 0)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glEnableVertexAttribArray(aUv)
        if (vieja != null && avance < 1f) {
            // La nueva se compone aparte y entra entera: fundir capa por capa oscurece el medio.
            componer(actual!!, aparte.fboId[0])
            componer(vieja, renderHandler.fboId[0])
            cuadro(completo, 0, aparte.texId[0], avance, true)
        } else {
            anterior = null
            componer(actual!!, renderHandler.fboId[0])
        }
        disableResources()
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    private fun componer(p: Preparada, destino: Int) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, destino)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        for (i in p.capas.indices) {
            val pantalla = p.capas[i].tipo == Tipo.PANTALLA
            if (pantalla && !VivoServicio.hayPantalla) continue
            if (!pantalla && p.texturas[i] == 0) p.texturas[i] = textura(p.dibujos[i])
            val tex = if (pantalla) previousTexId else p.texturas[i]
            // 0 = la imagen todavia esta cargando: se saltea sin frenar el video.
            if (tex != 0) cuadro(p.vertices, i, tex, p.capas[i].opacidad, pantalla)
        }
    }

    private fun cuadro(vertices: FloatBuffer, indice: Int, tex: Int, opacidad: Float, solida: Boolean) {
        vertices.position(indice * 16)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, vertices)
        vertices.position(indice * 16 + 2)
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 16, vertices)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glUniform1f(uOpacidad, opacidad)
        GLES20.glUniform1f(uSolida, if (solida) 1f else 0f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun textura(dibujo: String): Int = texturas[dibujo] ?: Imagenes.de(dibujo)?.let { mapa ->
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, mapa, 0)
        texturas[dibujo] = id[0]
        id[0]
    } ?: 0

    /** Libera lo que no usa ni la escena que entra ni la que sale. */
    private fun soltarTexturas() {
        val sigue = texturas.entries.iterator()
        while (sigue.hasNext()) {
            val (dibujo, id) = sigue.next()
            if (actual?.dibujos?.contains(dibujo) == true || anterior?.dibujos?.contains(dibujo) == true) continue
            GLES20.glDeleteTextures(1, intArrayOf(id), 0)
            sigue.remove()
        }
    }

    override fun drawFilter() = Unit // todo pasa en draw()

    override fun disableResources() {
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aUv)
    }

    override fun release() {
        GLES20.glDeleteProgram(programa)
        for (id in texturas.values) GLES20.glDeleteTextures(1, intArrayOf(id), 0)
        texturas.clear()
        releaseFBO(aparte.fboId, aparte.rboId, aparte.texId)
        actual = null
        anterior = null
    }
}

private fun buffer(floats: Int): FloatBuffer =
    ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
