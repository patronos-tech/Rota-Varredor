package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SetorEntity
import com.example.model.*
import com.example.service.Geo
import com.example.service.RouteEngine
import com.example.service.pontos
import com.example.ui.components.*
import com.example.ui.theme.RV
import com.example.viewmodel.RotaVarredorViewModel
import kotlinx.coroutines.delay
import java.util.Calendar

fun metrosTexto(m: Double): String =
    if (m >= 1000) "%.1f km".format(m / 1000).replace('.', ',') else "${m.toInt()} m"

fun minutosTexto(min: Long): String = if (min >= 60) "${min / 60}h${"%02d".format(min % 60)}" else "$min min"

fun horaTexto(millis: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = millis }
    return "%dh%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
}

fun turnoTexto(t: Pair<Int, Int>): String {
    fun h(m: Int) = if (m % 60 == 0) "${m / 60}H" else "${m / 60}H${"%02d".format(m % 60)}"
    return "${h(t.first)} ÀS ${h(t.second)}"
}

private val DIAS_CURTOS = listOf("Dom", "Seg", "Ter", "Qua", "Qui", "Sex", "Sáb")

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
        seq.forEach { p -> if (!m.containsKey(p.trechoId)) m[p.trechoId] = m.size + 1 }
        m
    }

    val dados = DadosMapa(
        setor = s, trechos = trechos, ordem = ordem,
        carrinho = s?.let { viewModel.carrinho(it) }, devolucao = s?.let { viewModel.devolucao(it) },
        destaque = destaque, guia = guia, posicao = pos, montagem = montagem, modo = modo,
        seguir = execucao != null && seguir, enquadrar = enquadrar + trechos.size * 1000
    )

    val alturaMaxPainel = (LocalConfiguration.current.screenHeightDp * 0.58f).dp

    Column(modifier = modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            OsmMapa(
                dados = dados,
                onToque = { viewModel.toqueNoMapa(it) },
                onArrastou = { if (execucao != null) seguir = false },
                modifier = Modifier.fillMaxSize()
            )
            Row(Modifier.align(Alignment.TopStart).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    execucao != null -> PilulaMapa(if (seguir) "Seguindo você" else "Centralizar em mim", Icons.Filled.MyLocation) { seguir = true }
                    modo == ModoMapa.MONTAR -> {
                        PilulaMapa("Montando trechos", Icons.Filled.Edit)
                        s?.let { st -> folhasDoSetor(st.folhas).firstOrNull()?.let { f -> PilulaMapa("Folha", Icons.Filled.Image) { folhaAberta = f } } }
                    }
                    modo == ModoMapa.CARRINHO -> PilulaMapa("Toque onde você PEGA o carrinho", Icons.Filled.ShoppingCart)
                    modo == ModoMapa.DEVOLUCAO -> PilulaMapa("Toque onde você ENTREGA o carrinho", Icons.Filled.ShoppingCart)
                    else -> PilulaMapa("Ver setor inteiro", Icons.Filled.Map) { enquadrar++ }
                }
            }
            Text(
                "© OpenStreetMap", fontSize = 9.sp, color = Color(0xFF334155),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 24.dp, end = 6.dp)
                    .background(Color.White.copy(alpha = 0.7f))
                    .padding(horizontal = 4.dp)
            )
        }

        // Painel de baixo: sobe um pouco por cima do mapa
        Column(
            Modifier
                .fillMaxWidth()
                .offset(y = (-18).dp)
                .shadow(16.dp, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(RV.Fundo, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .heightIn(max = alturaMaxPainel)
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(width = 44.dp, height = 5.dp).background(Color(0x4DFFFFFF), RoundedCornerShape(50)))
            }
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when {
                    execucao != null && s != null -> PainelExecucao(viewModel, s) { folhaAberta = it }
                    modo == ModoMapa.MONTAR -> PainelMontagem(viewModel, trechos.size)
                    modo == ModoMapa.CARRINHO || modo == ModoMapa.DEVOLUCAO -> {
                        Text(
                            if (modo == ModoMapa.CARRINHO) "Toque no mapa no lugar exato onde você pega o carrinho."
                            else "Toque no mapa no lugar onde você entrega o carrinho.",
                            fontSize = 16.sp, color = RV.Branco
                        )
                        BotaoContorno("Cancelar", Icons.Filled.Close, Modifier.fillMaxWidth()) { viewModel.cancelarModo() }
                    }
                    s == null -> Text("Carregando setores…", color = RV.Branco)
                    trechos.isEmpty() -> PainelSemTrechos(viewModel, s, onIrParaSetor) { folhaAberta = it }
                    else -> PainelPlano(viewModel, s, plano) { folhaAberta = it }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }

    folhaAberta?.let { FolhaDialog(it) { folhaAberta = null } }

    resultado?.let { h ->
        AlertDialog(
            onDismissRequest = { viewModel.fecharResultado() },
            icon = { IconeCaixa(Icons.Filled.CheckCircle, RV.Branco, RV.Laranja, 54.dp) },
            title = { Text(if (h.trechosCompletados >= h.totalTrechos) "Setor concluído!" else "Varrição encerrada", fontWeight = FontWeight.Bold) },
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumeroRV(minutosTexto(h.tempoTotalSegundos / 60), "trabalhando", modifier = Modifier.weight(1f))
                    NumeroRV(metrosTexto(h.distanciaTotalMetros), "andados", modifier = Modifier.weight(1f))
                    NumeroRV("${h.trechosCompletados}/${h.totalTrechos}", "lados", modifier = Modifier.weight(1f))
                }
            },
            confirmButton = { BotaoLaranja("OK", altura = 50.dp, modifier = Modifier.width(120.dp)) { viewModel.fecharResultado() } }
        )
    }
}

/* ---------- Antes de começar: a rota do dia ---------- */
@Composable
private fun PainelPlano(viewModel: RotaVarredorViewModel, s: SetorEntity, plano: PlanoRota?, abrirFolha: (Int) -> Unit) {
    val calculando by viewModel.calculando.collectAsState()
    val posicao by viewModel.posicaoAtual.collectAsState()
    val trechos by viewModel.trechos.collectAsState()
    val voz by viewModel.vozLigada.collectAsState()
    val turno by viewModel.turno.collectAsState()
    val dias = diasDoSetor(s)
    val hoje = viewModel.diaDeHoje()
    val selo = when {
        dias.contains(hoje) -> "HOJE · ${turnoTexto(turno)}"
        dias.isNotEmpty() -> "PRÓXIMA: " + DIAS_CURTOS[(1..7).map { (hoje + it) % 7 }.first { dias.contains(it) }].uppercase()
        else -> turnoTexto(turno)
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Rota do dia", color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.weight(1f))
        SeloRV(selo)
    }
    if (plano == null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 3.dp, color = RV.Laranja)
            Spacer(Modifier.width(10.dp))
            Text("Calculando a melhor ordem…", color = RV.TextoSuave)
        }
    } else {
        val ruas = trechos.map { it.nomeRua }.distinct().size
        val metrosRua = trechos.sumOf { Geo.comprimento(it.pontos()) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumeroRV(metrosTexto(metrosRua), "de rua · $ruas ruas", Icons.Filled.Straighten, Modifier.weight(1f))
            NumeroRV("${plano.passadas.size}", "lados de sarjeta", Icons.Filled.SwapHoriz, Modifier.weight(1f))
            NumeroRV("~" + minutosTexto(plano.minutos.toLong()), "trabalho sozinho", Icons.Filled.Schedule, Modifier.weight(1f))
        }
    }
    if (!s.carrinhoConfirmado) {
        CartaoRV(padding = 12.dp) {
            TituloCartao(Icons.Filled.ShoppingCart, "Confirme o ponto do carrinho", "Ainda está pelo endereço. Quando estiver nele, toque aqui.")
            Spacer(Modifier.height(10.dp))
            BotaoContorno(
                if (posicao != null) "Estou no carrinho agora" else "Esperando o GPS…", Icons.Filled.MyLocation,
                Modifier.fillMaxWidth(), cor = RV.LaranjaClaro, enabled = posicao != null
            ) { viewModel.carrinhoAqui() }
        }
    }
    BotaoLaranja(if (calculando) "CALCULANDO…" else "COMEÇAR VARRIÇÃO", Icons.Filled.PlayArrow, enabled = !calculando && plano != null) { viewModel.iniciarRota() }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BotaoContorno(if (voz) "Voz ligada" else "Voz desligada", if (voz) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff, Modifier.weight(1f)) { viewModel.alternarVoz(!voz) }
        folhasDoSetor(s.folhas).firstOrNull()?.let { f ->
            BotaoContorno("Ver a folha", Icons.Filled.Description, Modifier.weight(1f)) { abrirFolha(f) }
        }
    }
}

/* ---------- Setor ainda sem ruas ---------- */
@Composable
private fun PainelSemTrechos(viewModel: RotaVarredorViewModel, s: SetorEntity, onIrParaSetor: () -> Unit, abrirFolha: (Int) -> Unit) {
    Text("${s.codigo}: falta marcar as ruas", color = RV.Branco, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Text(
        "Com a folha na mão, toque em Montar trechos e marque cada rua pintada de azul (dá para digitar o nome). Só precisa fazer uma vez — depois dá para mandar para os colegas.",
        fontSize = 14.sp, color = RV.TextoSuave
    )
    BotaoLaranja("MONTAR TRECHOS", Icons.Filled.Edit) { viewModel.iniciarMontagem() }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        folhasDoSetor(s.folhas).firstOrNull()?.let { f -> BotaoContorno("Ver a folha", Icons.Filled.Description, Modifier.weight(1f)) { abrirFolha(f) } }
        BotaoContorno("Importar de colega", Icons.Filled.ContentPaste, Modifier.weight(1f)) { onIrParaSetor() }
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
                fontSize = 13.sp, color = RV.TextoSuave
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotaoLaranja("Salvar · 2 lados", altura = 54.dp, modifier = Modifier.weight(1f)) { viewModel.salvarTrechoMontado(nome, 2) }
                BotaoContorno("Só 1 lado", modifier = Modifier.weight(1f), altura = 54.dp) { viewModel.salvarTrechoMontado(nome, 1) }
            }
        }
        m.buscando -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 3.dp, color = RV.Laranja)
            Spacer(Modifier.width(10.dp))
            Text("Seguindo o desenho da rua…", fontSize = 15.sp, color = RV.Branco)
        }
        porNome -> {
            Text(m.nome ?: "", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = RV.Branco)
            Text(
                if (m.a == null) "Toque no COMEÇO do trecho em cima da rua destacada em laranja, ou use a rua inteira."
                else "Agora toque no FIM do trecho na rua destacada.",
                fontSize = 14.sp, color = RV.TextoSuave
            )
            BotaoLaranja("Usar a rua inteira", Icons.Filled.Timeline, altura = 54.dp) { viewModel.usarRuaInteira() }
        }
        m.a == null -> {
            Text("Novo trecho", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = RV.Branco)
            Text("Digite o nome da rua que está na folha, ou toque no COMEÇO do trecho direto no mapa.", fontSize = 14.sp, color = RV.TextoSuave)
        }
        else -> {
            Text(m.nome ?: "Procurando o nome da rua…", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = RV.Branco)
            Text("Agora toque no FIM do trecho, nesta mesma rua.", fontSize = 14.sp, color = RV.TextoSuave)
        }
    }
    if (m.caminho == null && !m.buscando) {
        BotaoContorno(if (porNome) "Escolher outra rua" else "Digitar nome da rua", Icons.Filled.Search, Modifier.fillMaxWidth(), cor = RV.LaranjaClaro) {
            buscaAberta = true
            viewModel.carregarRuasDaRegiao()
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BotaoContorno("Refazer", Icons.Filled.Undo, Modifier.weight(1f)) { viewModel.refazerMontagem() }
        BotaoContorno("Concluir ($total)", Icons.Filled.Check, Modifier.weight(1f), cor = RV.LaranjaClaro) { viewModel.concluirMontagem() }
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
        title = { Text("Qual rua?", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = texto, onValueChange = { texto = it }, label = { Text("Nome da rua (ex.: caraguata)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                when {
                    carregando -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = RV.Laranja)
                        Spacer(Modifier.width(8.dp))
                        Text("Baixando as ruas da região…", fontSize = 14.sp)
                    }
                    ruas == null -> TextButton(onClick = { viewModel.carregarRuasDaRegiao() }) { Text("Sem internet? Tentar de novo") }
                    texto.trim().length < 2 -> Text("Digite pelo menos 2 letras.", fontSize = 13.sp, color = RV.TextoSuave)
                    achadas.isEmpty() -> Text("Nenhuma rua com esse nome perto do setor.", fontSize = 13.sp, color = RV.TextoSuave)
                }
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    achadas.forEach { r ->
                        CartaoRV(Modifier.padding(vertical = 3.dp), padding = 12.dp, onClick = { viewModel.escolherRua(r); onFechar() }) {
                            Text(r.nome, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = RV.Branco)
                            Text(metrosTexto(r.ways.sumOf { Geo.comprimento(it) }) + " no mapa", fontSize = 12.sp, color = RV.TextoSuave)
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
private fun PainelExecucao(viewModel: RotaVarredorViewModel, s: SetorEntity, abrirFolha: (Int) -> Unit) {
    val ex = viewModel.execucao.collectAsState().value ?: return
    val aviso by viewModel.aviso.collectAsState()
    val emPausa by viewModel.emPausa.collectAsState()
    val simulador by viewModel.modoSimulador.collectAsState()
    val trechos by viewModel.trechos.collectAsState()
    val posicao by viewModel.posicaoAtual.collectAsState()
    val voz by viewModel.vozLigada.collectAsState()

    var modalOcorrencia by remember { mutableStateOf(false) }
    var modalPausa by remember { mutableStateOf(false) }
    var dialogoPular by remember { mutableStateOf(false) }
    var dialogoMais by remember { mutableStateOf(false) }
    var dialogoEncerrar by remember { mutableStateOf(false) }

    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            agora = System.currentTimeMillis()
        }
    }
    val previsao = remember(ex.indice, ex.fase, agora / 60_000) { viewModel.previsao(ex) }
    val minRestantes = previsao.first
    val horaFim = previsao.second
    val fimTurno = remember(agora / 60_000) { viewModel.fimDoTurnoHoje() }
    val passaDoTurno = horaFim > fimTurno && fimTurno > agora

    val atual = viewModel.passadaAtual(ex)
    val voltando = ex.fase == FaseExecucao.VOLTANDO || atual == null

    AvisoBanner(if (emPausa) AvisoGps(StatusGpsAlerta.CINZA, "EM PAUSA", "Toque em Retomar para continuar.") else aviso)

    CartaoRV(padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val p0 = posicao
            val rumo = when {
                voltando && p0 != null -> Geo.rumo(Ponto(p0.lat, p0.lon), viewModel.devolucao(s))
                atual != null -> {
                    val pts = viewModel.pontosOrientados(atual.first, atual.second)
                    if (ex.fase == FaseExecucao.INDO && p0 != null) Geo.rumo(Ponto(p0.lat, p0.lon), pts.first())
                    else if (p0 != null) Geo.rumoNoAvanco(pts, Geo.projetar(Ponto(p0.lat, p0.lon), pts).avanco)
                    else Geo.rumo(pts.first(), pts.last())
                }
                else -> 0.0
            }
            Box(
                Modifier
                    .size(62.dp)
                    .shadow(8.dp, RoundedCornerShape(18.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFFFB923C), RV.LaranjaEscuro)), RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Navigation, contentDescription = "Sentido", tint = RV.Branco, modifier = Modifier.size(38.dp).rotate(rumo.toFloat()))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (voltando || atual == null) {
                    Text("Entregar o carrinho", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = RV.Branco, lineHeight = 24.sp)
                    Text(s.pontoDevolucaoNome, fontSize = 13.sp, color = RV.TextoSuave)
                } else {
                    val p = atual.first
                    val t = atual.second
                    Text(t.nomeRua, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = RV.Branco, lineHeight = 24.sp)
                    val comp = metrosTexto(Geo.comprimento(t.pontos()))
                    if (t.lados.coerceIn(1, 2) == 1) {
                        Text("Só 1 lado (o da folha) · $comp", fontSize = 13.sp, color = RV.TextoSuave)
                    } else {
                        Row {
                            Text("Sarjeta à sua ", fontSize = 13.sp, color = RV.TextoSuave)
                            Text(RouteEngine.ladoDaMao(p.lado, p.dir).uppercase(), fontSize = 13.sp, color = RV.LaranjaClaro, fontWeight = FontWeight.Bold)
                            Text(" · ${if (p.lado == 0) "1º" else "2º"} lado · $comp", fontSize = 13.sp, color = RV.TextoSuave)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        BarraRV(if (ex.plano.isEmpty()) 1f else ex.indice.toFloat() / ex.plano.size)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            Text("Lado ${minOf(ex.indice + 1, ex.plano.size)} de ${ex.plano.size}", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = RV.Branco, modifier = Modifier.weight(1f))
            Text("termina ~${horaTexto(horaFim)}", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = RV.LaranjaClaro)
        }
        if (passaDoTurno) {
            Text(
                "Passa do fim do turno (${horaTexto(fimTurno)}). Faltam ~${minutosTexto(minRestantes.toLong())} de trabalho.",
                fontSize = 12.sp, color = RV.LaranjaClaro, lineHeight = 16.sp, modifier = Modifier.padding(top = 4.dp)
            )
        }
        ex.plano.getOrNull(ex.indice + 1)?.let { prox ->
            trechos.find { it.id == prox.trechoId }?.let {
                Text("Depois: ${it.nomeRua}", fontSize = 12.5.sp, color = RV.TextoSuave, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }

    if (voltando) {
        BotaoLaranja("ENTREGUEI O CARRINHO", Icons.Filled.Check) { viewModel.encerrarRota(true) }
    } else {
        BotaoLaranja("TERMINEI ESTE LADO", Icons.Filled.Check) { viewModel.concluirPassada(false) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BotaoContorno(if (emPausa) "Retomar" else "Pausa", if (emPausa) Icons.Filled.PlayArrow else Icons.Filled.Pause, Modifier.weight(1f)) {
            if (emPausa) viewModel.alternarPausa() else modalPausa = true
        }
        if (!voltando) {
            BotaoContorno("Pular rua", Icons.Filled.SkipNext, Modifier.weight(1f), cor = RV.LaranjaClaro) { dialogoPular = true }
        }
        BotaoContorno("Mais", Icons.Filled.MoreHoriz, Modifier.width(96.dp)) { dialogoMais = true }
    }

    if (simulador) {
        CartaoRV(padding = 12.dp) {
            Text("Modo teste: mova sua posição", fontWeight = FontWeight.Bold, color = RV.LaranjaClaro, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BotaoContorno("Ao começo", modifier = Modifier.weight(1f), altura = 42.dp) { viewModel.simularIrAoComeco() }
                BotaoContorno("Andar ⅓", modifier = Modifier.weight(1f), altura = 42.dp) { viewModel.simularAvancar() }
                BotaoContorno("Sair da rua", modifier = Modifier.weight(1f), altura = 42.dp) { viewModel.simularDesvio() }
            }
        }
    }

    ModalOcorrencia(visivel = modalOcorrencia, onRegistrar = { tipo, obs -> viewModel.registrarOcorrencia(tipo, obs) }, onFechar = { modalOcorrencia = false })
    ModalPausa(visivel = modalPausa, onIniciarPausa = { motivo, obs -> viewModel.alternarPausa(motivo, obs); modalPausa = false }, onFechar = { modalPausa = false })

    if (dialogoPular) {
        AlertDialog(
            onDismissRequest = { dialogoPular = false },
            title = { Text("Por que não dá para varrer?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Rua bloqueada / obra", "Carro estacionado em cima", "Chuva forte", "Risco à segurança", "Outro motivo").forEach { motivo ->
                        BotaoContorno(motivo, modifier = Modifier.fillMaxWidth()) {
                            viewModel.pularPassada(motivo)
                            dialogoPular = false
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { dialogoPular = false }) { Text("Cancelar") } }
        )
    }
    if (dialogoMais) {
        AlertDialog(
            onDismissRequest = { dialogoMais = false },
            title = { Text("Mais opções", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotaoContorno("Relatar um problema na rua", Icons.Filled.ReportProblem, Modifier.fillMaxWidth()) {
                        dialogoMais = false
                        modalOcorrencia = true
                    }
                    BotaoContorno("Refazer a rota daqui", Icons.Filled.Refresh, Modifier.fillMaxWidth()) {
                        dialogoMais = false
                        viewModel.refazerRota()
                    }
                    folhasDoSetor(s.folhas).firstOrNull()?.let { f ->
                        BotaoContorno("Ver a folha da Prefeitura", Icons.Filled.Description, Modifier.fillMaxWidth()) {
                            dialogoMais = false
                            abrirFolha(f)
                        }
                    }
                    BotaoContorno(if (voz) "Desligar a voz" else "Ligar a voz", if (voz) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp, Modifier.fillMaxWidth()) {
                        viewModel.alternarVoz(!voz)
                    }
                    BotaoContorno("Encerrar a varrição", Icons.Filled.Stop, Modifier.fillMaxWidth(), cor = RV.VermelhoClaro) {
                        dialogoMais = false
                        dialogoEncerrar = true
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { dialogoMais = false }) { Text("Fechar") } }
        )
    }
    if (dialogoEncerrar) {
        AlertDialog(
            onDismissRequest = { dialogoEncerrar = false },
            title = { Text("Encerrar a varrição?", fontWeight = FontWeight.Bold) },
            text = { Text("O que você já fez fica salvo no Histórico.") },
            confirmButton = {
                TextButton(onClick = {
                    dialogoEncerrar = false
                    viewModel.encerrarRota(false)
                }) { Text("Encerrar", color = RV.VermelhoClaro, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { dialogoEncerrar = false }) { Text("Voltar") } }
        )
    }
}

/** Aviso do GPS: cartão branco com ícone colorido (verde = certo, laranja = indo, vermelho = fora da rota). */
@Composable
fun AvisoBanner(aviso: AvisoGps) {
    val cor by animateColorAsState(
        when (aviso.status) {
            StatusGpsAlerta.VERDE -> Color(0xFF16A34A)
            StatusGpsAlerta.AMARELO -> RV.LaranjaEscuro
            StatusGpsAlerta.VERMELHO -> Color(0xFFDC2626)
            StatusGpsAlerta.CINZA -> Color(0xFF52705F)
        },
        label = "cor_aviso"
    )
    val icone: ImageVector = when (aviso.status) {
        StatusGpsAlerta.VERDE -> Icons.Filled.CheckCircle
        StatusGpsAlerta.AMARELO -> Icons.Filled.NearMe
        StatusGpsAlerta.VERMELHO -> Icons.Filled.Warning
        StatusGpsAlerta.CINZA -> Icons.Filled.GpsFixed
    }
    Row(
        Modifier
            .fillMaxWidth()
            .shadow(8.dp, RoundedCornerShape(20.dp))
            .background(RV.Branco, RoundedCornerShape(20.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(44.dp).background(cor.copy(alpha = 0.14f), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            Icon(icone, contentDescription = null, tint = cor, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(aviso.titulo, color = cor, fontWeight = FontWeight.Bold, fontSize = 15.sp, letterSpacing = 0.4.sp)
            Text(aviso.detalhe, color = Color(0xFF3D5A4A), fontSize = 12.5.sp, lineHeight = 16.sp)
        }
        if (aviso.metros > 0 && aviso.status != StatusGpsAlerta.CINZA) {
            Box(Modifier.background(RV.Fundo, RoundedCornerShape(11.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text(metrosTexto(aviso.metros), color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
}
