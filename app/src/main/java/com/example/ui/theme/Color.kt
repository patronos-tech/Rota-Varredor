package com.example.ui.theme

import androidx.compose.ui.graphics.Color

/* Rota Varredor — fundo verde, detalhes em branco e laranja */
object RV {
    val Fundo = Color(0xFF0E5A3C)        // verde principal (fundo)
    val FundoEscuro = Color(0xFF06301F)  // barra de navegação, contraste
    val FundoClaro = Color(0xFF127049)   // destaques sobre o fundo
    val Cartao = Color(0xFF17684A)       // cartões sobre o fundo
    val Borda = Color(0x33FFFFFF)        // borda branca suave
    val Branco = Color(0xFFFFFFFF)
    val TextoSuave = Color(0xCCFFFFFF)
    val TextoApagado = Color(0x99FFFFFF)
    val Laranja = Color(0xFFF97316)
    val LaranjaEscuro = Color(0xFFEA580C)
    val LaranjaClaro = Color(0xFFFDBA74)
    val LaranjaFundo = Color(0x33F97316)
    val VerdeOk = Color(0xFF22C55E)
    val VerdeMenta = Color(0xFFDCFCE7)
    val VerdeTexto = Color(0xFF0B4D33)
    val Vermelho = Color(0xFFEF4444)
    val VermelhoClaro = Color(0xFFFCA5A5)
    val Azul = Color(0xFF2563EB)
}

// Nomes antigos mantidos para não quebrar telas que ainda usam
val EmeraldRouteGreen = RV.VerdeOk
val AmberApproachingYellow = RV.Laranja
val RedOffRoute = RV.Vermelho
