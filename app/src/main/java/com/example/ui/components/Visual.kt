package com.example.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.RV

/** Cabeçalho do app: logo, título, subtítulo e um elemento à direita. Ocupa a área da barra de status. */
@Composable
fun TopoRV(titulo: String, subtitulo: String, direita: @Composable () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(RV.Fundo)
            .statusBarsPadding()
            .padding(start = 18.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(44.dp)
                .shadow(6.dp, RoundedCornerShape(14.dp))
                .background(RV.FundoEscuro, RoundedCornerShape(14.dp))
                .border(1.dp, RV.Borda, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(52.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(titulo, color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitulo, color = RV.TextoSuave, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        direita()
    }
}

/** Selo pequeno arredondado. */
@Composable
fun SeloRV(texto: String, fundo: Color = RV.Laranja, cor: Color = RV.Branco, ponto: Color? = null) {
    Row(
        Modifier
            .background(fundo, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (ponto != null) {
            Box(Modifier.size(8.dp).background(ponto, CircleShape))
            Spacer(Modifier.width(6.dp))
        }
        Text(texto, color = cor, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.3.sp, maxLines = 1)
    }
}

data class AbaRV(val rotulo: String, val icone: ImageVector)

/** Barra de abas escura, com a aba atual em laranja. */
@Composable
fun NavRV(abas: List<AbaRV>, atual: Int, onEscolher: (Int) -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(RV.Fundo)
            .navigationBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 6.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(58.dp)
                .shadow(12.dp, RoundedCornerShape(24.dp))
                .background(RV.FundoEscuro, RoundedCornerShape(24.dp))
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            abas.forEachIndexed { i, aba ->
                val sel = i == atual
                Box(
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (sel) RV.Laranja else Color.Transparent)
                        .clickable { onEscolher(i) }
                        .padding(horizontal = if (sel) 16.dp else 12.dp, vertical = if (sel) 9.dp else 5.dp)
                        .animateContentSize()
                ) {
                    if (sel) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(aba.icone, contentDescription = aba.rotulo, tint = RV.Branco, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(aba.rotulo, color = RV.Branco, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(aba.icone, contentDescription = aba.rotulo, tint = RV.TextoApagado, modifier = Modifier.size(22.dp))
                            Text(aba.rotulo, color = RV.TextoApagado, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

/** Botão principal laranja (grande, para usar de luva). */
@Composable
fun BotaoLaranja(
    texto: String,
    icone: ImageVector? = null,
    modifier: Modifier = Modifier,
    altura: Dp = 60.dp,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val forma = RoundedCornerShape(18.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(altura)
            .shadow(if (enabled) 10.dp else 0.dp, forma, ambientColor = RV.LaranjaEscuro, spotColor = RV.LaranjaEscuro)
            .clip(forma)
            .background(
                if (enabled) Brush.horizontalGradient(listOf(RV.LaranjaEscuro, Color(0xFFFB923C)))
                else Brush.horizontalGradient(listOf(Color(0x55FFFFFF), Color(0x55FFFFFF)))
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icone != null) {
                Icon(icone, contentDescription = null, tint = RV.Branco, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
            }
            Text(texto, color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 16.sp, letterSpacing = 0.5.sp)
        }
    }
}

/** Botão de contorno branco (ou laranja-claro). */
@Composable
fun BotaoContorno(
    texto: String,
    icone: ImageVector? = null,
    modifier: Modifier = Modifier,
    cor: Color = RV.Branco,
    altura: Dp = 50.dp,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val c = if (enabled) cor else cor.copy(alpha = 0.4f)
    Box(
        modifier
            .height(altura)
            .clip(RoundedCornerShape(15.dp))
            .border(BorderStroke(1.6.dp, c.copy(alpha = 0.6f)), RoundedCornerShape(15.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icone != null) {
                Icon(icone, contentDescription = null, tint = c, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(texto, color = c, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Cartão sobre o fundo verde. */
@Composable
fun CartaoRV(modifier: Modifier = Modifier, padding: Dp = 16.dp, onClick: (() -> Unit)? = null, conteudo: @Composable ColumnScope.() -> Unit) {
    val forma = RoundedCornerShape(22.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(forma)
            .background(RV.Cartao)
            .border(1.dp, RV.Borda, forma)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = conteudo
    )
}

/** Número grande com rótulo e ícone. */
@Composable
fun NumeroRV(valor: String, rotulo: String, icone: ImageVector? = null, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x14FFFFFF))
            .border(1.dp, RV.Borda, RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        if (icone != null) {
            Box(Modifier.size(26.dp).background(RV.LaranjaFundo, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                Icon(icone, contentDescription = null, tint = RV.LaranjaClaro, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.height(6.dp))
        }
        Text(valor, color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1)
        Text(rotulo, color = RV.TextoSuave, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2)
    }
}

/** Ícone dentro de um quadradinho arredondado (para títulos de cartão). */
@Composable
fun IconeCaixa(icone: ImageVector, cor: Color = RV.LaranjaClaro, fundo: Color = RV.LaranjaFundo, tamanho: Dp = 40.dp) {
    Box(Modifier.size(tamanho).background(fundo, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        Icon(icone, contentDescription = null, tint = cor, modifier = Modifier.size(tamanho * 0.55f))
    }
}

/** Título de cartão com ícone. */
@Composable
fun TituloCartao(icone: ImageVector, titulo: String, sub: String? = null, direita: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconeCaixa(icone)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(titulo, color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (sub != null) Text(sub, color = RV.TextoSuave, fontSize = 12.sp, lineHeight = 16.sp)
        }
        direita()
    }
}

/** Barra de progresso laranja. */
@Composable
fun BarraRV(fracao: Float, modifier: Modifier = Modifier, altura: Dp = 10.dp) {
    Box(
        modifier
            .fillMaxWidth()
            .height(altura)
            .clip(RoundedCornerShape(50))
            .background(Color(0x26FFFFFF))
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fracao.coerceIn(0f, 1f))
                .clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(listOf(RV.LaranjaEscuro, RV.LaranjaClaro)))
        )
    }
}

/** Bloco que abre e fecha (para esconder o que não precisa aparecer sempre). */
@Composable
fun BlocoRetratil(titulo: String, sub: String, icone: ImageVector, conteudo: @Composable ColumnScope.() -> Unit) {
    var aberto by remember { mutableStateOf(false) }
    CartaoRV(Modifier.animateContentSize(), onClick = { aberto = !aberto }) {
        TituloCartao(icone, titulo, sub) {
            Icon(if (aberto) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = RV.Branco)
        }
        if (aberto) {
            Spacer(Modifier.height(12.dp))
            conteudo()
        }
    }
}

/** Linha com texto e chave liga/desliga. */
@Composable
fun LinhaChave(titulo: String, sub: String, ligado: Boolean, onMudar: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titulo, color = RV.Branco, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(sub, color = RV.TextoSuave, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Switch(
            checked = ligado,
            onCheckedChange = onMudar,
            colors = SwitchDefaults.colors(
                checkedThumbColor = RV.Branco, checkedTrackColor = RV.Laranja,
                uncheckedThumbColor = RV.TextoSuave, uncheckedTrackColor = RV.FundoEscuro, uncheckedBorderColor = RV.Borda
            )
        )
    }
}

/** Botão pequeno em forma de pílula, para cima do mapa. */
@Composable
fun PilulaMapa(texto: String, icone: ImageVector?, onClick: (() -> Unit)? = null) {
    Row(
        Modifier
            .shadow(6.dp, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
            .background(RV.Fundo)
            .border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(50))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icone != null) {
            Icon(icone, contentDescription = null, tint = RV.Laranja, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(texto, color = RV.Branco, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}
