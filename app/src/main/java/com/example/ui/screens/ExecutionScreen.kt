package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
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
import com.example.service.ladosPendentes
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
    val ruaTocada by viewModel.ruaTocada.collectAsState()
    val foraHoje by viewModel.foraHoje.collectAsState()
    val aviso by viewModel.aviso.collectAsState()
    val emPausa by viewModel.emPausa.collectAsState()
    val simulador by viewModel.modoSimulador.collectAsState()
    val estiloMapa by viewModel.estiloMapa.collectAsState()
    val cobertura by viewModel.cobertura.collectAsState()
    val online by viewModel.online.collectAsState()
    val ruasGuardadas by viewModel.ruasGuardadas.collectAsState()

    var seguir by remember { mutableStateOf(true) }
    var enquadrar by remember { mutableIntStateOf(0) }
    var folhaAberta by remember { mutableStateOf<String?>(null) }
    var girar by remember { mutableStateOf(false) }
    var zoomMais by remember { mutableIntStateOf(0) }
    var zoomMenos by remember { mutableIntStateOf(0) }
    var centrar by remember { mutableIntStateOf(0) }
    val bussola by rememberBussola()

    // Tela fica ligada durante a varrição
    val view = LocalView.current
    DisposableEffect(execucao != null) {
        view.keepScreenOn = execucao != null
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(execucao?.setorId) { if (execucao != null) seguir = true }

    val s = setor
    val emRota = execucao != null && s != null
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
    val proxima = remember(execucao, trechos) {
        val ex = execucao
        if (ex == null) null else {
            val idAtual = ex.plano.getOrNull(ex.indice)?.trechoId
            ex.plano.drop(ex.indice + 1).firstOrNull { it.trechoId != idAtual }?.let { p -> trechos.find { it.id == p.trechoId }?.pontos() }
        }
    }
    // A bolinha "gruda" na rua quando está a poucos metros dela (o GPS do celular erra uns metros)
    val posMapa = remember(pos, destaque, trechos) { encaixarNaRua(pos, destaque, trechos) }
    val onde = remember(pos, trechos) { pos?.let { viewModel.ondeEstou(it) } }

    val dados = DadosMapa(
        setor = s, trechos = trechos, ordem = ordem,
        carrinho = s?.let { viewModel.carrinho(it) }, devolucao = s?.let { viewModel.devolucao(it) },
        destaque = destaque, guia = guia, posicao = posMapa, montagem = montagem, modo = modo,
        seguir = emRota && seguir, enquadrar = enquadrar + trechos.size * 1000,
        rumoVoce = bussola, girar = girar, proxima = proxima,
        zoomMais = zoomMais, zoomMenos = zoomMenos, centrar = centrar,
        foraHoje = foraHoje,
        atualId = atual?.second?.id,
        estilo = estiloMapa,
        cobertura = cobertura,
        ruasBase = if (!online) ruasGuardadas else null
    )
    // Contagem para a legenda do mapa
    val nFeitas = trechos.count { it.ladosPendentes() == 0 }
    val nPuladas = trechos.count { it.ladosPendentes() > 0 && it.id in foraHoje }
    val nFaltam = trechos.size - nFeitas - nPuladas

    val alturaMaxPainel = (LocalConfiguration.current.screenHeightDp * 0.55f).dp

    Column(modifier = modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            OsmMapa(
                dados = dados,
                onToque = { viewModel.toqueNoMapa(it) },
                onArrastou = { if (execucao != null) seguir = false },
                modifier = Modifier.fillMaxSize()
            )
            // Em cima do mapa: aviso da rota e "você está na rua tal"
            Column(
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 10.dp, end = 74.dp, top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when {
                    emRota -> AvisoCompacto(if (emPausa) AvisoGps(StatusGpsAlerta.CINZA, "EM PAUSA", "Toque em Retomar para continuar.") else aviso)
                    modo == ModoMapa.MONTAR -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PilulaMapa("Montando trechos", Icons.Filled.Edit)
                        s?.let { st -> folhasDoSetor(st.folhas).firstOrNull()?.let { f -> PilulaMapa("Folha", Icons.Filled.Image) { folhaAberta = f } } }
                    }
                    modo == ModoMapa.CARRINHO -> PilulaMapa("Toque onde você PEGA o carrinho", Icons.Filled.ShoppingCart)
                    modo == ModoMapa.DEVOLUCAO -> PilulaMapa("Toque onde você ENTREGA o carrinho", Icons.Filled.ShoppingCart)
                }
                if (modo == ModoMapa.VER) OndeEstou(onde, pos)
                if (simulador) PilulaMapa("MODO TESTE", null)
                if (!online) PilulaMapa(if (ruasGuardadas.isNotEmpty()) "Sem internet · mapa guardado" else "Sem internet", Icons.Filled.CloudOff)
            }
            // Botões do mapa, grandes, do lado direito
            Column(
                Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 10.dp, end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BotaoMapa(Icons.Filled.MyLocation, "Centralizar em mim", ativo = emRota && seguir) {
                    centrar++
                    if (emRota) seguir = true
                }
                BotaoMapa(Icons.Filled.Add, "Aproximar") { zoomMais++ }
                BotaoMapa(Icons.Filled.Remove, "Afastar") { zoomMenos++ }
                if (bussola != null) BotaoMapa(Icons.Filled.Explore, if (girar) "Norte para cima" else "Mapa gira com você", ativo = girar) { girar = !girar }
                BotaoMapa(Icons.Filled.ZoomOutMap, "Ver o setor inteiro") {
                    seguir = false
                    enquadrar++
                }
            }
            Column(Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (simulador && emRota) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PilulaMapa("Ao começo", null) { viewModel.simularIrAoComeco() }
                        PilulaMapa("Andar ⅓", null) { viewModel.simularAvancar() }
                        PilulaMapa("Sair", null) { viewModel.simularDesvio() }
                    }
                }
                // Legenda: o que falta e o que já foi feito, de relance
                if (trechos.isNotEmpty() && modo == ModoMapa.VER) LegendaMapa(nFaltam, nFeitas, nPuladas)
            }
            Text(
                if (estiloMapa == "osm") "© OpenStreetMap" else "© OpenStreetMap © CARTO", fontSize = 9.sp, color = Color(0xFF334155),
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
                .shadow(16.dp, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(RV.Fundo, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .heightIn(max = alturaMaxPainel)
        ) {
            if (emRota && s != null) {
                PainelExecucao(viewModel, s, bussola) { folhaAberta = it }
            } else {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(width = 40.dp, height = 4.dp).background(Color(0x4DFFFFFF), RoundedCornerShape(50)))
                }
                Column(
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when {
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
    }

    folhaAberta?.let { FolhaDialog(it) { folhaAberta = null } }

    // Rua tocada no mapa: terminei, pular ou trazer de volta
    ruaTocada?.let { (t, _) ->
        val fora = t.id in foraHoje
        val feita = t.ladosPendentes() == 0
        AlertDialog(
            onDismissRequest = { viewModel.fecharRuaTocada() },
            title = { Text(t.nomeRua, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).background(Color(if (feita) 0xFF16A34A else if (fora) 0xFF94A3B8 else 0xFFF97316), RoundedCornerShape(50)))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                feita -> "Já varrida hoje"
                                fora -> "Pulada hoje"
                                else -> "Falta varrer"
                            } + " · " + metrosTexto(Geo.comprimento(t.pontos())),
                            color = RV.TextoSuave, fontSize = 14.sp
                        )
                    }
                    when {
                        feita -> BotaoContorno("Ainda falta (desmarcar)", Icons.Filled.Undo, Modifier.fillMaxWidth(), altura = 52.dp) { viewModel.marcarFeita(t, false) }
                        fora -> BotaoLaranja("VOLTAR A FAZER ESTA RUA", Icons.Filled.Undo, altura = 56.dp) { viewModel.foraDeHoje(t, false) }
                        else -> {
                            BotaoVerde("TERMINEI ESTA RUA", Icons.Filled.Check) { viewModel.finalizarRua(t) }
                            BotaoContorno("Pular esta rua hoje", Icons.Filled.SkipNext, Modifier.fillMaxWidth(), cor = RV.LaranjaClaro, altura = 52.dp) { viewModel.foraDeHoje(t, true) }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { viewModel.fecharRuaTocada() }) { Text("Fechar") } }
        )
    }

    resultado?.let { h ->
        AlertDialog(
            onDismissRequest = { viewModel.fecharResultado() },
            icon = { IconeCaixa(Icons.Filled.CheckCircle, RV.Branco, RV.Laranja, 54.dp) },
            title = { Text(if (h.trechosCompletados >= h.totalTrechos) "Setor concluído!" else "Varrição encerrada", fontWeight = FontWeight.Bold) },
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumeroRV(minutosTexto(h.tempoTotalSegundos / 60), "trabalhando", modifier = Modifier.weight(1f))
                    NumeroRV(metrosTexto(h.distanciaTotalMetros), "andados", modifier = Modifier.weight(1f))
                    NumeroRV("${h.trechosCompletados}/${h.totalTrechos}", "feitas", modifier = Modifier.weight(1f))
                }
            },
            confirmButton = { BotaoLaranja("OK", altura = 50.dp, modifier = Modifier.width(120.dp)) { viewModel.fecharResultado() } },
            dismissButton = {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                viewModel.arquivosDoDiario().firstOrNull()?.let { arq ->
                    TextButton(onClick = { enviarArquivo(ctx, arq, "Diário do GPS · Rota Varredor · ${arq.nameWithoutExtension}") }) { Text("Enviar GPS do dia") }
                }
            }
        )
    }
}

/** Gruda a posição na rua quando ela está a poucos metros (a bolinha não fica "dentro das casas"). */
private fun encaixarNaRua(pos: PontoGps?, destaque: List<Ponto>?, trechos: List<com.example.data.TrechoEntity>): PontoGps? {
    if (pos == null) return null
    val p = Ponto(pos.lat, pos.lon)
    val limite = pos.precisaoMetros.toDouble().coerceIn(6.0, 15.0)
    if (destaque != null) {
        val pr = Geo.projetar(p, destaque)
        if (pr.distancia <= limite) return pos.copy(lat = pr.ponto.lat, lon = pr.ponto.lon)
    }
    val melhor = trechos.map { Geo.projetar(p, it.pontos()) }.minByOrNull { it.distancia }
    if (melhor != null && melhor.distancia <= minOf(limite, 10.0)) return pos.copy(lat = melhor.ponto.lat, lon = melhor.ponto.lon)
    return pos
}

/** Botão verde grande (terminei a rua). */
@Composable
private fun BotaoVerde(texto: String, icone: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .shadow(6.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF15803D), Color(0xFF22C55E))))
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icone, contentDescription = null, tint = RV.Branco, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(10.dp))
        Text(texto, color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 16.sp, letterSpacing = 0.3.sp)
    }
}

/** Legenda do mapa com a contagem: laranja = falta, verde = feita, cinza = pulada. */
@Composable
private fun LegendaMapa(faltam: Int, feitas: Int, puladas: Int) {
    Row(
        Modifier
            .shadow(6.dp, RoundedCornerShape(14.dp))
            .background(RV.Branco, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ItemLegenda(Color(0xFFF97316), "Falta $faltam")
        Spacer(Modifier.width(12.dp))
        ItemLegenda(Color(0xFF16A34A), "Feita $feitas")
        if (puladas > 0) {
            Spacer(Modifier.width(12.dp))
            ItemLegenda(Color(0xFF94A3B8), "Pulada $puladas")
        }
    }
}

@Composable
private fun ItemLegenda(cor: Color, texto: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 18.dp, height = 6.dp).background(cor, RoundedCornerShape(50)))
        Spacer(Modifier.width(6.dp))
        Text(texto, color = RV.VerdeTexto, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
    }
}

/** Botão redondo branco por cima do mapa (grande, para usar de luva). */
@Composable
private fun BotaoMapa(icone: ImageVector, descricao: String, ativo: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .size(52.dp)
            .shadow(6.dp, RoundedCornerShape(16.dp))
            .background(if (ativo) RV.Laranja else RV.Branco, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icone, contentDescription = descricao, tint = if (ativo) RV.Branco else RV.Fundo, modifier = Modifier.size(28.dp))
    }
}

/** "Você está na Rua X", com a precisão do GPS. */
@Composable
private fun OndeEstou(onde: Pair<String, String?>?, pos: PontoGps?) {
    val prec = pos?.precisaoMetros?.toInt()
    val corGps = when {
        prec == null -> Color(0xFF94A3B8)
        prec <= 10 -> Color(0xFF16A34A)
        prec <= 25 -> RV.LaranjaEscuro
        else -> Color(0xFFDC2626)
    }
    Row(
        Modifier
            .shadow(6.dp, RoundedCornerShape(16.dp))
            .background(RV.Branco, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Place, contentDescription = null, tint = RV.Laranja, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(
                when {
                    pos == null -> "Procurando o GPS…"
                    onde == null -> "Sem ruas no setor"
                    onde.first.startsWith("Fora") -> onde.first
                    else -> "Você está na ${onde.first}"
                },
                color = RV.VerdeTexto, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, lineHeight = 17.sp
            )
            onde?.second?.let { Text(it, color = Color(0xFF52705F), fontSize = 12.sp, maxLines = 1) }
        }
        if (prec != null) {
            Spacer(Modifier.width(8.dp))
            Box(Modifier.background(corGps.copy(alpha = 0.14f), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                Text("GPS ±$prec m", color = corGps, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
        }
    }
}

/** Aviso da rota numa faixa só (verde = certo, laranja = indo, vermelho = fora). */
@Composable
private fun AvisoCompacto(aviso: AvisoGps) {
    val cor = when (aviso.status) {
        StatusGpsAlerta.VERDE -> Color(0xFF16A34A)
        StatusGpsAlerta.AMARELO -> RV.LaranjaEscuro
        StatusGpsAlerta.VERMELHO -> Color(0xFFDC2626)
        StatusGpsAlerta.CINZA -> Color(0xFF52705F)
    }
    val icone: ImageVector = when (aviso.status) {
        StatusGpsAlerta.VERDE -> Icons.Filled.CheckCircle
        StatusGpsAlerta.AMARELO -> Icons.Filled.NearMe
        StatusGpsAlerta.VERMELHO -> Icons.Filled.Warning
        StatusGpsAlerta.CINZA -> Icons.Filled.GpsFixed
    }
    Row(
        Modifier
            .shadow(6.dp, RoundedCornerShape(16.dp))
            .background(cor, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icone, contentDescription = null, tint = RV.Branco, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(aviso.titulo, color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1)
            Text(aviso.detalhe, color = Color(0xE6FFFFFF), fontSize = 11.5.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (aviso.metros > 0 && aviso.status != StatusGpsAlerta.CINZA) {
            Spacer(Modifier.width(8.dp))
            Text(metrosTexto(aviso.metros), color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
    }
}

/* ---------- Antes de começar: a rota do dia ---------- */
@Composable
private fun PainelPlano(viewModel: RotaVarredorViewModel, s: SetorEntity, plano: PlanoRota?, abrirFolha: (String) -> Unit) {
    val calculando by viewModel.calculando.collectAsState()
    val posicao by viewModel.posicaoAtual.collectAsState()
    val trechos by viewModel.trechos.collectAsState()
    val voz by viewModel.vozLigada.collectAsState()
    val turno by viewModel.turno.collectAsState()
    val porRua by viewModel.porRua.collectAsState()
    val foraHoje by viewModel.foraHoje.collectAsState()
    val modoLivre by viewModel.modoLivre.collectAsState()
    val dias = diasDoSetor(s)
    val hoje = viewModel.diaDeHoje()
    val selo = when {
        dias.contains(hoje) -> "HOJE · ${turnoTexto(turno)}"
        dias.isNotEmpty() -> "PRÓXIMA: " + DIAS_CURTOS[(1..7).map { (hoje + it) % 7 }.first { dias.contains(it) }].uppercase()
        else -> turnoTexto(turno)
    }

    var detalhes by remember { mutableStateOf(false) }
    val fimPrevisto = remember(plano?.minutos, turno) {
        plano?.let { p ->
            // Se hoje é dia do setor e ainda não passou do início do turno, conta a partir do início do turno
            val agora = System.currentTimeMillis()
            val cal = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, turno.first / 60); set(java.util.Calendar.MINUTE, turno.first % 60)
                set(java.util.Calendar.SECOND, 0)
            }
            maxOf(agora, if (dias.contains(hoje)) cal.timeInMillis else agora) + p.minutos * 60_000L
        }
    }

    // Resumo numa linha + botão grande. O resto fica em "Detalhes" (o mapa precisa de espaço)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Rota de hoje · ${s.codigo.takeLast(4)}", color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1)
            Text(
                when {
                    plano == null -> "Calculando a melhor ordem…"
                    else -> "${plano.passadas.map { it.trechoId }.distinct().size} ruas · ~${minutosTexto(plano.minutos.toLong())}" +
                        (fimPrevisto?.let { " · termina ~${horaTexto(it)}" } ?: "") +
                        (if (foraHoje.isNotEmpty()) " · ${foraHoje.size} pulada${if (foraHoje.size > 1) "s" else ""}" else "")
                },
                color = RV.TextoSuave, fontSize = 12.5.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        SeloRV(selo)
    }
    if (!s.carrinhoConfirmado) {
        BotaoContorno(
            if (posicao != null) "Confirmar o carrinho: estou nele" else "Esperando o GPS para o carrinho…", Icons.Filled.ShoppingCart,
            Modifier.fillMaxWidth(), cor = RV.LaranjaClaro, altura = 44.dp, enabled = posicao != null
        ) { viewModel.carrinhoAqui() }
    }
    BotaoLaranja(if (calculando) "CALCULANDO…" else "COMEÇAR VARRIÇÃO", Icons.Filled.PlayArrow, altura = 56.dp, enabled = !calculando && plano != null) { viewModel.iniciarRota() }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { detalhes = !detalhes }.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(if (detalhes) "Menos detalhes" else "Detalhes, voz e folha", color = RV.TextoSuave, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Icon(if (detalhes) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp, contentDescription = null, tint = RV.TextoSuave, modifier = Modifier.size(20.dp))
    }
    if (detalhes) {
        if (plano != null) {
            val ruas = trechos.map { it.nomeRua }.distinct().size
            val metrosRua = trechos.sumOf { Geo.comprimento(it.pontos()) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumeroRV(metrosTexto(metrosRua), "de rua · $ruas ruas", Icons.Filled.Straighten, Modifier.weight(1f))
                NumeroRV("~" + minutosTexto(plano.minutos.toLong()), if (porRua) "2 lados juntos" else "trabalho sozinho", Icons.Filled.Schedule, Modifier.weight(1f))
            }
        }
        Text("Próxima rua:", color = RV.Branco, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EscolhaLados("Por onde eu ando", modoLivre, Modifier.weight(1f)) { viewModel.alternarModoLivre(true) }
            EscolhaLados("Ordem do app", !modoLivre, Modifier.weight(1f)) { viewModel.alternarModoLivre(false) }
        }
        Text(
            if (modoLivre) "O GPS vê por onde vocês varrem: a rua só fica verde quando passarem por ela toda, e a próxima é a mais perto no sentido em que vão."
            else "O app segue a ordem dos números, começando perto do carrinho. A rua só fica verde quando passarem por ela toda.",
            color = RV.TextoSuave, fontSize = 12.5.sp, lineHeight = 16.sp
        )
        if (foraHoje.isNotEmpty()) {
            BotaoContorno("Trazer de volta as ${foraHoje.size} puladas", Icons.Filled.Undo, Modifier.fillMaxWidth(), cor = RV.LaranjaClaro, altura = 44.dp) { viewModel.trazerTodasDeVolta() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotaoContorno(if (voz) "Voz ligada" else "Voz desligada", if (voz) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff, Modifier.weight(1f), altura = 44.dp) { viewModel.alternarVoz(!voz) }
            folhasDoSetor(s.folhas).firstOrNull()?.let { f ->
                BotaoContorno("Ver a folha", Icons.Filled.Description, Modifier.weight(1f), altura = 44.dp) { abrirFolha(f) }
            }
        }
    }
}

/* ---------- Setor ainda sem ruas ---------- */
@Composable
private fun PainelSemTrechos(viewModel: RotaVarredorViewModel, s: SetorEntity, onIrParaSetor: () -> Unit, abrirFolha: (String) -> Unit) {
    val posicao by viewModel.posicaoAtual.collectAsState()
    Text("${s.codigo}: falta marcar as ruas", color = RV.Branco, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Text(
        "Só precisa fazer uma vez. Depois o app calcula sozinho o melhor percurso, começando perto do carrinho.",
        fontSize = 14.sp, color = RV.TextoSuave
    )
    // 1. Carrinho
    CartaoRV(padding = 12.dp) {
        TituloCartao(Icons.Filled.ShoppingCart, "1. Onde pega o carrinho", s.pontoRetiradaNome) {
            if (s.carrinhoConfirmado) SeloRV("OK", Color(0x2E22C55E), RV.VerdeMenta)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotaoContorno(if (posicao != null) "Estou nele" else "Sem GPS", Icons.Filled.MyLocation, Modifier.weight(1f), altura = 44.dp, enabled = posicao != null) { viewModel.carrinhoAqui() }
            BotaoContorno("Marcar no mapa", Icons.Filled.Place, Modifier.weight(1f), altura = 44.dp) { viewModel.marcarCarrinhoNoMapa() }
        }
    }
    // 2. Ruas
    val temFolha = folhasDoSetor(s.folhas).isNotEmpty()
    CartaoRV(padding = 12.dp) {
        TituloCartao(Icons.Filled.Edit, "2. As ruas do setor", if (temFolha) "O app lê as ruas destacadas na foto da folha" else "Ponha a foto da folha na aba Setor, ou marque à mão")
        Spacer(Modifier.height(10.dp))
        if (temFolha) {
            BotaoLaranja("LER AS RUAS DA FOTO", Icons.Filled.Search, altura = 52.dp) { viewModel.lerFolha() }
            Spacer(Modifier.height(8.dp))
            BotaoContorno("Marcar à mão no mapa", Icons.Filled.Edit, Modifier.fillMaxWidth(), altura = 44.dp) { viewModel.iniciarMontagem() }
        } else {
            BotaoLaranja("PÔR A FOTO DA FOLHA", Icons.Filled.AddPhotoAlternate, altura = 52.dp) { onIrParaSetor() }
            Spacer(Modifier.height(8.dp))
            BotaoContorno("Marcar à mão no mapa", Icons.Filled.Edit, Modifier.fillMaxWidth(), altura = 44.dp) { viewModel.iniciarMontagem() }
        }
    }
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

/* ---------- Durante a varrição: painel pequeno, o mapa fica grande ---------- */
@Composable
private fun PainelExecucao(viewModel: RotaVarredorViewModel, s: SetorEntity, bussola: Float?, abrirFolha: (String) -> Unit) {
    val ex = viewModel.execucao.collectAsState().value ?: return
    val emPausa by viewModel.emPausa.collectAsState()
    val trechos by viewModel.trechos.collectAsState()
    val posicao by viewModel.posicaoAtual.collectAsState()
    val voz by viewModel.vozLigada.collectAsState()
    val foraHoje by viewModel.foraHoje.collectAsState()
    val modoLivre by viewModel.modoLivre.collectAsState()
    val cobertura by viewModel.cobertura.collectAsState()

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
    val previsao = remember(ex.indice, ex.fase, ex.plano.size, agora / 60_000) { viewModel.previsao(ex) }
    val horaFim = previsao.second
    val fimTurno = remember(agora / 60_000) { viewModel.fimDoTurnoHoje() }
    val passaDoTurno = horaFim > fimTurno && fimTurno > agora

    val atual = viewModel.passadaAtual(ex)
    val voltando = ex.fase == FaseExecucao.VOLTANDO || atual == null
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
    // Com bússola, a seta aponta para onde ir a partir de para onde a pessoa está virada
    val giroSeta = (rumo - (bussola ?: 0f)).toFloat()
    val idAtual = atual?.second?.id
    val proxNome = ex.plano.drop(ex.indice + 1).firstOrNull { it.trechoId != idAtual }?.let { p -> trechos.find { it.id == p.trechoId }?.nomeRua }
    val feitas = ex.plano.take(ex.indice).map { it.trechoId }.distinct().size
    val total = ex.plano.map { it.trechoId }.distinct().size

    Column(
        Modifier
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        BarraRV(if (ex.plano.isEmpty()) 1f else ex.indice.toFloat() / ex.plano.size, altura = 6.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(54.dp)
                    .shadow(8.dp, RoundedCornerShape(16.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFFFB923C), RV.LaranjaEscuro)), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Navigation, contentDescription = "Para onde ir", tint = RV.Branco, modifier = Modifier.size(34.dp).rotate(giroSeta))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (voltando || atual == null) {
                    Text("Entregar o carrinho", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = RV.Branco, lineHeight = 23.sp)
                    Text(s.pontoDevolucaoNome, fontSize = 12.5.sp, color = RV.TextoSuave, maxLines = 1)
                } else {
                    val (p, t) = atual
                    Text(t.nomeRua, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = RV.Branco, lineHeight = 23.sp, maxLines = 2)
                    val comp = metrosTexto(Geo.comprimento(t.pontos()))
                    if (ex.porRua || t.lados.coerceIn(1, 2) == 1) {
                        val cob = cobertura[t.id]
                        val pct = if (cob != null && cob.isNotEmpty()) cob.count { it == '1' } * 100 / cob.length else 0
                        Text(
                            comp + (if (pct > 0) " · varrido $pct%" else "") + (if (!modoLivre) proxNome?.let { " · depois: $it" } ?: "" else ""),
                            fontSize = 12.5.sp, color = RV.TextoSuave, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    } else {
                        Row {
                            Text("Sarjeta à sua ", fontSize = 12.5.sp, color = RV.TextoSuave)
                            Text(RouteEngine.ladoDaMao(p.lado, p.dir).uppercase(), fontSize = 12.5.sp, color = RV.LaranjaClaro, fontWeight = FontWeight.Bold)
                            Text(" · $comp", fontSize = 12.5.sp, color = RV.TextoSuave)
                        }
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text("$feitas/$total", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = RV.Branco)
                Text("~${horaTexto(horaFim)}", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = if (passaDoTurno) RV.VermelhoClaro else RV.LaranjaClaro)
            }
        }

        if (voltando) {
            BotaoLaranja("ENTREGUEI O CARRINHO", Icons.Filled.Check, altura = 58.dp) { viewModel.encerrarRota(true) }
        } else {
            BotaoLaranja(if (ex.porRua) "TERMINEI ESTA RUA" else "TERMINEI ESTE LADO", Icons.Filled.Check, altura = 58.dp) { viewModel.concluirPassada(false) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!voltando) {
                BotaoContorno("Pular rua", Icons.Filled.SkipNext, Modifier.weight(1f), cor = RV.LaranjaClaro, altura = 46.dp) { dialogoPular = true }
            }
            BotaoContorno(if (emPausa) "Retomar" else "Pausa", if (emPausa) Icons.Filled.PlayArrow else Icons.Filled.Pause, Modifier.weight(1f), altura = 46.dp) {
                if (emPausa) viewModel.alternarPausa() else modalPausa = true
            }
            BotaoContorno("Mais", Icons.Filled.MoreHoriz, Modifier.width(92.dp), altura = 46.dp) { dialogoMais = true }
        }
    }

    ModalOcorrencia(visivel = modalOcorrencia, onRegistrar = { tipo, obs -> viewModel.registrarOcorrencia(tipo, obs) }, onFechar = { modalOcorrencia = false })
    ModalPausa(visivel = modalPausa, onIniciarPausa = { motivo, obs -> viewModel.alternarPausa(motivo, obs); modalPausa = false }, onFechar = { modalPausa = false })

    if (dialogoPular && atual != null) {
        AlertDialog(
            onDismissRequest = { dialogoPular = false },
            title = { Text("Pular a ${atual.second.nomeRua}?", fontWeight = FontWeight.Bold) },
            text = { Text("Ela sai da rota de hoje e vem a próxima rua. Para trazer de volta, toque nela no mapa.") },
            confirmButton = {
                TextButton(onClick = {
                    dialogoPular = false
                    viewModel.pularRuaAtual()
                }) { Text("Pular", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { dialogoPular = false }) { Text("Cancelar") } }
        )
    }
    if (dialogoMais) {
        AlertDialog(
            onDismissRequest = { dialogoMais = false },
            title = { Text("Mais opções", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotaoContorno(
                        if (modoLivre) "Próxima rua: segue por onde eu ando ✓" else "Próxima rua: ordem do app ✓",
                        Icons.Filled.SwapHoriz, Modifier.fillMaxWidth(), cor = RV.LaranjaClaro
                    ) { viewModel.alternarModoLivre(!modoLivre) }
                    if (foraHoje.isNotEmpty()) {
                        BotaoContorno("Trazer de volta as ${foraHoje.size} puladas", Icons.Filled.Undo, Modifier.fillMaxWidth(), cor = RV.LaranjaClaro) {
                            dialogoMais = false
                            viewModel.trazerTodasDeVolta()
                        }
                    }
                    BotaoContorno("Refazer a rota daqui", Icons.Filled.Refresh, Modifier.fillMaxWidth()) {
                        dialogoMais = false
                        viewModel.refazerRota()
                    }
                    BotaoContorno("Relatar um problema na rua", Icons.Filled.ReportProblem, Modifier.fillMaxWidth()) {
                        dialogoMais = false
                        modalOcorrencia = true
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
