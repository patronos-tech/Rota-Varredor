package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.ui.components.FolhaDialog
import com.example.ui.components.folhasDoSetor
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
    val context = LocalContext.current

    var folhaAberta by remember { mutableStateOf<Int?>(null) }
    var trechoEditando by remember { mutableStateOf<TrechoEntity?>(null) }
    var dialogoImportar by remember { mutableStateOf(false) }
    var dialogoNovo by remember { mutableStateOf(false) }
    var dialogoApagar by remember { mutableStateOf(false) }
    var dialogoEndereco by remember { mutableStateOf(false) }
    var dialogoRestaurar by remember { mutableStateOf(false) }

    val hoje = viewModel.diaDeHoje()
    val s = setor
    val ordem = remember(plano) {
        val m = LinkedHashMap<String, Int>()
        plano?.passadas?.forEachIndexed { i, p -> if (!m.containsKey(p.trechoId)) m[p.trechoId] = i + 1 }
        m
    }
    val trechosOrdenados = remember(trechos, ordem) { trechos.sortedBy { ordem[it.id] ?: 9999 } }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        // Escolha do setor
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                setores.forEach { st ->
                    val ehHoje = diasDoSetor(st).contains(hoje)
                    FilterChip(
                        selected = st.id == s?.id,
                        onClick = { viewModel.selecionarSetor(st.id) },
                        label = { Text(st.codigo + if (ehHoje) " · HOJE" else "", fontWeight = FontWeight.Bold) }
                    )
                }
                AssistChip(onClick = { dialogoNovo = true }, label = { Text("+ Novo") })
            }
        }

        if (s != null) {
            // Cabeçalho do setor
            item {
                Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primary) {
                                Text(s.codigo, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            }
                            Spacer(Modifier.weight(1f))
                            val ehHoje = diasDoSetor(s).contains(hoje)
                            Text(
                                if (ehHoje) "Hoje tem varrição" else "Hoje não",
                                fontWeight = FontWeight.Bold, fontSize = 13.sp,
                                color = if (ehHoje) Color(0xFFEA580C) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            listOfNotNull(
                                s.subprefeitura.ifBlank { null },
                                diasDoSetor(s).joinToString(" e ") { DIAS_FOLHA[it] }.ifBlank { null },
                                s.periodo.ifBlank { null }
                            ).joinToString(" · "),
                            fontSize = 18.sp, fontWeight = FontWeight.Bold
                        )
                        if (s.validade.isNotBlank()) Text("Plano: ${s.validade}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val totalLados = trechos.sumOf { it.lados.coerceIn(1, 2) }
                        val feitos = totalLados - trechos.sumOf { it.ladosPendentes() }
                        Text(
                            "${trechos.size} trechos · ${metrosTexto(trechos.sumOf { Geo.comprimento(it.pontos()) * it.lados.coerceIn(1, 2) })} de sarjeta · $feitos/$totalLados lados feitos hoje",
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Carrinho
            item {
                Card(shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.ShoppingCart, contentDescription = null, tint = Color(0xFFEA580C))
                            Spacer(Modifier.width(8.dp))
                            Text("Carrinho", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        }
                        Text(s.pontoRetiradaNome, fontSize = 14.sp)
                        Text(
                            if (s.carrinhoConfirmado) "✓ Ponto confirmado pelo GPS ou no mapa" else "Ponto aproximado (pelo endereço). Confirme quando estiver no carrinho.",
                            fontSize = 13.sp,
                            color = if (s.carrinhoConfirmado) Color(0xFF059669) else Color(0xFFB45309)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { viewModel.carrinhoAqui() }, enabled = posicao != null && execucao == null, modifier = Modifier.weight(1f)) {
                                Text(if (posicao != null) "Estou no carrinho" else "Esperando GPS", fontSize = 13.sp)
                            }
                            OutlinedButton(onClick = { viewModel.marcarCarrinhoNoMapa(); onNavegarParaExecucao() }, enabled = execucao == null, modifier = Modifier.weight(1f)) {
                                Text("Marcar no mapa", fontSize = 13.sp)
                            }
                        }
                        TextButton(onClick = { dialogoEndereco = true }) { Text("Buscar pelo endereço") }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Entrego em outro lugar", modifier = Modifier.weight(1f), fontSize = 14.sp)
                            Switch(
                                checked = s.devolucaoSeparada,
                                onCheckedChange = { if (it) { viewModel.marcarCarrinhoNoMapa(devolucao = true); onNavegarParaExecucao() } else viewModel.devolucaoNoMesmoLugar() },
                                enabled = execucao == null
                            )
                        }
                    }
                }
            }

            // Ações
            item {
                Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { viewModel.iniciarMontagem(); onNavegarParaExecucao() }, enabled = execucao == null, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Montar trechos", fontSize = 13.sp)
                    }
                    OutlinedButton(onClick = { viewModel.zerarProgresso() }, enabled = execucao == null, shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Zerar", fontSize = 13.sp)
                    }
                }
                if (viewModel.temTrechosDaFolha(s.id)) {
                    TextButton(onClick = { dialogoRestaurar = true }, enabled = execucao == null) {
                        Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                        Text("Voltar aos trechos da folha da Prefeitura", fontSize = 13.sp)
                    }
                }
                }
            }

            // Folha da Prefeitura
            val folhas = folhasDoSetor(s.folhas)
            if (folhas.isNotEmpty()) {
                item {
                    Column {
                    Text("Folha da Prefeitura", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        folhas.forEach { f ->
                            Image(
                                painter = painterResource(f),
                                contentDescription = "Folha do setor",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(140.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { folhaAberta = f }
                            )
                        }
                    }
                    }
                }
            }

            // Lista de trechos
            item {
                Text(
                    if (trechos.isEmpty()) "Nenhum trecho ainda" else "Trechos na ordem da rota (${trechos.size})",
                    fontSize = 16.sp, fontWeight = FontWeight.Bold
                )
            }
            items(trechosOrdenados, key = { it.id }) { t ->
                TrechoItemCard(t, ordem[t.id]) { trechoEditando = t }
            }

            // Compartilhar com colegas
            item {
                Card(shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Passar o setor para os colegas", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text("Quem montou os trechos manda pelo WhatsApp. O colega copia a mensagem e toca em Importar.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val envio = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "Setor ${s.codigo} · Rota Varredor")
                                        putExtra(Intent.EXTRA_TEXT, viewModel.exportarSetor())
                                    }
                                    context.startActivity(Intent.createChooser(envio, "Enviar setor ${s.codigo}"))
                                },
                                enabled = trechos.isNotEmpty(),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Enviar")
                            }
                            OutlinedButton(onClick = { dialogoImportar = true }, enabled = execucao == null, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Importar")
                            }
                        }
                    }
                }
            }

            // Preferências
            item {
                Card(shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Concluir lado sozinho pelo GPS", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text("Quando chegar no fim da rua, marca como feito.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = auto, onCheckedChange = { viewModel.alternarConcluirSozinho(it) })
                        }
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Modo teste (simulador)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text("Para treinar a rota sem sair de casa. Deixe desligado na rua.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = simulador, onCheckedChange = { viewModel.alternarModoSimulador(it) })
                        }
                    }
                }
            }

            item {
                Column {
                TextButton(onClick = { dialogoApagar = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Apagar este setor")
                }
                Spacer(Modifier.height(30.dp))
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
            title = { Text("Trecho") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = nome, onValueChange = { nome = it }, label = { Text("Nome da rua") }, singleLine = true)
                    Text("Sarjetas para varrer", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = lados == 2, onClick = { lados = 2 }, label = { Text("Os 2 lados") })
                        FilterChip(selected = lados == 1, onClick = { lados = 1 }, label = { Text("Só 1 lado") })
                    }
                    Text(
                        metrosTexto(Geo.comprimento(t.pontos())) + (if (t.elevInicio != null && t.elevFim != null) " · altitude ${t.elevInicio.toInt()} → ${t.elevFim.toInt()} m" else ""),
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = {
                            if (confirmarApagar) { viewModel.apagarTrecho(t); trechoEditando = null } else confirmarApagar = true
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) { Text(if (confirmarApagar) "Toque de novo para apagar" else "Apagar trecho") }
                }
            },
            confirmButton = { Button(onClick = { viewModel.editarTrecho(t, nome, lados); trechoEditando = null }) { Text("Salvar") } },
            dismissButton = { TextButton(onClick = { trechoEditando = null }) { Text("Cancelar") } }
        )
    }

    if (dialogoImportar) {
        val clip = LocalClipboardManager.current
        var texto by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { dialogoImportar = false },
            title = { Text("Importar setor de um colega") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Copie a mensagem que o colega mandou e cole aqui.", fontSize = 14.sp)
                    OutlinedButton(onClick = { texto = clip.getText()?.text ?: "" }, modifier = Modifier.fillMaxWidth()) { Text("Colar") }
                    OutlinedTextField(value = texto, onValueChange = { texto = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 200.dp), textStyle = LocalTextStyle.current.copy(fontSize = 11.sp))
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (viewModel.importarSetor(texto)) dialogoImportar = false else viewModel.avisar("Esse texto não é de um setor do Rota Varredor.")
                }) { Text("Importar") }
            },
            dismissButton = { TextButton(onClick = { dialogoImportar = false }) { Text("Cancelar") } }
        )
    }

    if (dialogoNovo) {
        var codigo by remember { mutableStateOf("") }
        var endereco by remember { mutableStateOf("") }
        var periodo by remember { mutableStateOf("Vespertino") }
        val dias = remember { mutableStateListOf<Int>() }
        AlertDialog(
            onDismissRequest = { dialogoNovo = false },
            title = { Text("Novo setor") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = codigo, onValueChange = { codigo = it }, label = { Text("Código (está na folha)") }, singleLine = true)
                    OutlinedTextField(value = endereco, onValueChange = { endereco = it }, label = { Text("Endereço do carrinho") }, singleLine = true)
                    Text("Dias", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NOMES_DIAS.forEachIndexed { i, d ->
                            FilterChip(selected = i in dias, onClick = { if (i in dias) dias.remove(i) else dias.add(i) }, label = { Text(d) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Matutino", "Vespertino", "Noturno").forEach { p ->
                            FilterChip(selected = periodo == p, onClick = { periodo = p }, label = { Text(p, fontSize = 12.sp) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.criarSetor(codigo, endereco, dias.sorted().joinToString(","), periodo); dialogoNovo = false }) { Text("Criar") }
            },
            dismissButton = { TextButton(onClick = { dialogoNovo = false }) { Text("Cancelar") } }
        )
    }

    if (dialogoEndereco && s != null) {
        var endereco by remember { mutableStateOf(s.enderecoCarrinho) }
        AlertDialog(
            onDismissRequest = { dialogoEndereco = false },
            title = { Text("Endereço do carrinho") },
            text = { OutlinedTextField(value = endereco, onValueChange = { endereco = it }, label = { Text("Rua, número, bairro") }) },
            confirmButton = { Button(onClick = { viewModel.buscarEnderecoCarrinho(endereco); dialogoEndereco = false }) { Text("Buscar") } },
            dismissButton = { TextButton(onClick = { dialogoEndereco = false }) { Text("Cancelar") } }
        )
    }

    if (dialogoRestaurar && s != null) {
        AlertDialog(
            onDismissRequest = { dialogoRestaurar = false },
            title = { Text("Voltar aos trechos da folha?") },
            text = { Text("Os trechos de ${s.codigo} vão ser trocados pelos que vêm no app (as ruas azuis da folha da Prefeitura). Trechos que você montou serão apagados.") },
            confirmButton = { Button(onClick = { viewModel.restaurarTrechosDaFolha(); dialogoRestaurar = false }) { Text("Trocar") } },
            dismissButton = { TextButton(onClick = { dialogoRestaurar = false }) { Text("Cancelar") } }
        )
    }

    if (dialogoApagar && s != null) {
        AlertDialog(
            onDismissRequest = { dialogoApagar = false },
            title = { Text("Apagar ${s.codigo}?") },
            text = { Text("Os trechos marcados serão perdidos. Envie para alguém antes se quiser guardar.") },
            confirmButton = { Button(onClick = { viewModel.apagarSetor(); dialogoApagar = false }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Apagar") } },
            dismissButton = { TextButton(onClick = { dialogoApagar = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
fun TrechoItemCard(trecho: TrechoEntity, ordem: Int?, onClick: () -> Unit) {
    val total = trecho.lados.coerceIn(1, 2)
    val pendentes = trecho.ladosPendentes()
    val cor = when {
        pendentes == 0 -> Color(0xFF10B981)
        pendentes < total -> Color(0xFF0284C7)
        else -> Color(0xFF64748B)
    }
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).background(cor.copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
                Text(if (pendentes == 0) "✓" else (ordem?.toString() ?: "–"), fontWeight = FontWeight.Black, color = cor, fontSize = 14.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(trecho.nomeRua, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    "${metrosTexto(Geo.comprimento(trecho.pontos()))} · ${if (total == 2) "2 lados" else "1 lado"} · ${total - pendentes}/$total feito",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(Icons.Filled.Edit, contentDescription = "Editar", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}
