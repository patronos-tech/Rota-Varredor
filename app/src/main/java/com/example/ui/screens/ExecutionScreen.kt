package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SetorEntity
import com.example.model.*
import com.example.service.Geo
import com.example.service.RouteEngine
import com.example.service.pontos
import com.example.ui.components.*
import com.example.viewmodel.RotaVarredorViewModel
import kotlinx.coroutines.delay

private val Verde = Color(0xFF059669)
private val Azul = Color(0xFF0284C7)
private val Laranja = Color(0xFFEA580C)

fun metrosTexto(m: Double): String =
    if (m >= 1000) "%.1f km".format(m / 1000).replace('.', ',') else "${m.toInt()} m"

fun minutosTexto(min: Long): String = if (min >= 60) "${min / 60} h ${"%02d".format(min % 60)}" else "$min min"

@Composable
fun ExecutionScreen(
    viewModel: RotaVarredorViewModel,
    onIrParaSetor: () -> Unit,
    modifier: Modifier = Modifier
) {
    val setor by viewModel.setorAtivo.collectAsState()
    val trechos by viewModel.trechos.collectAsState()
    val posicao by viewModel.posicaoAtual.collectAsState()
    val modo by viewModel.modoMapa.collectAsState()
    val montagem by viewModel.montagem.collectAsState()
    val execucao by viewModel.execucao.collectAsState()
    val plano by viewModel.plano.collectAsState()
    val resultado by viewModel.resultado.collectAsState()

    var seguir by remember { mutableStateOf(true) }
    var enquadrar by remember { mutableIntStateOf(0) }
    var folhaAberta by remember { mutableStateOf<Int?>(null) }

    // Tela fica ligada durante a varrição
    val view = LocalView.current
    DisposableEffect(execucao != null) {
        view.keepScreenOn = execucao != null
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(execucao?.setorId) { if (execucao != null) seguir = true }

    val s = setor
    val atual = execucao?.let { viewModel.passadaAtual(it) }
    val destaque = atual?.let { viewModel.pontosOrientados(it.first, it.second) }
    val pos = posicao
    val guia: List<Ponto>? = when {
        execucao == null || pos == null || s == null -> null
        execucao?.fase == FaseExecucao.VOLTANDO || atual == null -> listOf(Ponto(pos.lat, pos.lon), viewModel.devolucao(s))
        execucao?.fase == FaseExecucao.INDO && destaque != null -> listOf(Ponto(pos.lat, pos.lon), destaque.first())
        else -> null
    }
    val ordem = remember(plano, execucao) {
        val seq = execucao?.plano ?: plano?.passadas ?: emptyList()
        val m = LinkedHashMap<String, Int>()
        seq.forEachIndexed { i, p -> if (!m.containsKey(p.trechoId)) m[p.trechoId] = i + 1 }
        m
    }

    val dados = DadosMapa(
        setor = s,
        trechos = trechos,
        ordem = ordem,
        carrinho = s?.let { viewModel.carrinho(it) },
        devolucao = s?.let { viewModel.devolucao(it) },
        destaque = destaque,
        guia = guia,
        posicao = pos,
        montagem = montagem,
        modo = modo,
        seguir = execucao != null && seguir,
        enquadrar = enquadrar + trechos.size * 1000
    )

    val alturaMaxPainel = (LocalConfiguration.current.screenHeightDp * 0.56f).dp

    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            OsmMapa(
                dados = dados,
                onToque = { viewModel.toqueNoMapa(it) },
                onArrastou = { if (execucao != null) seguir = false },
                modifier = Modifier.fillMaxSize()
            )
            // Botões por cima do mapa
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when {
                    execucao != null -> BotaoMapa(if (seguir) "Seguindo você" else "Centralizar em mim", Icons.Filled.MyLocation) { seguir = true }
                    modo == ModoMapa.MONTAR -> {
                        EtiquetaMapa("Montando trechos")
                        s?.let { st -> folhasDoSetor(st.folhas).firstOrNull()?.let { f -> BotaoMapa("Ver folha", Icons.Filled.Image) { folhaAberta = f } } }
                    }
                    modo == ModoMapa.CARRINHO -> EtiquetaMapa("Toque onde você PEGA o carrinho")
                    modo == ModoMapa.DEVOLUCAO -> EtiquetaMapa("Toque onde você ENTREGA o carrinho")
                    else -> BotaoMapa("Ver setor inteiro", Icons.Filled.Map) { enquadrar++ }
                }
            }
            Text(
                "© OpenStreetMap",
                fontSize = 10.sp,
                color = Color(0xFF334155),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .background(Color.White.copy(alpha = 0.7f))
                    .padding(horizontal = 4.dp)
            )
        }

        Surface(
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
            shadowElevation = 12.dp,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = alturaMaxPainel)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when {
                    execucao != null && s != null -> PainelExecucao(viewModel, s)
                    modo == ModoMapa.MONTAR -> PainelMontagem(viewModel, trechos.size)
                    modo == ModoMapa.CARRINHO || modo == ModoMapa.DEVOLUCAO -> {
                        Text(
                            if (modo == ModoMapa.CARRINHO) "Toque no mapa no lugar exato onde você pega o carrinho."
                            else "Toque no mapa no lugar onde você entrega o carrinho.",
                            fontSize = 16.sp
                        )
                        OutlinedButton(onClick = { viewModel.cancelarModo() }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Cancelar") }
                    }
                    s == null -> Text("Carregando setores…")
                    trechos.isEmpty() -> PainelSemTrechos(viewModel, s, onIrParaSetor) { folhaAberta = it }
                    else -> PainelPlano(viewModel, s, plano) { folhaAberta = it }
                }
            }
        }
    }

    folhaAberta?.let { FolhaDialog(it) { folhaAberta = null } }

    resultado?.let { h ->
        AlertDialog(
            onDismissRequest = { viewModel.fecharResultado() },
            icon = { Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Verde) },
            title = { Text(if (h.trechosCompletados >= h.totalTrechos) "Setor concluído!" else "Varrição encerrada") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Tempo trabalhando: ${minutosTexto(h.tempoTotalSegundos / 60)}")
                    Text("Andado: ${metrosTexto(h.distanciaTotalMetros)}")
                    Text("Lados varridos: ${h.trechosCompletados} de ${h.totalTrechos}")
                    if (h.totalPausas > 0) Text("Pausas: ${h.totalPausas}")
                }
            },
            confirmButton = { Button(onClick = { viewModel.fecharResultado() }) { Text("OK") } }
        )
    }
}

@Composable
private fun BotaoMapa(texto: String, icone: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = Color.White,
        shadowElevation = 4.dp
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icone, contentDescription = null, tint = Color(0xFF0F172A), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(texto, color = Color(0xFF0F172A), fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
    }
}

@Composable
private fun EtiquetaMapa(texto: String) {
    Surface(shape = RoundedCornerShape(22.dp), color = Color(0xEE0F172A)) {
        Text(texto, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
    }
}

@Composable
private fun Numero(valor: String, rotulo: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .padding(10.dp)
    ) {
        Text(valor, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        Text(rotulo, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BotaoGrande(texto: String, cor: Color, icone: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = cor),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
    ) {
        Icon(icone, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(texto, fontWeight = FontWeight.Bold, fontSize = 17.sp)
    }
}

/* ---------- Antes de começar: resumo da rota ---------- */
@Composable
private fun PainelPlano(viewModel: RotaVarredorViewModel, s: SetorEntity, plano: PlanoRota?, abrirFolha: (Int) -> Unit) {
    val calculando by viewModel.calculando.collectAsState()
    val posicao by viewModel.posicaoAtual.collectAsState()
    Text("Rota do dia · ${s.codigo}", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
    if (plano == null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 3.dp)
            Spacer(Modifier.width(10.dp))
            Text("Calculando a melhor ordem…")
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Numero(metrosTexto(plano.metrosVarrendo), "varrendo", Modifier.weight(1f))
            Numero(metrosTexto(plano.metrosVazio), "sem varrer", Modifier.weight(1f))
            Numero("~" + minutosTexto(plano.minutos.toLong()), "no total", Modifier.weight(1f))
        }
        Text(
            "Sai do carrinho (C), faz os números na ordem e volta para entregar. A ordem foi pensada para empurrar menos o carrinho e evitar subida sem precisar.",
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (!s.carrinhoConfirmado) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF7E6))) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("O ponto do carrinho ainda é aproximado.", fontWeight = FontWeight.Bold, color = Color(0xFF7C2D12))
                Text("Quando estiver no carrinho, toque abaixo para a rota ficar certa.", fontSize = 14.sp, color = Color(0xFF7C2D12))
                OutlinedButton(onClick = { viewModel.carrinhoAqui() }, enabled = posicao != null, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.ShoppingCart, contentDescription = null); Spacer(Modifier.width(6.dp))
                    Text(if (posicao != null) "Estou no carrinho agora" else "Esperando GPS…")
                }
            }
        }
    }
    BotaoGrande(if (calculando) "CALCULANDO…" else "COMEÇAR VARRIÇÃO", Verde, Icons.Filled.PlayArrow, enabled = !calculando) { viewModel.iniciarRota() }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { viewModel.iniciarMontagem() }, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Trechos")
        }
        folhasDoSetor(s.folhas).firstOrNull()?.let { f ->
            OutlinedButton(onClick = { abrirFolha(f) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Folha")
            }
        }
    }
}

/* ---------- Setor ainda sem ruas ---------- */
@Composable
private fun PainelSemTrechos(viewModel: RotaVarredorViewModel, s: SetorEntity, onIrParaSetor: () -> Unit, abrirFolha: (Int) -> Unit) {
    Text("${s.codigo}: falta marcar as ruas", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
    Text(
        "Olhe a folha da Prefeitura e marque aqui cada rua que tem a linha azul com bolinhas: toque no começo e no fim de cada uma. O app acha o nome e o desenho da rua sozinho. Só precisa fazer uma vez — depois dá para mandar para os colegas.",
        fontSize = 15.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    BotaoGrande("MONTAR TRECHOS", Laranja, Icons.Filled.Edit) { viewModel.iniciarMontagem() }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        folhasDoSetor(s.folhas).firstOrNull()?.let { f ->
            OutlinedButton(onClick = { abrirFolha(f) }, modifier = Modifier.weight(1f)) { Text("Ver folha") }
        }
        OutlinedButton(onClick = onIrParaSetor, modifier = Modifier.weight(1f)) { Text("Importar de colega") }
    }
}

/* ---------- Montar trechos ---------- */
@Composable
private fun PainelMontagem(viewModel: RotaVarredorViewModel, total: Int) {
    val m by viewModel.montagem.collectAsState()
    var nome by remember(m.caminho) { mutableStateOf(m.nome ?: "") }
    var buscaAberta by remember { mutableStateOf(false) }
    val porNome = m.ruaEscolhida != null
    when {
        m.caminho != null && !m.buscando -> {
            OutlinedTextField(value = nome, onValueChange = { nome = it }, label = { Text("Nome da rua") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(
                metrosTexto(Geo.comprimento(m.caminho!!)) + if (m.reto) " · não achei a rua no mapa, ficou em linha reta" else "",
                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { viewModel.salvarTrechoMontado(nome, 2) }, colors = ButtonDefaults.buttonColors(containerColor = Laranja), modifier = Modifier.weight(1f).height(54.dp)) {
                    Text("Salvar · 2 lados", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = { viewModel.salvarTrechoMontado(nome, 1) }, modifier = Modifier.weight(1f).height(54.dp)) { Text("Só 1 lado") }
            }
        }
        m.buscando -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 3.dp)
                Spacer(Modifier.width(10.dp))
                Text("Seguindo o desenho da rua…", fontSize = 16.sp)
            }
        }
        porNome -> {
            Text(m.nome ?: "", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                if (m.a == null) "Toque no COMEÇO do trecho em cima da rua destacada (azul claro), ou use a rua inteira."
                else "Agora toque no FIM do trecho na rua destacada.",
                fontSize = 15.sp
            )
            Button(onClick = { viewModel.usarRuaInteira() }, colors = ButtonDefaults.buttonColors(containerColor = Laranja), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Usar a rua inteira", fontWeight = FontWeight.Bold)
            }
        }
        m.a == null -> {
            Text("Novo trecho", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text("Digite o nome da rua que está na folha, ou toque no COMEÇO do trecho direto no mapa.", fontSize = 15.sp)
        }
        else -> {
            Text(m.nome ?: "Procurando o nome da rua…", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text("Agora toque no FIM do trecho, nesta mesma rua.", fontSize = 16.sp)
        }
    }
    if (m.caminho == null && !m.buscando) {
        FilledTonalButton(onClick = { buscaAberta = true; viewModel.carregarRuasDaRegiao() }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Icon(Icons.Filled.Search, contentDescription = null); Spacer(Modifier.width(8.dp))
            Text(if (porNome) "Escolher outra rua" else "Digitar nome da rua", fontWeight = FontWeight.Bold)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { viewModel.refazerMontagem() }, modifier = Modifier.weight(1f)) { Text("Refazer") }
        Button(onClick = { viewModel.concluirMontagem() }, modifier = Modifier.weight(1f)) { Text("Concluir ($total)") }
    }
    if (buscaAberta) BuscaRuaDialog(viewModel) { buscaAberta = false }
}

/** Procurar a rua pelo nome (sem precisar de acento nem de "Rua"). */
@Composable
private fun BuscaRuaDialog(viewModel: RotaVarredorViewModel, onFechar: () -> Unit) {
    val ruas by viewModel.ruasRegiao.collectAsState()
    val carregando by viewModel.carregandoRuas.collectAsState()
    var texto by remember { mutableStateOf("") }
    val achadas = remember(texto, ruas) { viewModel.buscarRuas(texto) }
    AlertDialog(
        onDismissRequest = onFechar,
        title = { Text("Qual rua?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = texto, onValueChange = { texto = it },
                    label = { Text("Nome da rua (ex.: caraguata)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                when {
                    carregando -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp)); Text("Baixando as ruas da região…", fontSize = 14.sp)
                    }
                    ruas == null -> TextButton(onClick = { viewModel.carregarRuasDaRegiao() }) { Text("Sem internet? Tentar de novo") }
                    texto.trim().length < 2 -> Text("Digite pelo menos 2 letras.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    achadas.isEmpty() -> Text("Nenhuma rua com esse nome perto do setor.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    achadas.forEach { r ->
                        Surface(
                            onClick = { viewModel.escolherRua(r); onFechar() },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(r.nome, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(metrosTexto(r.ways.sumOf { Geo.comprimento(it) }) + " no mapa", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onFechar) { Text("Fechar") } }
    )
}

/* ---------- Durante a varrição ---------- */
@Composable
private fun PainelExecucao(viewModel: RotaVarredorViewModel, s: SetorEntity) {
    val ex = viewModel.execucao.collectAsState().value ?: return
    val aviso by viewModel.aviso.collectAsState()
    val emPausa by viewModel.emPausa.collectAsState()
    val simulador by viewModel.modoSimulador.collectAsState()
    val trechos by viewModel.trechos.collectAsState()
    val posicao by viewModel.posicaoAtual.collectAsState()

    var modalOcorrencia by remember { mutableStateOf(false) }
    var modalPausa by remember { mutableStateOf(false) }
    var dialogoPular by remember { mutableStateOf(false) }
    var dialogoEncerrar by remember { mutableStateOf(false) }

    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000); agora = System.currentTimeMillis()
        }
    }

    val atual = viewModel.passadaAtual(ex)
    val voltando = ex.fase == FaseExecucao.VOLTANDO || atual == null

    AvisoBanner(if (emPausa) AvisoGps(StatusGpsAlerta.CINZA, "EM PAUSA", "Toque em Retomar para continuar.") else aviso)

    // Cartão principal (cockpit)
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val rumo = when {
                    voltando && posicao != null -> Geo.rumo(Ponto(posicao!!.lat, posicao!!.lon), viewModel.devolucao(s))
                    atual != null -> {
                        val pts = viewModel.pontosOrientados(atual.first, atual.second)
                        val p = posicao
                        if (ex.fase == FaseExecucao.INDO && p != null) Geo.rumo(Ponto(p.lat, p.lon), pts.first())
                        else if (p != null) Geo.rumoNoAvanco(pts, Geo.projetar(Ponto(p.lat, p.lon), pts).avanco)
                        else Geo.rumo(pts.first(), pts.last())
                    }
                    else -> 0.0
                }
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .background(Color(0xFF0F172A), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Navigation, contentDescription = "Sentido", tint = Color(0xFFF59E0B), modifier = Modifier.size(38.dp).rotate(rumo.toFloat()))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    if (voltando) {
                        Text("Entregar o carrinho", fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
                        Text(s.pontoDevolucaoNome, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        val (p, t) = atual!!
                        Text(t.nomeRua, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 24.sp)
                        Text(
                            if (t.lados.coerceIn(1, 2) == 1) "Só 1 lado (o marcado na folha) · ${metrosTexto(Geo.comprimento(t.pontos()))}"
                            else "Sarjeta à sua ${RouteEngine.ladoDaMao(p.lado, p.dir).uppercase()} · ${if (p.lado == 0) "1º" else "2º"} lado · ${metrosTexto(Geo.comprimento(t.pontos()))}",
                            fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            LinearProgressIndicator(
                progress = { if (ex.plano.isEmpty()) 1f else ex.indice.toFloat() / ex.plano.size },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = Verde
            )
            val decorrido = (agora - ex.inicio) / 60000
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Lado ${minOf(ex.indice + 1, ex.plano.size)} de ${ex.plano.size}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("${minutosTexto(decorrido)} · ${metrosTexto(ex.metros)}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ex.plano.getOrNull(ex.indice + 1)?.let { prox ->
                trechos.find { it.id == prox.trechoId }?.let { Text("Depois: ${it.nomeRua}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }

    if (voltando) {
        BotaoGrande("ENTREGUEI O CARRINHO", Verde, Icons.Filled.Check) { viewModel.encerrarRota(true) }
    } else {
        BotaoGrande("TERMINEI ESTE LADO", Verde, Icons.Filled.Check) { viewModel.concluirPassada(false) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { if (emPausa) viewModel.alternarPausa() else modalPausa = true }, modifier = Modifier.weight(1f).height(48.dp)) {
            Icon(if (emPausa) Icons.Filled.PlayArrow else Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp)); Text(if (emPausa) "Retomar" else "Pausa", fontSize = 13.sp)
        }
        OutlinedButton(onClick = { modalOcorrencia = true }, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error), modifier = Modifier.weight(1f).height(48.dp)) {
            Icon(Icons.Filled.ReportProblem, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp)); Text("Problema", fontSize = 13.sp)
        }
        if (!voltando) {
            OutlinedButton(onClick = { dialogoPular = true }, modifier = Modifier.weight(1f).height(48.dp)) {
                Icon(Icons.Filled.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp)); Text("Pular", fontSize = 13.sp)
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { viewModel.refazerRota() }, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Refazer rota", fontSize = 13.sp)
        }
        OutlinedButton(onClick = { dialogoEncerrar = true }, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error), modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Encerrar", fontSize = 13.sp)
        }
    }

    if (simulador) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF7E6))) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Modo teste: mova sua posição", fontWeight = FontWeight.Bold, color = Color(0xFF7C2D12))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = { viewModel.simularIrAoComeco() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) { Text("Ir ao começo", fontSize = 12.sp, textAlign = TextAlign.Center) }
                    FilledTonalButton(onClick = { viewModel.simularAvancar() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) { Text("Andar ⅓", fontSize = 12.sp) }
                    FilledTonalButton(onClick = { viewModel.simularDesvio() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) { Text("Sair da rua", fontSize = 12.sp, textAlign = TextAlign.Center) }
                }
            }
        }
    }

    ModalOcorrencia(visivel = modalOcorrencia, onRegistrar = { tipo, obs -> viewModel.registrarOcorrencia(tipo, obs) }, onFechar = { modalOcorrencia = false })
    ModalPausa(visivel = modalPausa, onIniciarPausa = { motivo, obs -> viewModel.alternarPausa(motivo, obs); modalPausa = false }, onFechar = { modalPausa = false })

    if (dialogoPular) {
        AlertDialog(
            onDismissRequest = { dialogoPular = false },
            title = { Text("Por que não dá para varrer?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Rua bloqueada / obra", "Carro estacionado em cima", "Chuva forte", "Risco à segurança", "Outro motivo").forEach { motivo ->
                        OutlinedButton(onClick = { viewModel.pularPassada(motivo); dialogoPular = false }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text(motivo) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { dialogoPular = false }) { Text("Cancelar") } }
        )
    }
    if (dialogoEncerrar) {
        AlertDialog(
            onDismissRequest = { dialogoEncerrar = false },
            title = { Text("Encerrar a varrição?") },
            text = { Text("O que você já fez fica salvo nas métricas.") },
            confirmButton = { Button(onClick = { dialogoEncerrar = false; viewModel.encerrarRota(false) }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Encerrar") } },
            dismissButton = { TextButton(onClick = { dialogoEncerrar = false }) { Text("Voltar") } }
        )
    }
}

/** Faixa colorida de aviso (verde / amarelo / vermelho), no estilo do app antigo. */
@Composable
fun AvisoBanner(aviso: AvisoGps) {
    val cor by animateColorAsState(
        when (aviso.status) {
            StatusGpsAlerta.VERDE -> Verde
            StatusGpsAlerta.AMARELO -> Color(0xFFD97706)
            StatusGpsAlerta.VERMELHO -> Color(0xFFDC2626)
            StatusGpsAlerta.CINZA -> Color(0xFF475569)
        },
        label = "cor_aviso"
    )
    val icone = when (aviso.status) {
        StatusGpsAlerta.VERDE -> Icons.Filled.CheckCircle
        StatusGpsAlerta.AMARELO -> Icons.Filled.NearMe
        StatusGpsAlerta.VERMELHO -> Icons.Filled.Warning
        StatusGpsAlerta.CINZA -> Icons.Filled.GpsFixed
    }
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = cor)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).background(Color.White.copy(alpha = 0.25f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(icone, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(aviso.titulo, color = Color.White, fontWeight = FontWeight.Black, fontSize = 17.sp)
                Text(aviso.detalhe, color = Color.White.copy(alpha = 0.92f), fontSize = 13.sp, lineHeight = 16.sp)
            }
            if (aviso.metros > 0 && aviso.status != StatusGpsAlerta.CINZA) {
                Surface(shape = RoundedCornerShape(10.dp), color = Color.Black.copy(alpha = 0.25f)) {
                    Text(metrosTexto(aviso.metros), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                }
            }
        }
    }
}
