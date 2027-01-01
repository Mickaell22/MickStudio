package com.mickaell.mickstudio

import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Lo que necesita a Android de por medio y resuelve la actividad. */
class Acciones(
    val elegirImagen: () -> Unit,
    val abrirNavegador: (String) -> Unit,
    val grabar: () -> Unit,
    val transmitir: (Salida) -> Unit,
    val detener: () -> Unit,
    val retomar: () -> Unit,
    val flotante: (Boolean) -> Unit,
    val burbujaSiempre: (Boolean) -> Unit,
    val compartirInforme: () -> Unit,
    val chat: () -> Unit,
    val actualizar: () -> Unit,
)

private sealed interface Abierto {
    data class Texto(val capa: Capa?) : Abierto
    data class Relleno(val capa: Capa?) : Abierto
    data class Renombrar(val escena: Escena) : Abierto
    data object EscenaNueva : Abierto
    data object Destinos : Abierto
    data object Detener : Abierto
    data object Actualizar : Abierto
    data object Mezclador : Abierto
}

@Composable
fun PantallaEstudio(proporcionTelefono: Float, acciones: Acciones) {
    var abierto by remember { mutableStateOf<Abierto?>(null) }
    LaunchedEffect(Accesos.pedirDestinos) {
        if (Accesos.pedirDestinos) { abierto = Abierto.Destinos; Accesos.pedirDestinos = false }
    }
    val avisos = remember { SnackbarHostState() }
    LaunchedEffect(Taller.mensaje) {
        Taller.mensaje?.let { avisos.showSnackbar(it, duration = SnackbarDuration.Long); Taller.mensaje = null }
    }
    Scaffold(snackbarHost = { SnackbarHost(avisos, Modifier.padding(bottom = 72.dp)) }, contentWindowInsets = WindowInsets.safeDrawing) { margen ->
        BoxWithConstraints(Modifier.padding(margen).fillMaxSize()) {
            val altura = maxHeight
            if (maxWidth > maxHeight) Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f)) {
                    BarraEstado(acciones) { abierto = it }
                    AvisoVersion { abierto = it }
                    Lienzo(proporcionTelefono, Modifier.weight(1f).fillMaxWidth())
                    FilaEscenas { abierto = it }
                }
                Column(Modifier.width(340.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                    PanelCapas(proporcionTelefono, acciones, Modifier.weight(1f)) { abierto = it }
                    BarraAcciones(acciones) { abierto = it }
                }
            } else Column(Modifier.fillMaxSize()) {
                BarraEstado(acciones) { abierto = it }
                AvisoVersion { abierto = it }
                // Alto exacto del lienzo 16:9 mas su margen; con pantallas bajas cede ante la lista.
                Lienzo(
                    proporcionTelefono,
                    Modifier.fillMaxWidth().height(minOf((this@BoxWithConstraints.maxWidth - MARGEN_LIENZO * 2) * 9 / 16 + MARGEN_LIENZO * 2, altura / 2))
                )
                FilaEscenas { abierto = it }
                PanelCapas(proporcionTelefono, acciones, Modifier.weight(1f).background(MaterialTheme.colorScheme.surfaceContainerLow)) { abierto = it }
                BarraAcciones(acciones) { abierto = it }
            }
        }
    }
    val cerrar = { abierto = null; SesionTwitch.cancelar() }
    when (val a = abierto) {
        null -> {}
        is Abierto.Texto -> DialogoTexto(a.capa, cerrar)
        is Abierto.Relleno -> DialogoColor(a.capa, cerrar)
        is Abierto.Renombrar -> DialogoNombre("Renombrar escena", a.escena.nombre, "Guardar", cerrar) { nombre ->
            Taller.cambiar { s -> s.copy(escenas = s.escenas.map { if (it.id == a.escena.id) it.copy(nombre = nombre) else it }) }
        }
        Abierto.EscenaNueva -> DialogoNombre("Escena nueva", "Escena ${Taller.estudio.escenas.size + 1}", "Crear", cerrar) { nombre ->
            // Con un vivo en marcha no se pasa a la nueva: saldria al aire vacia.
            val nueva = Escena(nombre, listOf(Capa(Tipo.PANTALLA, "Pantalla del juego", bloqueada = true)))
            Taller.cambiar { it.copy(escenas = it.escenas + nueva) }
            if (VivoServicio.vivo == null) Taller.activar(nueva.id)
        }
        Abierto.Destinos -> DialogoDestinos(cerrar, acciones.abrirNavegador, acciones.flotante, acciones.transmitir)
        Abierto.Actualizar -> DialogoActualizar({ abierto = null; Actualizador.cancelar() }, acciones.actualizar)
        Abierto.Mezclador -> DialogoSonido(cerrar)
        Abierto.Detener -> DialogoDetener(cerrar, acciones.detener)
    }
}

@Composable
private fun Icono(@DrawableRes icono: Int, nombre: String, activo: Boolean = true, tinte: Color = LocalContentColor.current, alTocar: () -> Unit) =
    IconButton(alTocar, Modifier.size(48.dp), enabled = activo) {
        Icon(painterResource(icono), nombre, tint = if (activo) tinte else tinte.copy(alpha = .38f))
    }

@Composable
private fun BarraEstado(acciones: Acciones, abrir: (Abierto) -> Unit) {
    val vivo = VivoServicio.vivo
    val ventana = LocalView.current
    DisposableEffect(vivo != null) {
        ventana.keepScreenOn = vivo != null
        onDispose { ventana.keepScreenOn = false }
    }
    var ahora by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(vivo != null) {
        while (vivo != null) { ahora = SystemClock.elapsedRealtime(); delay(500) }
    }
    val texto = vivo?.estado(ahora) ?: "Fuera del aire"
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(if (vivo == null) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.error, CircleShape))
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            // Cifras de ancho fijo: si no, el reloj baila cada segundo.
            Text(texto, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), maxLines = 1)
            vivo?.corte?.let {
                Text("En silencio: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            vivo?.destinos?.forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icono(R.drawable.ic_undo, "Deshacer", Taller.puedeDeshacer) { Taller.deshacer() }
        Icono(R.drawable.ic_redo, "Rehacer", Taller.puedeRehacer) { Taller.rehacer() }
        if (vivo != null) {
            val mic = !Sonido.silenciado
            Icono(
                if (mic) R.drawable.ic_mic else R.drawable.ic_mic_off, if (mic) "Silenciar micrófono" else "Activar micrófono",
                tinte = if (mic) LocalContentColor.current else MaterialTheme.colorScheme.error
            ) { Sonido.silenciar(mic) }
        }
        var menu by remember { mutableStateOf(false) }
        Box {
            Icono(R.drawable.ic_more_vert, "Más opciones") { menu = true }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Chat") }, { menu = false; acciones.chat() })
                DropdownMenuItem({ Text("Sonido") }, { menu = false; abrir(Abierto.Mezclador) })
                val puesto = Flotante.querido
                DropdownMenuItem(
                    { Text(if (puesto) "Quitar burbuja" else "Activar burbuja") }, { menu = false; acciones.flotante(!puesto) }
                )
                if (puesto) DropdownMenuItem(
                    { Text(if (Flotante.siempre) "Burbuja solo en vivo" else "Burbuja siempre a mano") },
                    { menu = false; acciones.burbujaSiempre(!Flotante.siempre) }
                )
                if (vivo == null) DropdownMenuItem({ Text("Buscar actualización") }, { menu = false; Actualizador.buscar(aMano = true) })
                DropdownMenuItem({ Text("Compartir informe") }, { menu = false; acciones.compartirInforme() })
            }
        }
    }
}

/** En pleno vivo no aparece: instalar cierra la app. */
@Composable
private fun AvisoVersion(abrir: (Abierto) -> Unit) {
    val nueva = Actualizador.nueva ?: return
    if (VivoServicio.vivo != null) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Hay una versión nueva: ${nueva.numero}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        TextButton({ abrir(Abierto.Actualizar) }, Modifier.heightIn(min = 48.dp)) { Text("Actualizar") }
    }
}

@Composable
private fun FilaEscenas(abrir: (Abierto) -> Unit) {
    val estudio = Taller.estudio
    val alAire = VivoServicio.vivo != null
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically
    ) {
        estudio.escenas.forEach { e ->
            key(e.id) {
                val activa = e.id == estudio.activaId
                val (fondo, letra) = when {
                    activa && alAire -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                    activa -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurface
                }
                var menu by remember { mutableStateOf(false) }
                CompositionLocalProvider(LocalContentColor provides letra) {
                    Row(
                        Modifier.height(48.dp).widthIn(min = 88.dp).clip(RoundedCornerShape(12.dp)).background(fondo)
                            .selectable(activa, role = Role.Tab) { Taller.activar(e.id) }
                            .semantics { if (activa && alAire) stateDescription = "Al aire" }
                            .padding(start = 16.dp, end = if (activa) 0.dp else 16.dp),
                        Arrangement.Center, Alignment.CenterVertically
                    ) {
                        Text(e.nombre, Modifier.widthIn(max = 180.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (activa) Box {
                            Icono(R.drawable.ic_more_vert, "Opciones de ${e.nombre}") { menu = true }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text("Renombrar") }, { menu = false; abrir(Abierto.Renombrar(e)) })
                                DropdownMenuItem({ Text("Duplicar") }, {
                                    menu = false
                                    val copia = e.duplicada("${e.nombre} (copia)".take(40))
                                    Taller.cambiar { s -> s.copy(escenas = s.escenas.flatMap { if (it.id == e.id) listOf(it, copia) else listOf(it) }) }
                                })
                                DropdownMenuItem({ Text("Borrar") }, { menu = false; Taller.cambiar { it.borrarEscena(e.id) } }, enabled = estudio.escenas.size > 1)
                            }
                        }
                    }
                }
            }
        }
        Icono(R.drawable.ic_add, "Escena nueva") { abrir(Abierto.EscenaNueva) }
    }
}

@Composable
private fun PanelCapas(proporcionTelefono: Float, acciones: Acciones, modifier: Modifier, abrir: (Abierto) -> Unit) {
    val capas = Taller.estudio.activa.capas.asReversed()
    val lista = rememberLazyListState()
    val posicion = capas.indexOfFirst { it.id == Taller.elegidaId }
    // La lista conserva la fila que mostraba y dejaria fuera de vista la capa recien elegida.
    LaunchedEffect(Taller.elegidaId, posicion) { if (posicion >= 0) lista.animateScrollToItem(posicion) }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Capas", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            var menu by remember { mutableStateOf(false) }
            Box {
                TextButton({ menu = true }, Modifier.heightIn(min = 48.dp)) {
                    Icon(painterResource(R.drawable.ic_add), null, Modifier.size(20.dp))
                    Text("Agregar", Modifier.padding(start = 6.dp))
                }
                DropdownMenu(menu, { menu = false }) {
                    @Composable fun opcion(tipo: Tipo, nombre: String, alTocar: () -> Unit) =
                        DropdownMenuItem({ Text(nombre) }, { menu = false; alTocar() }, leadingIcon = { Icon(painterResource(tipo.icono), null) })
                    opcion(Tipo.IMAGEN, "Imagen", acciones.elegirImagen)
                    opcion(Tipo.TEXTO, "Texto") { abrir(Abierto.Texto(null)) }
                    opcion(Tipo.COLOR, "Color") { abrir(Abierto.Relleno(null)) }
                    opcion(Tipo.PANTALLA, "Pantalla del juego") { Taller.agregar(Capa(Tipo.PANTALLA, "Pantalla del juego")) }
                }
            }
        }
        if (capas.isEmpty()) Text(
            "Esta escena está vacía y se ve en negro. Agrega la pantalla del juego, una imagen o un texto.",
            Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
        ) else LazyColumn(Modifier.weight(1f).fillMaxWidth(), lista, contentPadding = PaddingValues(horizontal = 8.dp)) {
            items(capas, { it.id }) { c -> FilaCapa(c, c == capas.first(), c == capas.last(), proporcionTelefono, abrir) }
        }
    }
}

private val Tipo.icono
    get() = when (this) {
        Tipo.PANTALLA -> R.drawable.ic_smartphone
        Tipo.IMAGEN -> R.drawable.ic_image
        Tipo.TEXTO -> R.drawable.ic_title
        Tipo.COLOR -> R.drawable.ic_format_color_fill
    }

private fun cambiar(c: Capa, cambio: (Capa) -> Capa) = Taller.cambiar { it.cambiarCapa(c.id, cambio) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilaCapa(c: Capa, primera: Boolean, ultima: Boolean, proporcionTelefono: Float, abrir: (Abierto) -> Unit) {
    val elegida = c.id == Taller.elegidaId
    val apagada = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(12.dp))
            .background(if (elegida) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(elegida) { Taller.elegidaId = if (elegida) null else c.id }.padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(painterResource(c.tipo.icono), null, tint = if (elegida) MaterialTheme.colorScheme.primary else apagada)
            Text(
                c.nombre, Modifier.weight(1f).padding(horizontal = 12.dp), color = if (c.visible) MaterialTheme.colorScheme.onSurface else apagada,
                style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (c.bloqueada) Icono(R.drawable.ic_lock, "Desbloquear ${c.nombre}", tinte = apagada) { cambiar(c) { it.copy(bloqueada = false) } }
            else Icono(R.drawable.ic_lock_open, "Bloquear ${c.nombre}", tinte = apagada) { cambiar(c) { it.copy(bloqueada = true) } }
            if (c.visible) Icono(R.drawable.ic_visibility, "Ocultar ${c.nombre}") { cambiar(c) { it.copy(visible = false) } }
            else Icono(R.drawable.ic_visibility_off, "Mostrar ${c.nombre}", tinte = apagada) { cambiar(c) { it.copy(visible = true) } }
        }
        if (elegida) Column(Modifier.padding(start = 4.dp, end = 12.dp, bottom = 8.dp)) {
            FlowRow {
                if (c.tipo == Tipo.TEXTO) Icono(R.drawable.ic_edit, "Editar texto") { abrir(Abierto.Texto(c)) }
                if (c.tipo == Tipo.COLOR) Icono(R.drawable.ic_edit, "Cambiar color") { abrir(Abierto.Relleno(c)) }
                Icono(R.drawable.ic_arrow_upward, "Traer adelante", !primera) { Taller.cambiar { it.moverCapa(c.id, 1) } }
                Icono(R.drawable.ic_arrow_downward, "Enviar atrás", !ultima) { Taller.cambiar { it.moverCapa(c.id, -1) } }
                Icono(R.drawable.ic_center_focus_strong, "Centrar") { cambiar(c) { it.copy(x = LIENZO_ANCHO / 2, y = LIENZO_ALTO / 2) } }
                Icono(R.drawable.ic_content_copy, "Duplicar") {
                    Taller.agregar(c.copy(id = nuevoId(), x = c.x + 40, y = c.y + 40, bloqueada = false))
                }
                Icono(R.drawable.ic_delete, "Borrar", tinte = MaterialTheme.colorScheme.error) {
                    Taller.cambiar { it.cambiarActiva { e -> e.copy(capas = e.capas.filter { x -> x.id != c.id }) } }
                }
            }
            Row(Modifier.padding(start = 8.dp), Arrangement.spacedBy(8.dp)) {
                fun encajar(llenar: Boolean) = cambiar(c) {
                    if (it.tipo == Tipo.PANTALLA) it.pantallaEncajada(llenar, proporcionTelefono) else it.encajada(llenar)
                }
                OutlinedButton({ encajar(false) }, Modifier.heightIn(min = 48.dp)) { Text("Ver entera") }
                OutlinedButton({ encajar(true) }, Modifier.heightIn(min = 48.dp)) { Text("Llenar") }
            }
            Deslizador("Tamaño", c.ancho / LIENZO_ANCHO * 100, 2f..200f, "%") { v -> { it.escalada(v / 100 * LIENZO_ANCHO / it.ancho) } }
            Deslizador("Opacidad", c.opacidad * 100, 0f..100f, "%") { v -> { it.copy(opacidad = v / 100) } }
            Deslizador("Giro", c.giro, -180f..180f, "°") { v -> { it.copy(giro = giroConIman(v)) } }
        }
    }
}

/**
 * Ancho que crece con el tamaño de letra del telefono, para que el rotulo no se parta.
 * Parte de 14 sp (labelLarge): desde Android 14 los tamaños grandes crecen menos que los chicos.
 */
@Composable
private fun anchoLetra(dp: Int) = with(LocalDensity.current) { 14.sp.toDp() } * (dp / 14f)

@Composable
private fun Deslizador(nombre: String, valor: Float, rango: ClosedFloatingPointRange<Float>, unidad: String, cambio: (Float) -> (Capa) -> Capa) =
    Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val id = Taller.elegidaId
        Text(nombre, Modifier.width(anchoLetra(76)), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            valor.coerceIn(rango), { v -> if (id != null) Taller.durante { it.cambiarCapa(id, cambio(v)) } },
            Modifier.weight(1f).semantics { stateDescription = "$nombre ${valor.roundToInt()}$unidad" },
            valueRange = rango, onValueChangeFinished = Taller::terminarGesto
        )
        Text(
            "${valor.roundToInt()}$unidad", Modifier.width(anchoLetra(52)).padding(start = 8.dp), maxLines = 1,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
        )
    }

@Composable
private fun BarraAcciones(acciones: Acciones, abrir: (Abierto) -> Unit) {
    val vivo = VivoServicio.vivo
    val alto = Modifier.heightIn(min = 52.dp)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp)) {
        if (vivo == null) {
            OutlinedButton(acciones.grabar, alto.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Grabar") }
            Button({ abrir(Abierto.Destinos) }, alto.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Transmitir") }
        } else {
            if (vivo.corte != null) Button(acciones.retomar, alto.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Volver a capturar") }
            Button(
            { if (vivo.transmite) abrir(Abierto.Detener) else acciones.detener() }, alto.weight(1f), enabled = vivo.empezo > 0,
            colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        ) {
            Icon(painterResource(R.drawable.ic_stop), null)
            Text(
                when { vivo.corte != null -> "Terminar"; vivo.transmite -> "Terminar transmisión"; else -> "Detener grabación" },
                Modifier.padding(start = 8.dp)
            )
        }
        }
    }
}
