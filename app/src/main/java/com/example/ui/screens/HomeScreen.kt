package com.example.ui.screens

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
}
