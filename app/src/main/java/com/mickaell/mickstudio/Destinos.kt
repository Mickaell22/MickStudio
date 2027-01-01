package com.mickaell.mickstudio

const val SERVIDOR_TWITCH = "rtmps://ingest.global-contribute.live-video.net/app"

/** Une servidor y clave. Kick muestra el servidor sin `/app`; si falta, se agrega. Null si no sirve. */
fun destino(servidor: String, clave: String): String? {
    val s = servidor.trim().trimEnd('/')
    if (clave.isBlank() || !Regex("rtmps?://[^/\\s]+(/\\S+)?").matches(s)) return null
    return (if ('/' in s.substringAfter("://")) s else "$s/app") + "/" + clave.trim()
}

/** Quita la clave de un mensaje de error antes de mostrarlo o registrarlo. */
fun ocultarClave(mensaje: String, url: String): String {
    val clave = url.substringAfterLast('/').substringBefore('?')
    return if (clave.isEmpty()) mensaje else mensaje.replace(clave, "***")
}

/** A donde se transmitio la ultima vez, para repetirlo de un toque. Sin claves: salen de [Cuentas]. */
data class Salida(val twitch: Boolean, val kick: Boolean, val prueba: Boolean, val grabar: Boolean) {
    fun destinos(cuentas: Map<String, Cuenta>): List<String> = listOfNotNull(
        cuentas[Cuentas.TWITCH]?.takeIf { twitch }?.let { destino(it.servidor, it.clave) }?.plus(if (prueba) "?bandwidthtest=true" else ""),
        cuentas[Cuentas.KICK]?.takeIf { kick }?.let { destino(it.servidor, it.clave) }
    )

    /** Dice si sale en vivo de verdad, porque no hay otra pregunta. Null si ya no queda ninguna cuenta. */
    fun nombre(cuentas: Map<String, Cuenta>): String? = listOfNotNull(
        if (twitch && Cuentas.TWITCH in cuentas) "Twitch" + (if (prueba) " (prueba)" else "") else null,
        if (kick && Cuentas.KICK in cuentas) "Kick" else null
    ).takeIf { it.isNotEmpty() }?.joinToString(" y ", "Transmitir a ")
}
