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
