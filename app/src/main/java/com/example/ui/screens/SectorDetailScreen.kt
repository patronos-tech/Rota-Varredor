package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SetorEntity
import com.example.data.TrechoEntity
import com.example.service.Geo
import com.example.service.ladosPendentes
import com.example.service.pontos
import com.example.ui.components.*
import com.example.ui.theme.RV
import com.example.viewmodel.RotaVarredorViewModel

private val NOMES_DIAS = listOf("Dom", "Seg", "Ter", "Qua", "Qui", "Sex", "Sáb")
private val DIAS_FOLHA = listOf("Dom", "2ª", "3ª", "4ª", "5ª", "6ª", "Sáb")

fun diasDoSetor(s: SetorEntity): List<Int> = s.diasSemana.split(",").mapNotNull { it.trim().toIntOrNull() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SectorDetailScreen(
    viewModel: RotaVarredorViewModel,
    onNavegarParaExecucao: () -> Unit,
    modifier: Modifier = Modifier
) {
    val setores by viewModel.todosSetores.collectAsState()
    val setor by viewModel.setorAtivo.collectAsState()
    val trechos by viewModel.trechos.collectAsState()
    val plano by viewModel.plano.collectAsState()
    val execucao by viewModel.execucao.collectAsState()
    val posicao by viewModel.posicaoAtual.collectAsState()
    val simulador by viewModel.modoSimulador.collectAsState()
    val auto by viewModel.concluirSozinho.collectAsState()
    val voz by viewModel.vozLigada.collectAsState()
    val turno by viewModel.turno.collectAsState()
    val porRua by viewModel.porRua.collectAsState()
    val estiloMapa by viewModel.estiloMapa.collectAsState()
    val modoLivre by viewModel.modoLivre.collectAsState()
    val sensib by viewModel.sensibilidade.collectAsState()
    val context = LocalContext.current

    var folhaAberta by remember { mutableStateOf<String?>(null) }
    // Fotos da folha: escolher da galeria (não precisa de permissão)
    val fotosNovo = remember { mutableStateListOf<android.net.Uri>() }
    val escolherFotosNovo = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        fotosNovo.clear(); fotosNovo.addAll(uris)
    }
    val escolherFotosSetor = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        viewModel.adicionarFotosDaFolha(uris)
    }
    val pedirFoto = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    var trechoEditando by remember { mutableStateOf<TrechoEntity?>(null) }
    var dialogoImportar by remember { mutableStateOf(false) }
    var dialogoNovo by remember { mutableStateOf(false) }
    var dialogoApagar by remember { mutableStateOf(false) }
    var dialogoEndereco by remember { mutableStateOf(false) }
    var dialogoRestaurar by remember { mutableStateOf(false) }
    var dialogoTurno by remember { mutableStateOf(false) }
    var dialogoLerFolha by remember { mutableStateOf(false) }
    var verTodos by remember { mutableStateOf(false) }

    val hoje = viewModel.diaDeHoje()
    val s = setor
    val ordem = remember(plano) {
        val m = LinkedHashMap<String, Int>()
        plano?.passadas?.forEach { p -> if (!m.containsKey(p.trechoId)) m[p.trechoId] = m.size + 1 }
        m
    }
    val ordenados = remember(trechos, ordem) { trechos.sortedBy { ordem[it.id] ?: 9999 } }
    val mostrar = if (verTodos) ordenados else ordenados.take(6)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp)
    ) {
        // Escolher o setor
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                setores.forEach { st ->
                    val sel = st.id == s?.id
                    val ehHoje = diasDoSetor(st).contains(hoje)
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(13.dp))
                            .background(if (sel) RV.Laranja else Color.Transparent)
                            .border(1.5.dp, if (sel) RV.Laranja else Color(0x66FFFFFF), RoundedCornerShape(13.dp))
                            .clickable { viewModel.selecionarSetor(st.id) }
                            .padding(horizontal = 13.dp, vertical = 9.dp)
                    ) {
                        Text(st.codigo + if (ehHoje) " · HOJE" else "", color = RV.Branco, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                    }
                }
                // Adicionar setor (fica sempre à vista)
                Row(
                    Modifier
                        .clip(RoundedCornerShape(13.dp))
                        .border(1.5.dp, RV.LaranjaClaro, RoundedCornerShape(13.dp))
                        .clickable { fotosNovo.clear(); dialogoNovo = true }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = RV.LaranjaClaro, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Novo setor", color = RV.LaranjaClaro, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                }
            }
        }

        if (s != null) {
            // Cartão principal do setor
            item {
                val dias = diasDoSetor(s)
                val totalLados = trechos.sumOf { it.lados.coerceIn(1, 2) }
                val todos2 = trechos.isNotEmpty() && trechos.all { it.lados >= 2 }
                val todos1 = trechos.isNotEmpty() && trechos.all { it.lados <= 1 }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .shadow(10.dp, RoundedCornerShape(26.dp))
                        .clip(RoundedCornerShape(26.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF168556), RV.Fundo, Color(0xFF7A3A12))))
                        .border(1.dp, RV.Borda, RoundedCornerShape(26.dp))
                        .padding(18.dp)
                ) {
                    SeloRV(
                        listOfNotNull(dias.joinToString(" e ") { DIAS_FOLHA[it] }.ifBlank { null }, turnoTexto(turno)).joinToString(" · ").uppercase(),
                        Color(0x2EFFFFFF)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(s.codigo, color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = (-0.4).sp)
                    if (s.validade.isNotBlank()) Text("Plano ${s.validade}", color = RV.TextoSuave, fontSize = 12.5.sp)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumeroRV("${trechos.map { it.nomeRua }.distinct().size}", "ruas", modifier = Modifier.weight(1f))
                        NumeroRV(metrosTexto(trechos.sumOf { Geo.comprimento(it.pontos()) }), "de rua", modifier = Modifier.weight(1f))
                        NumeroRV("${totalLados - trechos.sumOf { it.ladosPendentes() }}/$totalLados", "lados hoje", modifier = Modifier.weight(1f))
                    }
                    if (trechos.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text("Varrer em cada rua:", color = RV.TextoSuave, fontSize = 12.sp)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EscolhaLados("Os 2 lados", todos2, Modifier.weight(1f), execucao == null) { viewModel.definirLadosDoSetor(2) }
                            EscolhaLados("Só 1 lado", todos1, Modifier.weight(1f), execucao == null) { viewModel.definirLadosDoSetor(1) }
                        }
                    }
                }
            }

            // Carrinho
            item {
                CartaoRV {
                    TituloCartao(
                        Icons.Filled.ShoppingCart, "Carrinho", s.pontoRetiradaNome,
                    ) {
                        if (s.carrinhoConfirmado) SeloRV("OK", Color(0x2E22C55E), RV.VerdeMenta)
                        else SeloRV("CONFIRMAR", RV.LaranjaFundo, RV.LaranjaClaro)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BotaoLaranja(if (posicao != null) "Estou no carrinho" else "Esperando GPS", altura = 46.dp, modifier = Modifier.weight(1f), enabled = posicao != null && execucao == null) { viewModel.carrinhoAqui() }
                        BotaoContorno("Marcar no mapa", modifier = Modifier.weight(1f), altura = 46.dp, cor = RV.LaranjaClaro, enabled = execucao == null) {
                            viewModel.marcarCarrinhoNoMapa(); onNavegarParaExecucao()
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    LinhaChave("Entrego em outro lugar", "Se o carrinho é devolvido num ponto diferente.", s.devolucaoSeparada) {
                        if (execucao == null) {
                            if (it) { viewModel.marcarCarrinhoNoMapa(devolucao = true); onNavegarParaExecucao() } else viewModel.devolucaoNoMesmoLugar()
                        }
                    }
                }
            }

            // Folha da Prefeitura
            val folhas = folhasDoSetor(s.folhas)
            item {
                CartaoRV {
                    TituloCartao(Icons.Filled.Description, "Folha da Prefeitura", if (folhas.isEmpty()) "Ponha a foto para ver enquanto marca as ruas" else "Toque para ampliar")
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        folhas.take(3).forEach { f ->
                            FolhaImagem(f, Modifier.weight(1f).height(96.dp).clip(RoundedCornerShape(14.dp)).clickable { folhaAberta = f })
                        }
                        if (folhas.size < 4) {
                            Column(
                                Modifier
                                    .weight(1f)
                                    .height(96.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .border(1.5.dp, Color(0x66FFFFFF), RoundedCornerShape(14.dp))
                                    .clickable { escolherFotosSetor.launch(pedirFoto) },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, tint = RV.LaranjaClaro, modifier = Modifier.size(28.dp))
                                Text("Pôr foto", color = RV.Branco, fontSize = 12.sp)
                            }
                        }
                    }
                    if (folhas.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        BotaoLaranja("LER AS RUAS DA FOLHA", Icons.Filled.Search, altura = 50.dp, enabled = execucao == null) {
                            if (trechos.isEmpty()) viewModel.lerFolha() else dialogoLerFolha = true
                        }
                        Text("O app acha as ruas destacadas na foto, coloca os nomes e monta a rota.", color = RV.TextoSuave, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }

            // Ruas, na ordem da rota
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Text(if (trechos.isEmpty()) "Nenhuma rua ainda" else "Ruas na ordem da rota", color = RV.Branco, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    if (trechos.isNotEmpty()) Text("${trechos.size} trechos", color = RV.TextoSuave, fontSize = 12.sp)
                }
            }
            if (trechos.isEmpty()) {
                item {
                    CartaoRV {
                        Text("Marque as ruas pintadas da folha no mapa. Depois o app calcula sozinho o melhor percurso.", color = RV.TextoSuave, fontSize = 13.5.sp, lineHeight = 18.sp)
                        Spacer(Modifier.height(10.dp))
                        BotaoLaranja("MARCAR AS RUAS NO MAPA", Icons.Filled.Edit, altura = 52.dp, enabled = execucao == null) { viewModel.iniciarMontagem(); onNavegarParaExecucao() }
                    }
                }
            }
            items(mostrar, key = { it.id }) { t ->
                TrechoItemCard(t, ordem[t.id], onFinalizar = { feita -> if (feita) viewModel.finalizarRua(t) else viewModel.marcarFeita(t, false) }) { trechoEditando = t }
            }
            if (ordenados.size > 6) {
                item {
                    BotaoContorno(if (verTodos) "Mostrar menos" else "Ver todas as ${ordenados.size}", if (verTodos) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, Modifier.fillMaxWidth(), altura = 44.dp) { verTodos = !verTodos }
                }
            }

            // Ajustes: tudo o que não precisa aparecer sempre
            item {
                BlocoRetratil("Ajustes", "Turno, voz, trechos, colegas e outros setores", Icons.Filled.Settings) {
                    Row(Modifier.fillMaxWidth().clickable { dialogoTurno = true }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Turno de trabalho", color = RV.Branco, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("Usado para prever a hora de término", color = RV.TextoSuave, fontSize = 12.sp)
                        }
                        SeloRV(turnoTexto(turno))
                    }
                    LinhaChave("Equipe varre os 2 lados juntos", "Terminou a rua, vem a próxima. Desligue se varre um lado de cada vez.", porRua) { viewModel.alternarPorRua(it) }
                    LinhaChave("Instruções por voz", "Fala a próxima rua e os avisos.", voz) { viewModel.alternarVoz(it) }
                    LinhaChave("Próxima rua por onde eu ando", "Ligado: o app segue vocês. Desligado: segue a ordem do app.", modoLivre) { viewModel.alternarModoLivre(it) }
                    LinhaChave("Mapa claro (outro fundo)", "Fundo de mapa mais claro. Desligado: OpenStreetMap comum.", estiloMapa == "limpo") { viewModel.alternarMapaLimpo(it) }
                    LinhaChave("Terminar a rua sozinho pelo GPS", "Só quando passarem pela rua toda. Desligado: só pelo botão.", auto) { viewModel.alternarConcluirSozinho(it) }
                    if (auto) {
                        Text("Quanto o GPS exige para dar a rua como feita:", color = RV.TextoSuave, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            EscolhaLados("Fácil", sensib == 0, Modifier.weight(1f)) { viewModel.definirSensibilidade(0) }
                            EscolhaLados("Normal", sensib == 1, Modifier.weight(1f)) { viewModel.definirSensibilidade(1) }
                            EscolhaLados("Exigente", sensib == 2, Modifier.weight(1f)) { viewModel.definirSensibilidade(2) }
                        }
                        Text(
                            when (sensib) {
                                0 -> "Fácil: basta passar por 3/4 da rua. Use se as ruas não ficam verdes depois de varridas."
                                2 -> "Exigente: precisa passar por quase toda a rua. Use se ruas ficam verdes sem ter terminado."
                                else -> "Normal: precisa passar por 85% da rua, sem pular um pedaço grande."
                            },
                            color = RV.TextoSuave, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
                        )
                    }
                    LinhaChave("Modo teste", "Para treinar sem sair de casa. Deixe desligado na rua.", simulador) { viewModel.alternarModoSimulador(it) }

                    SeparadorAjustes("Trechos")
                    BotaoContorno("Montar ou editar trechos no mapa", Icons.Filled.Edit, Modifier.fillMaxWidth(), enabled = execucao == null) { viewModel.iniciarMontagem(); onNavegarParaExecucao() }
                    Spacer(Modifier.height(8.dp))
                    BotaoContorno("Zerar o progresso de hoje", Icons.Filled.Refresh, Modifier.fillMaxWidth(), enabled = execucao == null) { viewModel.zerarProgresso() }
                    if (viewModel.temTrechosDaFolha(s.id)) {
                        Spacer(Modifier.height(8.dp))
                        BotaoContorno("Voltar aos trechos da folha", Icons.Filled.Restore, Modifier.fillMaxWidth(), enabled = execucao == null) { dialogoRestaurar = true }
                    }
                    Spacer(Modifier.height(8.dp))
                    BotaoContorno("Buscar o carrinho pelo endereço", Icons.Filled.Search, Modifier.fillMaxWidth()) { dialogoEndereco = true }
                    if (s.folhas.contains("arquivo:")) {
                        Spacer(Modifier.height(8.dp))
                        BotaoContorno("Tirar as fotos da folha que eu pus", Icons.Filled.Delete, Modifier.fillMaxWidth()) { viewModel.tirarFotosDaFolha() }
                    }

                    SeparadorAjustes("Colegas")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BotaoContorno("Enviar setor", Icons.Filled.Share, Modifier.weight(1f), enabled = trechos.isNotEmpty()) {
                            val envio = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Setor ${s.codigo} · Rota Varredor")
                                putExtra(Intent.EXTRA_TEXT, viewModel.exportarSetor())
                            }
                            context.startActivity(Intent.createChooser(envio, "Enviar setor ${s.codigo}"))
                        }
                        BotaoContorno("Importar", Icons.Filled.ContentPaste, Modifier.weight(1f), enabled = execucao == null) { dialogoImportar = true }
                    }

                    SeparadorAjustes("Setores")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BotaoContorno("Novo setor", Icons.Filled.Add, Modifier.weight(1f)) { fotosNovo.clear(); dialogoNovo = true }
                        BotaoContorno("Apagar este", Icons.Filled.Delete, Modifier.weight(1f), cor = RV.VermelhoClaro) { dialogoApagar = true }
                    }
                }
            }
        }
    }

    folhaAberta?.let { FolhaDialog(it) { folhaAberta = null } }

    trechoEditando?.let { t ->
        var nome by remember(t.id) { mutableStateOf(t.nomeRua) }
        var lados by remember(t.id) { mutableIntStateOf(t.lados.coerceIn(1, 2)) }
        var confirmarApagar by remember(t.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { trechoEditando = null },
            title = { Text("Trecho", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = nome, onValueChange = { nome = it }, label = { Text("Nome da rua") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EscolhaLados("Os 2 lados", lados == 2, Modifier.weight(1f)) { lados = 2 }
                        EscolhaLados("Só 1 lado", lados == 1, Modifier.weight(1f)) { lados = 1 }
                    }
                    Text(
                        metrosTexto(Geo.comprimento(t.pontos())) + (if (t.elevInicio != null && t.elevFim != null) " · altura ${t.elevInicio.toInt()} → ${t.elevFim.toInt()} m" else ""),
                        fontSize = 13.sp, color = RV.TextoSuave
                    )
                    TextButton(onClick = { if (confirmarApagar) { viewModel.apagarTrecho(t); trechoEditando = null } else confirmarApagar = true }) {
                        Text(if (confirmarApagar) "Toque de novo para apagar" else "Apagar trecho", color = RV.VermelhoClaro)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.editarTrecho(t, nome, lados); trechoEditando = null }) { Text("Salvar", fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { trechoEditando = null }) { Text("Cancelar") } }
        )
    }

    if (dialogoLerFolha) {
        AlertDialog(
            onDismissRequest = { dialogoLerFolha = false },
            title = { Text("Ler as ruas da folha?", fontWeight = FontWeight.Bold) },
            text = { Text("As ruas do setor serão trocadas pelas que o app achar na foto. Se não ficar bom, dá para desfazer.") },
            confirmButton = { TextButton(onClick = { dialogoLerFolha = false; viewModel.lerFolha() }) { Text("Ler", fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { dialogoLerFolha = false }) { Text("Cancelar") } }
        )
    }

    if (dialogoTurno) {
        var ini by remember { mutableIntStateOf(turno.first) }
        var fim by remember { mutableIntStateOf(turno.second) }
        AlertDialog(
            onDismissRequest = { dialogoTurno = false },
            title = { Text("Turno de trabalho", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    AjusteHora("Começa", ini) { ini = (ini + it).coerceIn(0, fim - 30) }
                    AjusteHora("Termina", fim) { fim = (fim + it).coerceIn(ini + 30, 24 * 60) }
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.definirTurno(ini, fim); dialogoTurno = false }) { Text("Salvar", fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { dialogoTurno = false }) { Text("Cancelar") } }
        )
    }

    if (dialogoImportar) {
        val clip = LocalClipboardManager.current
        var texto by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { dialogoImportar = false },
            title = { Text("Importar setor de um colega", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Copie a mensagem que o colega mandou e cole aqui.", fontSize = 14.sp)
                    BotaoContorno("Colar", Icons.Filled.ContentPaste, Modifier.fillMaxWidth(), altura = 44.dp) { texto = clip.getText()?.text ?: "" }
                    OutlinedTextField(value = texto, onValueChange = { texto = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 200.dp), textStyle = LocalTextStyle.current.copy(fontSize = 11.sp))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (viewModel.importarSetor(texto)) dialogoImportar = false else viewModel.avisar("Esse texto não é de um setor do Rota Varredor.")
                }) { Text("Importar", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { dialogoImportar = false }) { Text("Cancelar") } }
        )
    }

    if (dialogoNovo) {
        var codigo by remember { mutableStateOf("") }
        var endereco by remember { mutableStateOf("") }
        val dias = remember { mutableStateListOf<Int>() }
        AlertDialog(
            onDismissRequest = { dialogoNovo = false },
            title = { Text("Novo setor", fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = codigo, onValueChange = { codigo = it }, label = { Text("Código (está na folha, ex.: IQ20302VJ0045)") }, singleLine = true)
                    Text("Dias", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        NOMES_DIAS.forEachIndexed { i, d ->
                            EscolhaLados(d, i in dias, Modifier) { if (i in dias) dias.remove(i) else dias.add(i) }
                        }
                    }
                    OutlinedTextField(value = endereco, onValueChange = { endereco = it }, label = { Text("Endereço do carrinho (se souber)") }, singleLine = true)
                    BotaoContorno(
                        if (fotosNovo.isEmpty()) "Pôr as fotos da folha" else "${fotosNovo.size} foto${if (fotosNovo.size > 1) "s" else ""} escolhida${if (fotosNovo.size > 1) "s" else ""} ✓",
                        Icons.Filled.AddPhotoAlternate, Modifier.fillMaxWidth(), altura = 46.dp
                    ) { escolherFotosNovo.launch(pedirFoto) }
                    Text("Depois você marca no mapa as ruas pintadas e o app calcula o melhor percurso.", fontSize = 12.5.sp, color = RV.TextoSuave)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (viewModel.criarSetor(codigo, endereco, dias.sorted().joinToString(","), "", fotosNovo.toList())) {
                        dialogoNovo = false
                        onNavegarParaExecucao()
                    }
                }) { Text("Criar", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { dialogoNovo = false }) { Text("Cancelar") } }
        )
    }

    if (dialogoEndereco && s != null) {
        var endereco by remember { mutableStateOf(s.enderecoCarrinho) }
        AlertDialog(
            onDismissRequest = { dialogoEndereco = false },
            title = { Text("Endereço do carrinho", fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = endereco, onValueChange = { endereco = it }, label = { Text("Rua, número, bairro") }) },
            confirmButton = { TextButton(onClick = { viewModel.buscarEnderecoCarrinho(endereco); dialogoEndereco = false }) { Text("Buscar", fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { dialogoEndereco = false }) { Text("Cancelar") } }
        )
    }

    if (dialogoRestaurar && s != null) {
        AlertDialog(
            onDismissRequest = { dialogoRestaurar = false },
            title = { Text("Voltar aos trechos da folha?", fontWeight = FontWeight.Bold) },
            text = { Text("Os trechos de ${s.codigo} voltam a ser os da folha da Prefeitura. O que você mudou à mão será apagado.") },
            confirmButton = { TextButton(onClick = { viewModel.restaurarTrechosDaFolha(); dialogoRestaurar = false }) { Text("Voltar", fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { dialogoRestaurar = false }) { Text("Cancelar") } }
        )
    }

    if (dialogoApagar && s != null) {
        AlertDialog(
            onDismissRequest = { dialogoApagar = false },
            title = { Text("Apagar ${s.codigo}?", fontWeight = FontWeight.Bold) },
            text = { Text("Os trechos serão perdidos. Envie para alguém antes se quiser guardar.") },
            confirmButton = { TextButton(onClick = { viewModel.apagarSetor(); dialogoApagar = false }) { Text("Apagar", color = RV.VermelhoClaro, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { dialogoApagar = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun SeparadorAjustes(titulo: String) {
    Text(titulo.uppercase(), color = RV.LaranjaClaro, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 0.8.sp, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
}

@Composable
private fun AjusteHora(rotulo: String, minutos: Int, onMudar: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(rotulo, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        BotaoContorno("−", modifier = Modifier.width(48.dp), altura = 44.dp) { onMudar(-30) }
        Text("%dh%02d".format(minutos / 60, minutos % 60), fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 14.dp))
        BotaoContorno("+", modifier = Modifier.width(48.dp), altura = 44.dp) { onMudar(30) }
    }
}

/** Botão de escolha (selecionado = laranja). */
@Composable
fun EscolhaLados(texto: String, selecionado: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selecionado) RV.Laranja else Color(0x14FFFFFF))
            .border(1.5.dp, if (selecionado) RV.Laranja else Color(0x40FFFFFF), RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(texto, color = RV.Branco, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

@Composable
fun TrechoItemCard(trecho: TrechoEntity, ordem: Int?, onFinalizar: ((Boolean) -> Unit)? = null, onClick: () -> Unit) {
    val total = trecho.lados.coerceIn(1, 2)
    val pendentes = trecho.ladosPendentes()
    val feito = pendentes == 0
    CartaoRV(padding = 12.dp, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).background(if (feito) RV.VerdeOk else RV.Branco, RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(if (feito) "✓" else (ordem?.toString() ?: "–"), fontWeight = FontWeight.Bold, color = if (feito) RV.Branco else RV.Fundo, fontSize = 14.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(trecho.nomeRua, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, color = RV.Branco)
                Text("${metrosTexto(Geo.comprimento(trecho.pontos()))} · ${if (total == 2) "2 lados" else "1 lado"}", fontSize = 12.sp, color = RV.TextoSuave)
            }
            if (onFinalizar == null) {
                SeloRV("${total - pendentes}/$total", if (feito) Color(0x2E22C55E) else RV.LaranjaFundo, if (feito) RV.VerdeMenta else RV.LaranjaClaro)
            } else {
                // Botão "Rua finalizada": marca ou desmarca a rua de hoje
                Column(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (feito) RV.VerdeOk else Color.Transparent)
                        .border(1.5.dp, if (feito) RV.VerdeOk else RV.LaranjaClaro, RoundedCornerShape(12.dp))
                        .clickable { onFinalizar(!feito) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Filled.Check, contentDescription = if (feito) "Desmarcar" else "Rua finalizada", tint = if (feito) RV.Branco else RV.LaranjaClaro, modifier = Modifier.size(20.dp))
                    Text(if (feito) "Feita" else "Terminei", color = if (feito) RV.Branco else RV.LaranjaClaro, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
