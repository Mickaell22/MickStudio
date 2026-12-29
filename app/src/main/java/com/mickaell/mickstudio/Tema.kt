package com.mickaell.mickstudio

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Siempre oscuro y neutro: alrededor de una imagen, un fondo claro o de color engaña sobre
 * como se ve. Los acentos son los de las luces de estudio: verde lo que se edita, rojo solo
 * lo que esta al aire.
 */
private val colores = darkColorScheme(
    primary = Color(0xFF6FDC9A), onPrimary = Color(0xFF06301A),
    primaryContainer = Color(0xFF1C4A32), onPrimaryContainer = Color(0xFFBFF5D3),
    secondaryContainer = Color(0xFF2B3532), onSecondaryContainer = Color(0xFFE0E8E4),
    error = Color(0xFFFF8A80), onError = Color(0xFF3B0504),
    errorContainer = Color(0xFFC62820), onErrorContainer = Color.White,
    background = Color(0xFF101312), onBackground = Color(0xFFE6EBE8),
    surface = Color(0xFF101312), onSurface = Color(0xFFE6EBE8),
    surfaceVariant = Color(0xFF262C2A), onSurfaceVariant = Color(0xFFADB7B2),
    surfaceContainerLowest = Color(0xFF0B0D0C), surfaceContainerLow = Color(0xFF161A19),
    surfaceContainer = Color(0xFF1B201E), surfaceContainerHigh = Color(0xFF232A27),
    surfaceContainerHighest = Color(0xFF2D3532),
    outline = Color(0xFF7D8883), outlineVariant = Color(0xFF38413D),
    inverseSurface = Color(0xFFE6EBE8), inverseOnSurface = Color(0xFF1B201E), inversePrimary = Color(0xFF1B6B42),
)

@Composable
fun Tema(contenido: @Composable () -> Unit) = MaterialTheme(colorScheme = colores, content = contenido)
