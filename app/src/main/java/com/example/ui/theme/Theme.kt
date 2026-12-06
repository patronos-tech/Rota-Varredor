package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Sempre o mesmo visual (fundo verde), com ou sem modo escuro no celular: fica igual para toda a equipe. */
private val Esquema = darkColorScheme(
    primary = RV.Laranja,
    onPrimary = RV.Branco,
    primaryContainer = RV.LaranjaEscuro,
    onPrimaryContainer = RV.Branco,
    secondary = RV.Branco,
    onSecondary = RV.VerdeTexto,
    secondaryContainer = RV.FundoClaro,
    onSecondaryContainer = RV.Branco,
    tertiary = RV.LaranjaClaro,
    background = RV.Fundo,
    onBackground = RV.Branco,
    surface = RV.Fundo,
    onSurface = RV.Branco,
    surfaceVariant = RV.Cartao,
    onSurfaceVariant = RV.TextoSuave,
    surfaceContainerLowest = RV.FundoEscuro,
    surfaceContainerLow = RV.Fundo,
    surfaceContainer = RV.Cartao,
    surfaceContainerHigh = RV.Cartao,
    surfaceContainerHighest = RV.FundoClaro,
    outline = Color(0x66FFFFFF),
    outlineVariant = RV.Borda,
    error = RV.VermelhoClaro,
    onError = Color(0xFF450A0A),
    inverseSurface = RV.Branco,
    inverseOnSurface = RV.VerdeTexto,
    scrim = Color(0x99000000)
)

private val Formas = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun MyApplicationTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Esquema, typography = Typography, shapes = Formas, content = content)
}
