package com.mickaell.mickstudio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt

private val PALETA = listOf(
    "Blanco" to 0xFFFFFFFF, "Negro" to 0xFF000000, "Rojo" to 0xFFE53935, "Naranja" to 0xFFFB8C00, "Amarillo" to 0xFFFFD600,
    "Verde" to 0xFF2EAF63, "Celeste" to 0xFF29B6F6, "Azul" to 0xFF1E40AF, "Rosa" to 0xFFEC407A, "Verde oscuro" to 0xFF14201C,
).map { it.first to it.second.toInt() }

@Composable
private fun Dialogo(
    titulo: String, confirmar: String, puede: Boolean = true, alCerrar: () -> Unit, alConfirmar: () -> Unit,
    contenido: @Composable () -> Unit,
) = AlertDialog(
    onDismissRequest = alCerrar,
    // Sin esto el teclado tapa los botones en vez de encoger el dialogo.
    modifier = Modifier.safeDrawingPadding().padding(vertical = 8.dp),
    properties = DialogProperties(decorFitsSystemWindows = false),
    title = { Text(titulo) },
    text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) { contenido() } },
    confirmButton = { TextButton(alConfirmar, enabled = puede) { Text(confirmar) } },
    dismissButton = { TextButton(alCerrar) { Text("Cancelar") } },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Colores(elegido: Int, alElegir: (Int) -> Unit) = FlowRow {
    PALETA.forEach { (nombre, color) ->
        val activo = color == elegido
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .selectable(activo, role = Role.RadioButton) { alElegir(color) }
                .semantics { contentDescription = nombre },
            Alignment.Center
        ) {
            val borde = if (activo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
            Box(Modifier.size(if (activo) 40.dp else 32.dp).border(if (activo) 3.dp else 1.dp, borde, CircleShape).padding(if (activo) 6.dp else 0.dp).background(Color(color), CircleShape))
        }
    }
}

@Composable
private fun Interruptor(texto: String, valor: Boolean, alCambiar: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(valor, role = Role.Switch, onValueChange = alCambiar),
    Arrangement.SpaceBetween, Alignment.CenterVertically
) {
    Text(texto, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    Spacer(Modifier.size(12.dp))
    Switch(valor, null)
}

@Composable
fun DialogoTexto(capa: Capa?, alCerrar: () -> Unit) {
    var texto by remember { mutableStateOf(capa?.contenido ?: "") }
    var color by remember { mutableIntStateOf(capa?.color ?: PALETA[0].second) }
    var fondo by remember { mutableStateOf(capa?.fondo ?: false) }
    Dialogo(if (capa == null) "Texto nuevo" else "Editar texto", if (capa == null) "Agregar" else "Guardar", texto.isNotBlank(), alCerrar, {
        val limpio = texto.trim()
        if (capa == null) Taller.agregar(Imagenes.nuevoTexto(limpio, color, fondo))
        else Taller.cambiar { e -> e.cambiarCapa(capa.id) { Imagenes.conTexto(it, limpio, color, fondo) } }
        alCerrar()
    }) {
        OutlinedTextField(texto, { texto = it.take(300) }, Modifier.fillMaxWidth(), label = { Text("Texto") }, maxLines = 4)
        Colores(color) { color = it }
        Interruptor("Fondo detrás de la letra", fondo) { fondo = it }
    }
}

@Composable
fun DialogoColor(capa: Capa?, alCerrar: () -> Unit) {
    var color by remember { mutableIntStateOf(capa?.color ?: PALETA.last().second) }
    Dialogo("Color", if (capa == null) "Agregar" else "Guardar", true, alCerrar, {
        if (capa == null) Taller.agregar(Capa(Tipo.COLOR, "Color", color = color))
        else Taller.cambiar { e -> e.cambiarCapa(capa.id) { it.copy(color = color) } }
        alCerrar()
    }) { Colores(color) { color = it } }
}

@Composable
fun DialogoNombre(titulo: String, inicial: String, confirmar: String, alCerrar: () -> Unit, alConfirmar: (String) -> Unit) {
    var nombre by remember { mutableStateOf(inicial) }
    Dialogo(titulo, confirmar, nombre.isNotBlank(), alCerrar, { alConfirmar(nombre.trim()); alCerrar() }) {
        OutlinedTextField(nombre, { nombre = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Nombre") }, singleLine = true)
    }
}

@Composable
fun DialogoActualizar(alCerrar: () -> Unit, alActualizar: () -> Unit) {
    val v = Actualizador.nueva ?: return
    val avance = Actualizador.avance
    Dialogo("Versión ${v.numero}", if (avance == null) "Actualizar" else "Descargando", avance == null, alCerrar, alActualizar) {
        Actualizador.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (avance != null) {
            LinearProgressIndicator({ avance }, Modifier.fillMaxWidth())
            Text("%.0f de %.0f MB".format(avance * v.bytes / 1e6, v.bytes / 1e6))
        } else {
            Text("Son %.0f MB. Tus escenas y cuentas se conservan.".format(v.bytes / 1e6))
            if (v.notas.isNotEmpty()) Text(v.notas)
        }
    }
}

@Composable
fun DialogoSonido(alCerrar: () -> Unit) = AlertDialog(
    onDismissRequest = alCerrar, title = { Text("Sonido") },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            Volumen("Juego", Sonido.juego) { Sonido.poner(juego = it) }
            Volumen("Micrófono", Sonido.microfono) { Sonido.poner(microfono = it) }
            Text("Se aplica al momento. Por encima de 100% amplifica, y demasiado alto puede sonar roto. Haz una grabación corta para escucharlo.")
        }
    },
    confirmButton = { TextButton(alCerrar) { Text("Listo") } },
    dismissButton = { TextButton({ Sonido.poner(1f, 1f) }) { Text("Restablecer") } },
)

@Composable
private fun Volumen(nombre: String, valor: Float, alCambiar: (Float) -> Unit) = Column {
    val texto = "${(valor * 100).roundToInt()}%"
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text(nombre, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Text(texto, style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurface)
    }
    Slider(valor, { alCambiar((it * 20).roundToInt() / 20f) }, Modifier.semantics { contentDescription = nombre; stateDescription = texto }, valueRange = 0f..Sonido.MAXIMO)
}

@Composable
fun DialogoDetener(alCerrar: () -> Unit, alDetener: () -> Unit) =
    Dialogo("¿Terminar la transmisión?", "Terminar", true, alCerrar, { alDetener(); alCerrar() }) {
        Text("Se corta en todos los destinos.")
    }

/** Las cuentas quedan guardadas (ver [Cuentas]); aca se elige a cuales transmitir esta vez. */
@Composable
fun DialogoDestinos(alCerrar: () -> Unit, abrirNavegador: (String) -> Unit, alElegirFlotante: (Boolean) -> Unit,
    alEmpezar: (Salida) -> Unit) {
    val cuentaTwitch = Cuentas.todas[Cuentas.TWITCH]
    val cuentaKick = Cuentas.todas[Cuentas.KICK]
    val ultima = Accesos.salida
    var usarTwitch by remember { mutableStateOf(ultima?.twitch != false || cuentaTwitch == null) }
    var usarKick by remember { mutableStateOf(ultima?.kick != false || cuentaKick == null) }
    var twitch by remember { mutableStateOf("") }
    var soloProbar by remember { mutableStateOf(true) }
    var servidorKick by remember { mutableStateOf("") }
    var kick by remember { mutableStateOf("") }
    var grabar by remember { mutableStateOf(ultima?.grabar == true) }

    val faltaKick = cuentaKick == null && kick.isNotBlank() && destino(servidorKick, kick) == null
    val aTwitch = (cuentaTwitch ?: Cuenta(SERVIDOR_TWITCH, twitch).takeIf { twitch.isNotBlank() })?.takeIf { usarTwitch }
    val aKick = (cuentaKick ?: Cuenta(servidorKick, kick).takeIf { kick.isNotBlank() })?.takeIf { usarKick }
    Dialogo("Transmitir", if (aTwitch != null && soloProbar && aKick == null) "Probar" else "Salir en vivo",
        (aTwitch != null || aKick != null) && !faltaKick, alCerrar, {
            if (aTwitch != null && cuentaTwitch == null) Cuentas.poner(Cuentas.TWITCH, aTwitch)
            if (aKick != null && cuentaKick == null) Cuentas.poner(Cuentas.KICK, aKick)
            alCerrar()
            alEmpezar(Salida(aTwitch != null, aKick != null, soloProbar, grabar))
        }) {
        Text("Todo lo que aparezca en tu pantalla se transmite, también las notificaciones. Las claves se guardan cifradas en este teléfono.")

        Plataforma("Twitch", cuentaTwitch, usarTwitch, { usarTwitch = it }, { Cuentas.quitar(Cuentas.TWITCH) }) {
            if (SesionTwitch.disponible) {
                Button({ SesionTwitch.empezar(abrirNavegador) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Iniciar sesión en Twitch") }
                SesionTwitch.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text("O pega tu clave:")
            }
            Clave("Clave de Twitch", twitch) { twitch = it }
        }
        if (aTwitch != null) Interruptor("Probar Twitch sin salir en vivo", soloProbar) { soloProbar = it }

        Plataforma("Kick", cuentaKick, usarKick, { usarKick = it }, { Cuentas.quitar(Cuentas.KICK) }) {
            OutlinedTextField(
                servidorKick, { servidorKick = it }, Modifier.fillMaxWidth(), label = { Text("Servidor de Kick") },
                placeholder = { Text("rtmps://…") }, singleLine = true, isError = faltaKick,
                supportingText = if (faltaKick) ({ Text("Cópialo entero desde tu panel de Kick. Empieza con rtmps://") }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
            )
            Clave("Clave de Kick", kick) { kick = it }
        }
        Interruptor("Burbuja para controlar el vivo sobre el juego", Flotante.querido, alElegirFlotante)
        Interruptor("Grabar también en el teléfono", grabar) { grabar = it }
    }
    SesionTwitch.codigo?.let { codigo ->
        AlertDialog(
            onDismissRequest = {}, title = { Text("Conectar Twitch") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                    if (codigo.isEmpty()) Text("Pidiendo el código…") else {
                        Text("Aprueba la conexión en la página de Twitch y vuelve aquí. Comprueba que el código sea este:")
                        Text(codigo, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            },
            confirmButton = { TextButton(SesionTwitch::cancelar) { Text("Cancelar") } },
        )
    }
}

/** Una plataforma: conectada (usarla o no, y quitarla) o con lo necesario para conectarla. */
@Composable
private fun Plataforma(
    nombre: String, cuenta: Cuenta?, usar: Boolean, alUsar: (Boolean) -> Unit, alQuitar: () -> Unit, conectar: @Composable () -> Unit,
) {
    if (cuenta == null) {
        Text(nombre, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        conectar()
    } else Column {
        Interruptor(if (cuenta.nombre.isEmpty()) nombre else "$nombre: ${cuenta.nombre}", usar, alUsar)
        TextButton(alQuitar, Modifier.heightIn(min = 48.dp)) { Text("Quitar cuenta de $nombre") }
    }
}

@Composable
private fun Clave(nombre: String, valor: String, alCambiar: (String) -> Unit) = OutlinedTextField(
    valor, { alCambiar(it.trim()) }, Modifier.fillMaxWidth(), label = { Text(nombre) }, singleLine = true,
    visualTransformation = PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
)
