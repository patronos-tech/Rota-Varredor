package com.example.ui.screens

import androidx.compose.material3.TextButton

import androidx.compose.material3.CircularProgressIndicator

import androidx.compose.material3.AlertDialog

import androidx.compose.foundation.verticalScroll

import androidx.compose.foundation.rememberScrollState

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.AbaRV
import com.example.ui.components.NavRV
import com.example.ui.components.SeloRV
import com.example.ui.components.TopoRV
import com.example.ui.theme.RV
import com.example.viewmodel.RotaVarredorViewModel

@Composable
fun HomeScreen(viewModel: RotaVarredorViewModel) {
    var aba by remember { mutableIntStateOf(0) }
    val setor by viewModel.setorAtivo.collectAsState()
    val posicao by viewModel.posicaoAtual.collectAsState()
    val simulador by viewModel.modoSimulador.collectAsState()
    val execucao by viewModel.execucao.collectAsState()
    val aviso by viewModel.aviso.collectAsState()

    // Pede a permissão de localização ao abrir
    var semPermissao by remember { mutableStateOf(false) }
    val pedirPermissao = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        semPermissao = !r.values.any { it }
        if (!semPermissao) viewModel.permissaoConcedida()
    }
    LaunchedEffect(Unit) {
        if (viewModel.gpsManager.temPermissao()) viewModel.permissaoConcedida()
        else pedirPermissao.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    // Varrição em andamento (ou retomada ao abrir o app): mostra o mapa
    LaunchedEffect(execucao != null) { if (execucao != null) aba = 0 }

    val abas = listOf(
        AbaRV("Varrição", Icons.Filled.DirectionsWalk),
        AbaRV("Setor", Icons.Filled.Map),
        AbaRV("Histórico", Icons.Filled.BarChart)
    )

    Column(
        Modifier
            .fillMaxSize()
            .background(RV.Fundo)
    ) {
        val s = setor
        val (titulo, sub) = when {
            execucao != null -> "Varrendo agora" to (s?.codigo ?: "")
            aba == 1 -> "Setor" to (s?.let { listOfNotNull(it.codigo, it.subprefeitura.ifBlank { null }).joinToString(" · ") } ?: "")
            aba == 2 -> "Histórico" to "Seus dias de varrição"
            else -> "Rota Varredor" to (s?.let { it.codigo + (if (it.subprefeitura.isNotBlank()) " · ${it.subprefeitura}" else "") } ?: "Carregando…")
        }
        // Na aba Varrição o mapa vai até o topo (sem cabeçalho): sobra mais espaço para ver as ruas
        if (execucao == null && aba != 0) TopoRV(titulo, sub) {
            when {
                simulador -> SeloRV("MODO TESTE", RV.Branco, RV.VerdeTexto)
                execucao != null -> SeloRV("AO VIVO", RV.Laranja, RV.Branco, ponto = when (aviso.status) {
                    com.example.model.StatusGpsAlerta.VERMELHO -> RV.Vermelho
                    com.example.model.StatusGpsAlerta.AMARELO -> RV.LaranjaClaro
                    else -> RV.VerdeOk
                })
                else -> SeloRV(
                    posicao?.let { "GPS ${it.precisaoMetros.toInt()} m" } ?: "Sem GPS",
                    androidx.compose.ui.graphics.Color(0x26FFFFFF), RV.Branco,
                    ponto = when {
                        posicao == null -> RV.TextoApagado
                        (posicao?.precisaoMetros ?: 99f) <= 20f -> RV.VerdeOk
                        else -> RV.LaranjaClaro
                    }
                )
            }
        }

        if (semPermissao && !simulador) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(RV.Laranja)
                    .then(if (execucao != null || aba == 0) Modifier.statusBarsPadding() else Modifier)
                    .clickable { pedirPermissao.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Sem a localização o app não acompanha a rota.", color = RV.Branco, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text("PERMITIR", color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }

        Box(Modifier.weight(1f)) {
            when (aba) {
                0 -> ExecutionScreen(viewModel = viewModel, onIrParaSetor = { aba = 1 })
                1 -> SectorDetailScreen(viewModel = viewModel, onNavegarParaExecucao = { aba = 0 })
                else -> HistoryAnalyticsScreen(viewModel = viewModel)
            }
        }
        // Durante a varrição o mapa ocupa a tela toda (sem cabeçalho nem abas)
        if (execucao == null) NavRV(abas, aba) { aba = it }
    }

    // Leitura da folha pela foto (pode vir da aba Setor ou do Novo setor)
    val leitura by viewModel.leitura.collectAsState()
    leitura?.let { l -> DialogoLeitura(l, viewModel, verNoMapa = { aba = 0 }) }
}

@Composable
private fun DialogoLeitura(l: RotaVarredorViewModel.LeituraFolha, viewModel: RotaVarredorViewModel, verNoMapa: () -> Unit) {
    when {
        !l.fim -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Lendo a folha", fontWeight = FontWeight.Bold) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = RV.Laranja, modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(l.etapa, fontSize = 15.sp)
                }
            },
            confirmButton = {}
        )
        l.ok -> AlertDialog(
            onDismissRequest = { viewModel.fecharLeitura() },
            title = { Text("Achei ${l.ruas.size} ruas", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${l.trechos} trechos · ${"%.1f".format(l.metros / 1000).replace('.', ',')} km de rua. A rota já foi calculada.", fontSize = 14.sp)
                    Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                        l.ruas.forEach { Text("• $it", fontSize = 13.5.sp, color = RV.TextoSuave) }
                    }
                    Text("Confira no mapa. Se faltar ou sobrar alguma, toque nela ou use Ajustes → Montar trechos.", fontSize = 12.5.sp, color = RV.TextoSuave)
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.fecharLeitura(); verNoMapa() }) { Text("Ver no mapa", fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { viewModel.desfazerLeitura() }) { Text("Desfazer") } }
        )
        else -> AlertDialog(
            onDismissRequest = { viewModel.fecharLeitura() },
            title = { Text("Não deu para ler a folha", fontWeight = FontWeight.Bold) },
            text = { Text(l.erro ?: "", fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = { viewModel.fecharLeitura(); viewModel.iniciarMontagem(); verNoMapa() }) { Text("Marcar à mão", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { viewModel.fecharLeitura() }) { Text("Fechar") } }
        )
    }
}
