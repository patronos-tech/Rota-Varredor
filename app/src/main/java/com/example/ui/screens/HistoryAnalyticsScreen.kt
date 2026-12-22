package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.HistoricoSessaoEntity
import com.example.ui.components.*
import com.example.ui.theme.RV
import com.example.viewmodel.RotaVarredorViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryAnalyticsScreen(viewModel: RotaVarredorViewModel, modifier: Modifier = Modifier) {
    val sessoes by viewModel.historicoSessoes.collectAsState(initial = emptyList())
    val ruas by viewModel.estatisticasRuas.collectAsState()
    val ritmo by viewModel.ritmoVarrer.collectAsState()
    val setor by viewModel.setorAtivo.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val diarios = remember(sessoes.size) { viewModel.arquivosDoDiario().take(6) }

    val lentas = remember(ruas) {
        ruas.filter { it.tempoMedioSegundos > 0 && it.distanciaMediaMetros > 20 }
            .sortedByDescending { it.tempoMedioSegundos }
            .take(5)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp)
    ) {
        // Resumo
        item {
            val tempoMedio = if (sessoes.isNotEmpty()) sessoes.sumOf { it.tempoTotalSegundos } / sessoes.size / 60 else 0L
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumeroRV("${sessoes.size}", "dias varridos", Icons.Filled.Event, Modifier.weight(1f))
                NumeroRV(if (tempoMedio > 0) minutosTexto(tempoMedio) else "–", "por dia", Icons.Filled.Schedule, Modifier.weight(1f))
                NumeroRV(metrosTexto(sessoes.sumOf { it.distanciaTotalMetros }), "varridos", Icons.Filled.Straighten, Modifier.weight(1f))
            }
        }

        // Ritmo usado nas previsões
        item {
            CartaoRV {
                TituloCartao(Icons.Filled.Speed, "Seu ritmo de varrição", "As previsões de horário usam este número") {
                    SeloRV("%.2f km/h".format(ritmo).replace('.', ','))
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (sessoes.isEmpty()) "Ainda é uma média de São Paulo. Depois de alguns dias de varrição o app aprende o seu ritmo e a previsão fica mais certa."
                    else "Calculado pelas suas últimas ruas varridas. Quanto mais você usa, mais certa fica a previsão.",
                    color = RV.TextoSuave, fontSize = 12.5.sp, lineHeight = 17.sp
                )
            }
        }

        // Diário do GPS: para mandar e ajustar a sensibilidade com dados reais
        if (diarios.isNotEmpty()) {
            item {
                CartaoRV {
                    TituloCartao(Icons.Filled.Share, "Diário do GPS", "Mande para o Claude ajustar quando a rua fica verde")
                    Spacer(Modifier.height(8.dp))
                    diarios.forEach { arq ->
                        val partes = arq.nameWithoutExtension.removePrefix("gps_").split("_")
                        val dia = partes.getOrNull(0)?.split("-")?.let { if (it.size == 3) "${it[2]}/${it[1]}" else null } ?: ""
                        val setorNome = partes.drop(1).joinToString("_").takeLast(4)
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("$dia · setor $setorNome", color = RV.Branco, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text("${(arq.length() / 1024).coerceAtLeast(1)} KB", color = RV.TextoSuave, fontSize = 12.sp)
                            }
                            BotaoContorno("Enviar", Icons.Filled.Share, Modifier.width(120.dp), cor = RV.LaranjaClaro, altura = 42.dp) {
                                enviarArquivo(context, arq, "Diário do GPS · Rota Varredor · $dia setor $setorNome")
                            }
                        }
                    }
                }
            }
        }

        if (sessoes.isEmpty()) {
            item {
                CartaoRV {
                    Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        IconeCaixa(Icons.Filled.History, tamanho = 56.dp)
                        Spacer(Modifier.height(12.dp))
                        Text("Nenhum dia registrado ainda", color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Quando você entregar o carrinho no fim da varrição, o dia aparece aqui com o tempo e as ruas feitas.",
                            color = RV.TextoSuave, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 18.sp
                        )
                    }
                }
            }
        } else {
            item { Text("Últimos dias", color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 4.dp)) }
            items(sessoes.sortedByDescending { it.dataInicio }.take(30), key = { it.id }) { SessaoCard(it) }
        }

        if (lentas.isNotEmpty()) {
            item {
                CartaoRV {
                    TituloCartao(Icons.Filled.Timer, "Ruas que mais demoram", setor?.codigo?.let { "Setor $it" })
                    Spacer(Modifier.height(8.dp))
                    lentas.forEachIndexed { i, r ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(26.dp).background(RV.LaranjaFundo, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                                Text("${i + 1}", color = RV.LaranjaClaro, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(r.nomeRua, color = RV.Branco, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(metrosTexto(r.distanciaMediaMetros) + " por lado", color = RV.TextoSuave, fontSize = 12.sp)
                            }
                            Text(minutosTexto((r.tempoMedioSegundos + 30) / 60), color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

private val FORMATO_DIA = SimpleDateFormat("EEE, dd/MM", Locale("pt", "BR"))

@Composable
private fun SessaoCard(h: HistoricoSessaoEntity) {
    val total = h.totalTrechos.coerceAtLeast(0)
    val feitos = h.trechosCompletados.coerceIn(0, total.coerceAtLeast(h.trechosCompletados))
    val fracao = if (total > 0) feitos.toFloat() / total else 0f
    val completo = total > 0 && feitos >= total
    CartaoRV(padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    FORMATO_DIA.format(Date(h.dataInicio)).replaceFirstChar { it.uppercase() } + " · " + horaTexto(h.dataInicio) + "–" + horaTexto(h.dataFim),
                    color = RV.Branco, fontWeight = FontWeight.SemiBold, fontSize = 14.sp
                )
                Text(h.nomeSetor, color = RV.TextoSuave, fontSize = 12.sp)
            }
            if (completo) SeloRV("COMPLETO", Color(0x2E22C55E), RV.VerdeMenta)
            else SeloRV("$feitos/$total LADOS", RV.LaranjaFundo, RV.LaranjaClaro)
        }
        Spacer(Modifier.height(10.dp))
        BarraRV(fracao, altura = 7.dp)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            InfoMini(Icons.Filled.Schedule, minutosTexto(h.tempoTotalSegundos / 60))
            InfoMini(Icons.Filled.Straighten, metrosTexto(h.distanciaTotalMetros))
            if (h.totalPausas > 0) InfoMini(Icons.Filled.Pause, "${h.totalPausas} pausa" + if (h.totalPausas > 1) "s" else "")
            if (h.totalOcorrencias > 0) InfoMini(Icons.Filled.Warning, "${h.totalOcorrencias}")
        }
    }
}

@Composable
private fun InfoMini(icone: androidx.compose.ui.graphics.vector.ImageVector, texto: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(icone, contentDescription = null, tint = RV.LaranjaClaro, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(4.dp))
        Text(texto, color = RV.TextoSuave, fontSize = 12.5.sp)
    }
}
