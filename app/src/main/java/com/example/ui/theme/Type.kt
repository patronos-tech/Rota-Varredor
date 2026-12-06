package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

val Poppins = FontFamily(
    Font(R.font.poppins_regular, FontWeight.Normal),
    Font(R.font.poppins_medium, FontWeight.Medium),
    Font(R.font.poppins_medium, FontWeight.SemiBold),
    Font(R.font.poppins_bold, FontWeight.Bold),
    Font(R.font.poppins_bold, FontWeight.ExtraBold),
    Font(R.font.poppins_bold, FontWeight.Black)
)

private fun estilo(tamanho: Int, peso: FontWeight, altura: Int, espaco: Double = 0.0) = TextStyle(
    fontFamily = Poppins, fontWeight = peso, fontSize = tamanho.sp, lineHeight = altura.sp, letterSpacing = espaco.sp
)

val Typography = Typography(
    displaySmall = estilo(34, FontWeight.Bold, 40, -0.5),
    headlineLarge = estilo(30, FontWeight.Bold, 36, -0.4),
    headlineMedium = estilo(26, FontWeight.Bold, 32, -0.3),
    headlineSmall = estilo(22, FontWeight.Bold, 28, -0.2),
    titleLarge = estilo(20, FontWeight.Bold, 26),
    titleMedium = estilo(16, FontWeight.SemiBold, 22),
    titleSmall = estilo(14, FontWeight.SemiBold, 20),
    bodyLarge = estilo(16, FontWeight.Normal, 24),
    bodyMedium = estilo(14, FontWeight.Normal, 21),
    bodySmall = estilo(12, FontWeight.Normal, 17),
    labelLarge = estilo(14, FontWeight.SemiBold, 20, 0.2),
    labelMedium = estilo(12, FontWeight.Medium, 16, 0.2),
    labelSmall = estilo(11, FontWeight.Medium, 15, 0.3)
)
