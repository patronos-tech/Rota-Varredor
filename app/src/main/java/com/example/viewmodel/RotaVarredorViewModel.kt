package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.example.model.*
import com.example.service.AnalyticsLearningService
import com.example.service.Geo
import com.example.service.GpsTrackerManager
import com.example.service.LeitorDeFolha
import com.example.ui.components.folhaRecurso
import com.example.ui.components.folhasDoSetor
import com.example.service.OsmService
import com.example.service.RouteEngine
import com.example.service.Voz
import com.example.service.ladoFeito
import com.example.service.ladosPendentes
import com.example.service.pontos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class RotaVarredorViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getInstance(application)
    private val repository = RotaVarredorRepository(db)
    val gpsManager = GpsTrackerManager(application)
    private val prefs = application.getSharedPreferences("rota_varredor", Context.MODE_PRIVATE)

    val todosSetores = repository.todosSetores.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _setorIdSelecionado = MutableStateFlow(prefs.getString("setor", null) ?: setorDoDiaPadrao())
    val setorIdSelecionado: StateFlow<String> = _setorIdSelecionado.asStateFlow()

    val setorAtivo: StateFlow<SetorEntity?> = combine(todosSetores, _setorIdSelecionado) { setores, id ->
        setores.find { it.id == id } ?: setores.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val idEfetivo = setorAtivo.map { it?.id ?: _setorIdSelecionado.value }.distinctUntilChanged()

    val trechos = idEfetivo.flatMapLatest { repository.getTrechos(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val execucoes = idEfetivo.flatMapLatest { repository.getExecucoes(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val ocorrencias = idEfetivo.flatMapLatest { repository.getOcorrencias(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val pausas = idEfetivo.flatMapLatest { repository.getPausas(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val historicoSessoes = repository.historicoSessoes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val pendingSyncCount = repository.pendingSyncCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val posicaoAtual = gpsManager.posicaoAtual
    val modoSimulador = gpsManager.modoSimulador

    val emPausa: StateFlow<Boolean> = pausas.map { l -> l.any { it.horaFim == null } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /* ---------- Estado do mapa e da rota ---------- */
    private val _modoMapa = MutableStateFlow(ModoMapa.VER)
    val modoMapa: StateFlow<ModoMapa> = _modoMapa.asStateFlow()

    private val _montagem = MutableStateFlow(Montagem())
    val montagem: StateFlow<Montagem> = _montagem.asStateFlow()

    private val _execucao = MutableStateFlow(carregarExecucao())
    val execucao: StateFlow<ExecucaoRota?> = _execucao.asStateFlow()

    private val _aviso = MutableStateFlow(AvisoGps(StatusGpsAlerta.CINZA, "GPS AGUARDANDO", "Procurando sinal de GPS…"))
    val aviso: StateFlow<AvisoGps> = _aviso.asStateFlow()

    private val _ruasRegiao = MutableStateFlow<List<RuaOsm>?>(null)
    val ruasRegiao: StateFlow<List<RuaOsm>?> = _ruasRegiao.asStateFlow()
    private val _carregandoRuas = MutableStateFlow(false)
    val carregandoRuas: StateFlow<Boolean> = _carregandoRuas.asStateFlow()
    private var ruasDoSetor: String? = null

    private val _resultado = MutableStateFlow<HistoricoSessaoEntity?>(null)
    val resultado: StateFlow<HistoricoSessaoEntity?> = _resultado.asStateFlow()

    private val _concluirSozinho = MutableStateFlow(prefs.getBoolean("auto", true))
    val concluirSozinho: StateFlow<Boolean> = _concluirSozinho.asStateFlow()

    private val _calculando = MutableStateFlow(false)
    val calculando: StateFlow<Boolean> = _calculando.asStateFlow()

    /* Voz: fala as instruções */
    private val voz = Voz(application)
    private val _vozLigada = MutableStateFlow(prefs.getBoolean("voz", true))
    val vozLigada: StateFlow<Boolean> = _vozLigada.asStateFlow()

    /* Turno de trabalho (minutos desde 0h). Padrão 6h às 11h. */
    private val _turno = MutableStateFlow(prefs.getInt("turno_ini", 360) to prefs.getInt("turno_fim", 660))
    val turno: StateFlow<Pair<Int, Int>> = _turno.asStateFlow()

    /** Ritmo de varrição da pessoa (km/h de sarjeta), aprendido com o que ela já fez. Começa na média de SP. */
    val ritmoVarrer: StateFlow<Double> = execucoes.map { l ->
        val v = l.filter { it.duracaoSegundos >= 60 && it.distanciaPercorridaMetros >= 20 }
            .takeLast(40)
            .map { it.distanciaPercorridaMetros / it.duracaoSegundos * 3.6 }
            .sorted()
        if (v.size < 5) RouteEngine.KMH_VARRER else v[v.size / 2].coerceIn(0.5, 2.5)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RouteEngine.KMH_VARRER)

    /** A equipe varre os dois lados juntos: o app trabalha por rua inteira (padrão). */
    private val _porRua = MutableStateFlow(prefs.getBoolean("por_rua", true))
    val porRua: StateFlow<Boolean> = _porRua.asStateFlow()

    /** Ordem de ruas escolhida pela equipe, por setor (lista de ids de trecho). Vazia = ordem automática. */
    private val _ordens = MutableStateFlow(carregarOrdens())
    val ordemManual: StateFlow<List<String>> = combine(setorAtivo, _ordens) { s, o -> o[s?.id] ?: emptyList() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Outra rua do setor onde a pessoa parece estar (para oferecer a troca). */
    private val _ruaDetectada = MutableStateFlow<TrechoEntity?>(null)
    val ruaDetectada: StateFlow<TrechoEntity?> = _ruaDetectada.asStateFlow()
    private var deteccaoId: String? = null
    private var deteccaoVezes = 0
    private var deteccaoRecusada: String? = null

    /** Ruas que a equipe tirou da rota de hoje ("não vou fazer hoje"). Zera no dia seguinte. */
    private val _foraHoje = MutableStateFlow(
        if (prefs.getString("fora_dia", "") == hoje()) prefs.getStringSet("fora_ids", emptySet())!!.toSet() else emptySet()
    )
    val foraHoje: StateFlow<Set<String>> = _foraHoje.asStateFlow()

    /** Rua tocada no mapa, para abrir o menu de opções (rua + ponto do toque). */
    private val _ruaTocada = MutableStateFlow<Pair<TrechoEntity, Ponto>?>(null)
    val ruaTocada: StateFlow<Pair<TrechoEntity, Ponto>?> = _ruaTocada.asStateFlow()

    private data class Opcoes(val rua: Boolean, val ordem: List<String>, val fora: Set<String>)
    private data class Entrada(val s: SetorEntity?, val t: List<TrechoEntity>, val r: Double, val op: Opcoes)

    private val opcoesPlano = combine(_porRua, ordemManual, _foraHoje) { rua, o, f -> Opcoes(rua, o, f) }

    /** Prévia da rota (ordem das ruas) para o setor escolhido. */
    val plano: StateFlow<PlanoRota?> = combine(setorAtivo, trechos, ritmoVarrer, opcoesPlano) { s, t, r, op -> Entrada(s, t, r, op) }
        .mapLatest { e ->
            val s = e.s
            val lista = e.t.filter { it.id !in e.op.fora }
            if (s == null || lista.isEmpty()) null else withContext(Dispatchers.Default) {
                val o = origem(s)
                val d = destino(s)
                val base = if (e.op.rua) RouteEngine.porRua(lista) else lista
                val seq = planejar(base, o, d, e.op.ordem)
                RouteEngine.resumo(seq, base, o, d, e.r)
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private fun planejar(base: List<TrechoEntity>, o: RouteEngine.Local, d: RouteEngine.Local?, ordem: List<String>): List<Passada> =
        if (ordem.isNotEmpty()) RouteEngine.seguirOrdem(base, ordem, o, d) else RouteEngine.otimizar(base, o, d)

    private fun carregarOrdens(): Map<String, List<String>> = try {
        val o = JSONObject(prefs.getString("ordens", "{}") ?: "{}")
        o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } } }
    } catch (e: Exception) {
        emptyMap()
    }

    private fun salvarOrdens(m: Map<String, List<String>>) {
        _ordens.value = m
        val o = JSONObject()
        m.forEach { (k, v) -> o.put(k, JSONArray(v)) }
        prefs.edit().putString("ordens", o.toString()).apply()
    }

    /** A equipe escolheu a ordem das ruas. */
    fun definirOrdem(ids: List<String>) {
        val s = setorAtivo.value ?: return
        salvarOrdens(_ordens.value + (s.id to ids.distinct()))
        avisar(if (ids.isEmpty()) "Ordem automática." else "Ordem salva: ${ids.distinct().size} ruas.")
    }

    /** Estilo do mapa: "limpo" (claro e nítido) ou "osm" (OpenStreetMap padrão, se o limpo não carregar). */
    private val _estiloMapa = MutableStateFlow(prefs.getString("estilo_mapa2", "osm") ?: "osm")
    val estiloMapa: StateFlow<String> = _estiloMapa.asStateFlow()

    fun alternarMapaLimpo(limpo: Boolean) {
        val v = if (limpo) "limpo" else "osm"
        _estiloMapa.value = v
        prefs.edit().putString("estilo_mapa2", v).apply()
    }

    /**
     * Sensibilidade para o GPS dar a rua como terminada: 0 = fácil, 1 = normal, 2 = exigente.
     * (quanto da rua precisa ser coberto, maior buraco aceito, velocidade máxima de "varrendo")
     */
    private val _sensibilidade = MutableStateFlow(prefs.getInt("sensibilidade", 1))
    val sensibilidade: StateFlow<Int> = _sensibilidade.asStateFlow()
    fun definirSensibilidade(v: Int) {
        _sensibilidade.value = v.coerceIn(0, 2)
        prefs.edit().putInt("sensibilidade", _sensibilidade.value).apply()
    }
    private fun parametrosCobertura(): Triple<Double, Double, Double> = when (_sensibilidade.value) {
        0 -> Triple(0.75, 35.0, 1.1)
        2 -> Triple(0.92, 15.0, 0.7)
        else -> Triple(0.85, 25.0, 0.85)
    }

    /* ---------- Sem internet: ruas do setor guardadas no celular para desenhar o mapa ---------- */
    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online.asStateFlow()
    private val _ruasGuardadas = MutableStateFlow<List<LeitorDeFolha.Via>>(emptyList())
    val ruasGuardadas: StateFlow<List<LeitorDeFolha.Via>> = _ruasGuardadas.asStateFlow()

    private fun vigiarInternet() {
        try {
            val cm = app().getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val ativa = cm.activeNetwork
            val caps = ativa?.let { cm.getNetworkCapabilities(it) }
            _online.value = caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    _online.value = true
                    viewModelScope.launch { guardarRuasDosSetores() }
                }
                override fun onLost(network: android.net.Network) { _online.value = false }
            })
        } catch (e: Exception) {
        }
        viewModelScope.launch { delay(4000); guardarRuasDosSetores() }
    }

    private fun arquivoRuas(setorId: String) = File(File(app().filesDir, "mapa_offline").apply { mkdirs() }, "$setorId.json")

    private fun carregarRuasGuardadas(setorId: String?) {
        if (setorId == null) { _ruasGuardadas.value = emptyList(); return }
        viewModelScope.launch {
            _ruasGuardadas.value = withContext(Dispatchers.IO) {
                try {
                    val arq = arquivoRuas(setorId)
                    if (!arq.exists()) emptyList() else {
                        val a = JSONArray(arq.readText())
                        (0 until a.length()).map { i ->
                            val o = a.getJSONObject(i)
                            val p = o.getJSONArray("p")
                            LeitorDeFolha.Via(o.optString("n").ifBlank { null }, o.optString("t"), (0 until p.length()).map { j -> val q = p.getJSONArray(j); Ponto(q.getDouble(0), q.getDouble(1)) })
                        }
                    }
                } catch (e: Exception) {
                    emptyList()
                }
            }
        }
    }

    private var guardando = false

    /** Baixa (uma vez) as ruas em volta de cada setor, para o mapa funcionar sem internet. */
    private suspend fun guardarRuasDosSetores() {
        if (guardando || !_online.value) return
        guardando = true
        try {
            for (s in repository.setoresSync()) {
                val arq = arquivoRuas(s.id)
                if (arq.exists() && System.currentTimeMillis() - arq.lastModified() < 60L * 24 * 3600 * 1000) continue
                val ts = repository.trechosSync(s.id)
                val pts = ts.flatMap { it.pontos() }.ifEmpty { listOf(carrinho(s)) }
                val centro = Ponto(pts.map { it.lat }.average(), pts.map { it.lon }.average())
                val raio = ((pts.maxOfOrNull { Geo.dist(centro, it) } ?: 0.0) + 600).toInt().coerceIn(800, 2500)
                val vias = try { OsmService.viasDaRegiao(centro, raio) } catch (e: Exception) { null } ?: continue
                if (vias.isEmpty()) continue
                withContext(Dispatchers.IO) {
                    val a = JSONArray()
                    for (v in vias) {
                        val o = JSONObject()
                        o.put("n", v.nome ?: ""); o.put("t", v.tipo)
                        val p = JSONArray()
                        v.pts.forEach { q -> p.put(JSONArray().put(Math.round(q.lat * 1e6) / 1e6).put(Math.round(q.lon * 1e6) / 1e6)) }
                        o.put("p", p)
                        a.put(o)
                    }
                    arq.writeText(a.toString())
                }
                if (s.id == setorAtivo.value?.id) carregarRuasGuardadas(s.id)
                delay(3000)
            }
        } finally {
            guardando = false
        }
    }

    /* ---------- Diário do GPS: cada leitura e cada decisão da varrição, para ajustar com dados reais ---------- */
    private var diario: java.io.BufferedWriter? = null
    private var diarioLinhas = 0

    private fun pastaDiario() = File(app().filesDir, "diario").apply { mkdirs() }

    /** Arquivos do diário (mais novo primeiro). */
    fun arquivosDoDiario(): List<File> =
        pastaDiario().listFiles { f -> f.name.endsWith(".csv") }?.sortedByDescending { it.lastModified() } ?: emptyList()

    private fun abrirDiario(setorId: String) {
        try {
            fecharDiario()
            // apaga diários com mais de 40 dias
            val limite = System.currentTimeMillis() - 40L * 24 * 3600 * 1000
            pastaDiario().listFiles()?.forEach { if (it.lastModified() < limite) it.delete() }
            val dia = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            val arq = File(pastaDiario(), "gps_${dia}_$setorId.csv")
            val novo = !arq.exists()
            diario = java.io.BufferedWriter(java.io.FileWriter(arq, true))
            if (novo) diario?.write("hora,lat,lon,lat_gps,lon_gps,precisao_m,vel_ms,fase,rua,cobertura,evento\n")
            registrarNoDiario(posicaoAtual.value, "inicio sensibilidade=${_sensibilidade.value} livre=${_modoLivre.value} porRua=${_porRua.value}")
        } catch (e: Exception) {
            diario = null
        }
    }

    private fun registrarNoDiario(pos: PontoGps?, evento: String = "") {
        val w = diario ?: return
        try {
            val ex = _execucao.value
            val atual = ex?.let { passadaAtual(it) }
            val cob = atual?.let { _cobertura.value[it.second.id] }
            val pct = if (cob != null && cob.isNotEmpty()) cob.count { it == '1' } * 100 / cob.length else -1
            val hora = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            val rua = (atual?.second?.nomeRua ?: "").replace(",", " ")
            w.write(
                "$hora,${pos?.lat ?: ""},${pos?.lon ?: ""},${pos?.latBruta ?: ""},${pos?.lonBruta ?: ""}," +
                    "${pos?.precisaoMetros ?: ""},${pos?.velocidade ?: ""},${ex?.fase ?: ""},$rua,$pct,${evento.replace(",", ";")}\n"
            )
            diarioLinhas++
            if (evento.isNotEmpty() || diarioLinhas % 30 == 0) w.flush()
        } catch (e: Exception) {
        }
    }

    private fun fecharDiario() {
        try { diario?.flush(); diario?.close() } catch (e: Exception) { }
        diario = null
    }

    /**
     * Ordem livre: o app segue por onde a equipe anda (a próxima rua é a mais perto no sentido em que ela vai).
     * Desligado: segue a ordem calculada pelo app.
     */
    private val _modoLivre = MutableStateFlow(prefs.getBoolean("modo_livre", true))
    val modoLivre: StateFlow<Boolean> = _modoLivre.asStateFlow()

    fun alternarModoLivre(v: Boolean) {
        _modoLivre.value = v
        prefs.edit().putBoolean("modo_livre", v).apply()
        avisar(if (v) "Ordem livre: o app segue por onde vocês andam." else "Ordem do app.")
    }

    /* ---------- Cobertura pelo GPS: o pedaço de cada rua por onde a equipe realmente passou varrendo ---------- */
    private val passoCob = 10.0
    /** trechoId -> "0011101…" (cada caractere é um pedaço de ~10 m; 1 = passou) */
    private val _cobertura = MutableStateFlow(carregarCobertura())
    val cobertura: StateFlow<Map<String, String>> = _cobertura.asStateFlow()
    private var ultimoSalvarCob = 0L
    private var ultimaProj: Triple<String, Double, Long>? = null
    private val rastro = ArrayDeque<Pair<Long, Ponto>>()
    private val concluidasGps = mutableSetOf<String>()
    private var trechoSeguido: String? = null
    private var vezesSeguido = 0

    private fun carregarCobertura(): Map<String, String> = try {
        if (prefs.getString("cob_dia", "") != hoje()) emptyMap() else {
            val o = JSONObject(prefs.getString("cob", "{}") ?: "{}")
            o.keys().asSequence().associateWith { o.getString(it) }
        }
    } catch (e: Exception) {
        emptyMap()
    }

    private fun salvarCobertura(m: Map<String, String>, forcar: Boolean = false) {
        _cobertura.value = m
        val agora = System.currentTimeMillis()
        if (forcar || agora - ultimoSalvarCob > 15_000) {
            ultimoSalvarCob = agora
            val o = JSONObject()
            m.forEach { (k, v) -> o.put(k, v) }
            prefs.edit().putString("cob_dia", hoje()).putString("cob", o.toString()).apply()
        }
    }

    private fun limparCobertura(ids: Collection<String>? = null) {
        salvarCobertura(if (ids == null) emptyMap() else _cobertura.value - ids.toSet(), forcar = true)
        if (ids == null) concluidasGps.clear() else concluidasGps.removeAll(ids.toSet())
    }

    /**
     * Velocidade dos últimos ~30 s (m/s), pelo deslocamento de ponta a ponta (o tremido do GPS não conta).
     * Varrendo: ~0,3 m/s. Andando: ~1,2 m/s. Null se ainda não dá para saber.
     */
    private fun velocidadeMedia(): Double? {
        if (rastro.size < 3) return null
        val span = (rastro.last().first - rastro.first().first) / 1000.0
        if (span < 15) return null
        return Geo.dist(rastro.first().second, rastro.last().second) / span
    }

    /** Para onde a pessoa está indo (pelo caminho dos últimos ~15 m), em graus. */
    private fun rumoMovimento(p: Ponto): Double? {
        for (i in rastro.indices.reversed()) {
            val q = rastro.elementAt(i).second
            if (Geo.dist(q, p) >= 15) return Geo.rumo(q, p)
        }
        return null
    }

    private fun difAngulo(a: Double, b: Double): Double {
        val d = Math.abs(((a - b) % 360 + 360) % 360)
        return if (d > 180) 360 - d else d
    }

    /**
     * Marca o pedaço da rua onde a pessoa está, se ela estiver varrendo (devagar e com GPS bom).
     * Quando quase toda a rua foi coberta, sem buraco grande, a rua é dada como terminada.
     * Devolve a rua em que a pessoa está varrendo (ou null).
     */
    private fun registrarCobertura(ex: ExecucaoRota, pos: PontoGps, p: Ponto): String? {
        if (!ex.porRua || emPausa.value) return null
        val simulado = modoSimulador.value
        if (!simulado) {
            if (pos.precisaoMetros > 25f) return null
            val v = velocidadeMedia() ?: return null         // ainda sem dados suficientes
            if (v > parametrosCobertura().third) return null   // andando rápido: indo de um lugar a outro, não varrendo
        }
        val tol = pos.precisaoMetros.toDouble().coerceIn(10.0, 18.0)
        val fora = _foraHoje.value
        val achado = trechos.value
            .filter { it.ladosPendentes() > 0 && it.id !in fora && it.id !in concluidasGps }
            .map { it to Geo.projetar(p, it.pontos()) }
            .filter { it.second.distancia <= tol }
            .minByOrNull { it.second.distancia }
        if (achado == null) {
            ultimaProj = null
            return null
        }
        val (t, pr) = achado
        val n = maxOf(1, Math.ceil(pr.total / passoCob).toInt())
        val passo = pr.total / n
        val antes = _cobertura.value[t.id]?.takeIf { it.length == n } ?: "0".repeat(n)
        val arr = antes.toCharArray()
        val k = (pr.avanco / passo).toInt().coerceIn(0, n - 1)
        val agora = System.currentTimeMillis()
        val ant = ultimaProj
        if (ant != null && ant.first == t.id && (simulado || (agora - ant.third < 45_000 && Math.abs(ant.second - pr.avanco) < 60))) {
            val k0 = (ant.second / passo).toInt().coerceIn(0, n - 1)
            for (i in minOf(k0, k)..maxOf(k0, k)) arr[i] = '1'
        } else {
            arr[k] = '1'
        }
        ultimaProj = Triple(t.id, pr.avanco, agora)
        val depois = String(arr)
        if (depois != antes) salvarCobertura(_cobertura.value + (t.id to depois))

        // Terminou de verdade? 85% da rua coberta e nenhum buraco maior que ~25 m
        val feitos = depois.count { it == '1' }
        val maiorBuraco = (depois.split('1').maxOfOrNull { it.length } ?: 0) * passo
        val (fracao, buraco, _) = parametrosCobertura()
        if (_concluirSozinho.value && feitos >= Math.ceil(n * fracao) && maiorBuraco <= maxOf(buraco, passo * 1.01)) {
            registrarNoDiario(pos, "gps_terminou ${t.nomeRua.replace(",", " ")} ${feitos * 100 / n}%")
            concluidasGps.add(t.id)
            salvarCobertura(_cobertura.value + (t.id to "1".repeat(n)), forcar = true)
            val atualId = passadaAtual(ex)?.second?.id
            if (t.id == atualId) {
                concluirPassada(auto = true)
            } else {
                vibrar(100, 60, 100)
                falar("${t.nomeRua} concluída.")
                viewModelScope.launch {
                    repository.marcarFeito(t.id, true)
                    replanejarResto(t.id, "${t.nomeRua}: concluída pelo GPS ✓")
                }
            }
            return null
        }
        return t.id
    }

    /** Ordem livre: escolhe a próxima rua — a mais perto, de preferência no sentido em que a pessoa está indo. */
    private fun proximaPorDirecao(plano: List<Passada>, indice: Int, p: Ponto?): List<Passada> {
        if (p == null || indice >= plano.size - 1) return plano
        val resto = plano.drop(indice)
        val h = rumoMovimento(p)
        val mapa = trechos.value.associateBy { it.id }
        var melhor = -1
        var melhorDir = 0
        var melhorNota = Double.MAX_VALUE
        resto.forEachIndexed { i, ps ->
            val t = mapa[ps.trechoId] ?: return@forEachIndexed
            val pts = t.pontos()
            val naRua = Geo.projetar(p, pts).distancia < 15
            for (dir in 0..1) {
                val o = RouteEngine.orientado(t, dir)
                val nota = if (naRua && h != null) {
                    // Já está nela: o sentido é o mesmo em que a pessoa anda
                    difAngulo(h, Geo.rumoNoAvanco(o, Geo.projetar(p, o).avanco)) / 10.0
                } else {
                    val d = Geo.dist(p, o.first())
                    val ang = if (h != null && d > 15) difAngulo(h, Geo.rumo(p, o.first())) else 0.0
                    d * (1 + 0.8 * ang / 180.0)
                }
                if (nota < melhorNota) { melhorNota = nota; melhor = i; melhorDir = dir }
            }
        }
        if (melhor < 0) return plano
        val escolhida = resto[melhor].copy(dir = melhorDir)
        return plano.take(indice) + escolhida + resto.filterIndexed { i, _ -> i != melhor }
    }

    fun alternarPorRua(v: Boolean) {
        if (_execucao.value != null) return avisar("Encerre a varrição antes.")
        _porRua.value = v
        prefs.edit().putBoolean("por_rua", v).apply()
    }

    val resumoSetor: StateFlow<ResumoSetor> = combine(trechos, execucoes, ocorrencias, pausas) { lt, le, lo, lp ->
        val totalLados = lt.sumOf { it.lados.coerceIn(1, 2) }
        val feitos = totalLados - lt.sumOf { it.ladosPendentes() }
        ResumoSetor(
            totalTrechos = totalLados,
            trechosConcluidos = feitos,
            trechosPendentes = totalLados - feitos,
            percentualConcluido = if (totalLados > 0) feitos * 100f / totalLados else 0f,
            distanciaTotalMetros = le.sumOf { it.distanciaPercorridaMetros },
            tempoTotalSegundos = le.sumOf { it.duracaoSegundos },
            totalOcorrencias = lo.size,
            totalPausas = lp.size
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ResumoSetor(0, 0, 0, 0f, 0.0, 0L, 0, 0))

    val estatisticasRuas: StateFlow<List<EstatisticaRua>> = combine(trechos, execucoes) { t, e ->
        AnalyticsLearningService.gerarEstatisticasPorRua(t, e)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sugestoesAprendizado: StateFlow<List<SugestaoAprendizado>> = combine(historicoSessoes, execucoes) { h, e ->
        AnalyticsLearningService.gerarSugestoesAprendizado(h, e)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var ultimaPos: PontoGps? = null

    init {
        viewModelScope.launch {
            repository.inicializarSeNecessario()
            repository.adicionarSetoresQueFaltam(prefs.getStringSet("setores_apagados", emptySet())!!.toSet())
            carregarTrechosIniciais()
            localizarCarrinhos()
            completarAltitudes()
        }
        _execucao.value?.let { _setorIdSelecionado.value = it.setorId; abrirDiario(it.setorId) }
        vigiarInternet()
        viewModelScope.launch { setorAtivo.collect { s -> carregarRuasGuardadas(s?.id) } }
        viewModelScope.launch { posicaoAtual.filterNotNull().collect { acompanhar(it) } }
    }

    /**
     * Trechos que já vêm prontos no app: as ruas azuis das folhas da Prefeitura,
     * encaixadas no mapa do OpenStreetMap. Só entram em setor que ainda está sem trechos.
     */
    private suspend fun carregarTrechosIniciais(forcar: String? = null): Boolean {
        val txt = try {
            app().assets.open("setores_iniciais.json").bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            return false
        }
        var achou = false
        try {
            val raiz = JSONObject(txt)
            val versao = raiz.optInt("versao", 1)
            if (forcar == null && prefs.getInt("trechos_iniciais", 0) >= versao) return false
            val arr = raiz.optJSONArray("setores") ?: return false
            for (i in 0 until arr.length()) {
                val so = arr.getJSONObject(i)
                val codigo = so.getString("codigo")
                if (forcar != null && forcar != codigo) continue
                val s = repository.setor(codigo) ?: continue
                achou = true
                val atuais = repository.trechosSync(codigo)
                val mexeu = prefs.getBoolean("editou_$codigo", false)
                val lt = so.getJSONArray("trechos")
                // Só troca os trechos se os da folha mudaram (não perde o progresso dos outros setores)
                val assinatura = lt.toString().hashCode()
                val antes = prefs.getInt("assinatura_$codigo", 0)
                val iguais = antes == assinatura || (antes == 0 && atuais.size == lt.length())
                if (antes != assinatura) prefs.edit().putInt("assinatura_$codigo", assinatura).apply()
                if (forcar != null || atuais.isEmpty() || (!mexeu && !iguais)) {
                    val novos = (0 until lt.length()).mapNotNull { k ->
                        val to = lt.getJSONObject(k)
                        val pa = to.getJSONArray("pts")
                        val pts = (0 until pa.length()).map { j -> val q = pa.getJSONArray(j); Ponto(q.getDouble(0), q.getDouble(1)) }
                        if (pts.size < 2) null else novoTrecho(codigo, to.optString("nome", "Trecho ${k + 1}"), pts, to.optInt("lados", 2), k + 1)
                    }
                    repository.trocarTrechosDoSetor(codigo, novos)
                    prefs.edit().putBoolean("editou_$codigo", false).apply()
                }
                val c = so.optJSONArray("carrinho")
                if (!s.carrinhoConfirmado && c != null) {
                    val lat = c.getDouble(0)
                    val lon = c.getDouble(1)
                    repository.salvarSetor(
                        s.copy(
                            pontoRetiradaLat = lat, pontoRetiradaLon = lon,
                            pontoDevolucaoLat = if (s.devolucaoSeparada) s.pontoDevolucaoLat else lat,
                            pontoDevolucaoLon = if (s.devolucaoSeparada) s.pontoDevolucaoLon else lon,
                            geocodificado = true
                        )
                    )
                }
            }
            if (forcar == null) prefs.edit().putInt("trechos_iniciais", versao).apply()
        } catch (e: Exception) {
        }
        return achou
    }

    /** Volta os trechos do setor para os da folha da Prefeitura que vêm no app. */
    fun restaurarTrechosDaFolha() {
        val s = setorAtivo.value ?: return
        if (_execucao.value != null) return avisar("Encerre a varrição antes.")
        viewModelScope.launch {
            if (carregarTrechosIniciais(s.id)) {
                avisar("Trechos da folha restaurados.")
                completarAltitudes()
            } else avisar("Este setor não tem trechos da folha no app.")
        }
    }

    fun temTrechosDaFolha(id: String) = id == RotaVarredorRepository.SETOR_0091 || id == RotaVarredorRepository.SETOR_0033

    private fun novoTrecho(setorId: String, nome: String, pts: List<Ponto>, lados: Int, ordem: Int) = TrechoEntity(
        id = UUID.randomUUID().toString(), ruaId = nome, setorId = setorId, nomeRua = nome,
        ordemPlanejada = ordem,
        pontoInicialLat = pts.first().lat, pontoInicialLon = pts.first().lon,
        pontoFinalLat = pts.last().lat, pontoFinalLon = pts.last().lon,
        numInicialEstimado = 0, numFinalEstimado = 0,
        distanciaEstimadaMetros = Geo.comprimento(pts),
        geometriaJson = Geo.paraJson(pts),
        lados = lados.coerceIn(1, 2)
    )

    /* ---------- Voz, turno, lados e previsão ---------- */
    fun alternarVoz(ligar: Boolean) {
        _vozLigada.value = ligar
        voz.ligada = ligar
        prefs.edit().putBoolean("voz", ligar).apply()
        if (ligar) voz.falar("Voz ligada.")
    }

    private fun falar(texto: String) {
        voz.ligada = _vozLigada.value
        voz.falar(texto)
    }

    fun definirTurno(inicioMin: Int, fimMin: Int) {
        val ini = inicioMin.coerceIn(0, 23 * 60 + 30)
        val fim = fimMin.coerceIn(ini + 30, 24 * 60)
        _turno.value = ini to fim
        prefs.edit().putInt("turno_ini", ini).putInt("turno_fim", fim).apply()
    }

    /** Muda todos os trechos do setor para 2 lados ou 1 lado de uma vez. */
    fun definirLadosDoSetor(lados: Int) {
        val s = setorAtivo.value ?: return
        if (_execucao.value != null) return avisar("Encerre a varrição antes.")
        val n = lados.coerceIn(1, 2)
        prefs.edit().putBoolean("editou_${s.id}", true).apply()
        viewModelScope.launch {
            repository.salvarTrechos(repository.trechosSync(s.id).map { it.copy(lados = n) })
            avisar(if (n == 2) "Setor com os 2 lados de cada rua." else "Setor com 1 lado por rua.")
        }
    }

    /** Minutos que faltam e hora prevista de término da varrição em andamento. */
    fun previsao(ex: ExecucaoRota): Pair<Int, Long> {
        val s = setorAtivo.value ?: return 0 to System.currentTimeMillis()
        val resto = ex.plano.drop(ex.indice)
        val pos = posicaoAtual.value
        val o = if (pos != null) RouteEngine.Local(ponto(pos), null) else origem(s)
        val min = RouteEngine.estimarMinutos(resto, trechos.value, o, destino(s), ritmoVarrer.value)
        return min to System.currentTimeMillis() + min * 60_000L
    }

    /** Hora de fim do turno de hoje, em milissegundos. */
    fun fimDoTurnoHoje(): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, _turno.value.second / 60)
        c.set(Calendar.MINUTE, _turno.value.second % 60)
        c.set(Calendar.SECOND, 0)
        return c.timeInMillis
    }

    private fun descreverPassada(p: Passada, t: TrechoEntity): String =
        if (_execucao.value?.porRua != false || t.lados.coerceIn(1, 2) == 1) "${t.nomeRua}."
        else "${t.nomeRua}, sarjeta à sua ${RouteEngine.ladoDaMao(p.lado, p.dir)}."

    /* ---------- Trocar de rua no meio do caminho ---------- */
    private fun limparDeteccao() {
        _ruaDetectada.value = null
        deteccaoId = null
        deteccaoVezes = 0
    }

    /** Se a pessoa está andando em cima de outra rua que falta, oferece trocar (depois de 3 leituras seguidas). */
    private fun detectarOutraRua(ex: ExecucaoRota, p: Ponto, precisao: Float, distAtual: Double) {
        if (precisao > 20f || distAtual < 25) {
            if (distAtual < 15) limparDeteccao()
            return
        }
        val pendentes = ex.plano.drop(ex.indice + 1).map { it.trechoId }.toSet()
        val candidato = trechos.value
            .filter { it.id in pendentes }
            .map { it to Geo.projetar(p, it.pontos()) }
            .filter { (_, pr) -> pr.distancia < 12 }
            .minByOrNull { (_, pr) -> pr.distancia }?.first
        if (candidato == null || candidato.id == deteccaoRecusada) {
            deteccaoId = null; deteccaoVezes = 0
            return
        }
        if (candidato.id == deteccaoId) deteccaoVezes++ else { deteccaoId = candidato.id; deteccaoVezes = 1 }
        if (deteccaoVezes >= 3 && _ruaDetectada.value?.id != candidato.id) {
            _ruaDetectada.value = candidato
            vibrar(60, 60, 60)
            falar("Parece que vocês estão na ${candidato.nomeRua}. Quer trocar?")
        }
    }

    fun recusarDeteccao() {
        deteccaoRecusada = _ruaDetectada.value?.id
        limparDeteccao()
    }

    /** Ruas que ainda faltam na varrição, da mais perto para a mais longe. */
    fun ruasQueFaltam(): List<Pair<TrechoEntity, Double>> {
        val ex = _execucao.value ?: return emptyList()
        val p = posicaoAtual.value?.let { ponto(it) }
        val ids = ex.plano.drop(ex.indice).map { it.trechoId }.distinct()
        val mapa = trechos.value.associateBy { it.id }
        return ids.mapNotNull { mapa[it] }
            .map { t -> t to (if (p != null) Geo.projetar(p, t.pontos()).distancia else 0.0) }
            .sortedBy { it.second }
    }

    /** A equipe quer fazer agora outra rua: ela vira a atual e o resto é refeito a partir do fim dela. */
    fun trocarPara(trechoId: String, dirForcado: Int? = null, silencioso: Boolean = false) {
        val ex = _execucao.value ?: return
        val s = setorAtivo.value ?: return
        val t = trechos.value.find { it.id == trechoId } ?: return
        val pos = posicaoAtual.value?.let { ponto(it) }
        val pts = t.pontos()
        // Entra pela ponta mais perto de onde a pessoa está (ou no sentido em que ela já está varrendo)
        val dir = dirForcado ?: if (pos != null && Geo.dist(pos, pts.last()) < Geo.dist(pos, pts.first())) 1 else 0
        val restoAntigo = ex.plano.drop(ex.indice)
        val daRua = restoAntigo.filter { it.trechoId == trechoId }
        val lados = if (ex.porRua) listOf(0) else (0 until t.lados.coerceIn(1, 2)).filter { !t.ladoFeito(it) }.ifEmpty { listOf(0) }
        val escolhida = (daRua.ifEmpty { lados.map { Passada(trechoId, it, 0) } })
            .mapIndexed { i, p -> p.copy(dir = if (i % 2 == 0) dir else 1 - dir) }
        val outras = restoAntigo.filter { it.trechoId != trechoId }
        viewModelScope.launch {
            val ultima = escolhida.last()
            val fimRua = RouteEngine.orientado(t, ultima.dir).last()
            val base = trechos.value.filter { tr -> outras.any { it.trechoId == tr.id } }.let { if (ex.porRua) RouteEngine.porRua(it) else it }
            val ordem = ordemManual.value.filter { id -> outras.any { it.trechoId == id } }
            val seq = withContext(Dispatchers.Default) { planejar(base, RouteEngine.Local(fimRua, null), destino(s), ordem) }
            // Mantém só passadas que ainda faltavam (no modo lado a lado, os lados certos)
            val pendentes = outras.map { it.trechoId to it.lado }.toSet()
            val novoResto = if (ex.porRua) seq else seq.filter { (it.trechoId to it.lado) in pendentes }
            val novo = ex.plano.take(ex.indice) + escolhida + novoResto
            val perto = pos != null && Geo.dist(pos, RouteEngine.orientado(t, escolhida.first().dir).first()) < 25
            _execucao.value = ex.copy(
                plano = novo,
                fase = if (perto) FaseExecucao.VARRENDO else FaseExecucao.INDO,
                inicioPassada = System.currentTimeMillis(), progresso = 0.0, fora = false
            )
            limparDeteccao()
            deteccaoRecusada = null
            salvarExecucao()
            vibrar(80)
            falar(if (silencioso) "Agora: ${t.nomeRua}." else "Certo. Agora: ${t.nomeRua}.")
            posicaoAtual.value?.let { acompanhar(it) }
        }
    }

    /** "Você está na Rua X, perto da Rua Y": rua do setor mais perto da pessoa. */
    fun ondeEstou(pos: PontoGps): Pair<String, String?>? {
        val p = ponto(pos)
        val lista = trechos.value.map { it to Geo.projetar(p, it.pontos()) }.sortedBy { it.second.distancia }
        val (t, pr) = lista.firstOrNull() ?: return null
        val limite = maxOf(20.0, minOf(pos.precisaoMetros.toDouble(), 35.0))
        if (pr.distancia > limite) {
            return "Fora das ruas do setor" to "A ${pr.distancia.toInt()} m da ${t.nomeRua}"
        }
        val perto = lista.drop(1).firstOrNull { it.first.nomeRua != t.nomeRua && it.second.distancia < 60 }
        return t.nomeRua to perto?.let { "Perto da ${it.first.nomeRua}" }
    }

    override fun onCleared() {
        voz.encerrar()
        super.onCleared()
    }

    /* ---------- Utilidades ---------- */
    private fun app() = getApplication<Application>()

    fun avisar(msg: String) = Toast.makeText(app(), msg, Toast.LENGTH_SHORT).show()

    private fun vibrar(vararg padrao: Long) {
        try {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (app().getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                app().getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            val p = longArrayOf(0L) + padrao
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v?.vibrate(VibrationEffect.createWaveform(p, -1))
            } else {
                v?.vibrate(p, -1)
            }
        } catch (e: Exception) {
        }
    }

    private fun hoje(): String {
        val c = Calendar.getInstance()
        return "%04d-%02d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    private fun setorDoDiaPadrao(): String =
        when (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1) {
            1, 4 -> RotaVarredorRepository.SETOR_0033
            else -> RotaVarredorRepository.SETOR_0091
        }

    fun diaDeHoje(): Int = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1

    fun carrinho(s: SetorEntity) = Ponto(s.pontoRetiradaLat, s.pontoRetiradaLon)
    fun devolucao(s: SetorEntity) =
        if (s.devolucaoSeparada) Ponto(s.pontoDevolucaoLat, s.pontoDevolucaoLon) else carrinho(s)

    private fun origem(s: SetorEntity) = RouteEngine.Local(carrinho(s), s.elevCarrinho)
    private fun destino(s: SetorEntity) =
        if (s.devolucaoSeparada) RouteEngine.Local(devolucao(s), s.elevDevolucao) else origem(s)

    private fun ponto(p: PontoGps) = Ponto(p.lat, p.lon)

    /* ---------- Setor ---------- */
    fun selecionarSetor(id: String) {
        if (_execucao.value != null && _execucao.value?.setorId != id) {
            avisar("Encerre a varrição atual antes de trocar de setor.")
            return
        }
        _setorIdSelecionado.value = id
        prefs.edit().putString("setor", id).apply()
        _modoMapa.value = ModoMapa.VER
        _montagem.value = Montagem()
    }

    fun permissaoConcedida() = gpsManager.iniciarGpsReal()

    fun alternarModoSimulador(simulador: Boolean) {
        gpsManager.setModoSimulador(simulador)
        if (simulador) {
            val s = setorAtivo.value ?: return
            if (posicaoAtual.value == null) gpsManager.setPosicaoManual(carrinho(s))
        }
    }

    fun alternarConcluirSozinho(v: Boolean) {
        _concluirSozinho.value = v
        prefs.edit().putBoolean("auto", v).apply()
    }

    private suspend fun localizarCarrinhos() {
        repository.setoresSync().filter { !it.carrinhoConfirmado && !it.geocodificado && it.enderecoCarrinho.isNotBlank() }
            .forEach { s ->
                val p = OsmService.geocodificar(s.enderecoCarrinho) ?: return@forEach
                repository.salvarSetor(
                    s.copy(
                        pontoRetiradaLat = p.lat, pontoRetiradaLon = p.lon,
                        pontoDevolucaoLat = if (s.devolucaoSeparada) s.pontoDevolucaoLat else p.lat,
                        pontoDevolucaoLon = if (s.devolucaoSeparada) s.pontoDevolucaoLon else p.lon,
                        geocodificado = true
                    )
                )
            }
    }

    fun buscarEnderecoCarrinho(endereco: String, setorId: String? = null) {
        val id = setorId ?: setorAtivo.value?.id ?: return
        viewModelScope.launch {
            val p = OsmService.geocodificar(endereco)
            if (p == null) {
                avisar("Não achei esse endereço. Marque o ponto do carrinho no mapa.")
                return@launch
            }
            // Lê o setor de novo do banco (pode ter mudado enquanto buscava o endereço)
            val s = repository.setor(id) ?: return@launch
            repository.salvarSetor(
                s.copy(
                    enderecoCarrinho = endereco, pontoRetiradaLat = p.lat, pontoRetiradaLon = p.lon,
                    pontoDevolucaoLat = if (s.devolucaoSeparada) s.pontoDevolucaoLat else p.lat,
                    pontoDevolucaoLon = if (s.devolucaoSeparada) s.pontoDevolucaoLon else p.lon,
                    geocodificado = true, elevCarrinho = null
                )
            )
            avisar("Endereço achado. Confira no mapa.")
        }
    }

    private suspend fun completarAltitudes() {
        for (s in repository.setoresSync()) {
            val pendentes = repository.trechosSync(s.id).filter { it.elevInicio == null || it.elevFim == null }
            for (t in pendentes) buscarAltitude(t)
            if (s.elevCarrinho == null && s.carrinhoConfirmado) {
                OsmService.altitudes(listOf(carrinho(s)))?.let { repository.salvarSetor(s.copy(elevCarrinho = it[0])) }
            }
        }
    }

    private suspend fun buscarAltitude(t: TrechoEntity) {
        val pts = t.pontos()
        val e = OsmService.altitudes(listOf(pts.first(), pts.last())) ?: return
        repository.salvarTrecho(t.copy(elevInicio = e[0], elevFim = e[1]))
    }

    /** Usa o GPS para marcar onde o carrinho fica. */
    fun carrinhoAqui(devolucao: Boolean = false) {
        val s = setorAtivo.value ?: return
        val p = posicaoAtual.value
        if (p == null) {
            avisar("Esperando o GPS… vá para um lugar aberto.")
            return
        }
        salvarPontoCarrinho(s, ponto(p), devolucao)
    }

    fun marcarCarrinhoNoMapa(devolucao: Boolean = false) {
        _modoMapa.value = if (devolucao) ModoMapa.DEVOLUCAO else ModoMapa.CARRINHO
    }

    fun cancelarModo() {
        _modoMapa.value = ModoMapa.VER
        _montagem.value = Montagem()
    }

    private fun salvarPontoCarrinho(s: SetorEntity, p: Ponto, devolucao: Boolean) {
        viewModelScope.launch {
            val e = OsmService.altitudes(listOf(p))?.firstOrNull()
            val novo = if (devolucao) {
                s.copy(devolucaoSeparada = true, pontoDevolucaoLat = p.lat, pontoDevolucaoLon = p.lon, elevDevolucao = e)
            } else {
                s.copy(
                    pontoRetiradaLat = p.lat, pontoRetiradaLon = p.lon, carrinhoConfirmado = true, elevCarrinho = e,
                    pontoDevolucaoLat = if (s.devolucaoSeparada) s.pontoDevolucaoLat else p.lat,
                    pontoDevolucaoLon = if (s.devolucaoSeparada) s.pontoDevolucaoLon else p.lon
                )
            }
            repository.salvarSetor(novo)
        }
        _modoMapa.value = ModoMapa.VER
        avisar(if (devolucao) "Ponto de entrega do carrinho salvo." else "Ponto do carrinho salvo.")
    }

    fun devolucaoNoMesmoLugar() {
        val s = setorAtivo.value ?: return
        viewModelScope.launch {
            repository.salvarSetor(
                s.copy(devolucaoSeparada = false, pontoDevolucaoLat = s.pontoRetiradaLat, pontoDevolucaoLon = s.pontoRetiradaLon)
            )
        }
    }

    fun atualizarSetor(diasSemana: String, periodo: String) {
        val s = setorAtivo.value ?: return
        viewModelScope.launch { repository.salvarSetor(s.copy(diasSemana = diasSemana, periodo = periodo)) }
    }

    /** Novo setor: código, dias, endereço do carrinho e (se quiser) as fotos da folha da Prefeitura. */
    fun criarSetor(codigo: String, endereco: String, dias: String, periodo: String, fotos: List<Uri> = emptyList()): Boolean {
        val cod = codigo.trim().uppercase().replace(" ", "")
        if (cod.isBlank()) { avisar("Digite o código do setor (está na folha)."); return false }
        if (todosSetores.value.any { it.id == cod }) { avisar("Esse setor já existe."); return false }
        if (_execucao.value != null) { avisar("Encerre a varrição antes."); return false }
        val base = setorAtivo.value?.let { carrinho(it) } ?: Ponto(-23.54, -46.47)
        viewModelScope.launch {
            val novo = SetorEntity(
                id = cod, codigo = cod, nome = "Setor $cod", descricao = "Varrição manual de sarjetas",
                pontoRetiradaLat = base.lat, pontoRetiradaLon = base.lon, pontoRetiradaNome = endereco.ifBlank { "Ponto do carrinho" },
                pontoDevolucaoLat = base.lat, pontoDevolucaoLon = base.lon, pontoDevolucaoNome = endereco.ifBlank { "Ponto do carrinho" },
                dataCriacao = System.currentTimeMillis(),
                diasSemana = dias, periodo = periodo, enderecoCarrinho = endereco
            )
            var atual = novo
            repository.salvarSetor(atual)
            if (fotos.isNotEmpty()) {
                val chaves = guardarFotos(cod, fotos)
                if (chaves.isNotEmpty()) { atual = atual.copy(folhas = chaves.joinToString(",")); repository.salvarSetor(atual) }
            }
            // Endereço do carrinho: também diz em que região procurar as ruas da foto
            if (endereco.isNotBlank()) {
                val p = OsmService.geocodificar(endereco)
                if (p != null) {
                    atual = atual.copy(
                        pontoRetiradaLat = p.lat, pontoRetiradaLon = p.lon, pontoDevolucaoLat = p.lat, pontoDevolucaoLon = p.lon,
                        geocodificado = true
                    )
                    repository.salvarSetor(atual)
                }
            }
            selecionarSetor(cod)
            if (atual.folhas.isNotBlank()) lerFolha(setorId = cod)
            else avisar("Setor $cod criado. Agora marque o carrinho e as ruas.")
        }
        return true
    }

    /* ---------- Ler a folha pela foto: acha as ruas destacadas e põe no setor ---------- */
    data class LeituraFolha(
        val etapa: String = "",
        val fim: Boolean = false,
        val ok: Boolean = false,
        val ruas: List<String> = emptyList(),
        val trechos: Int = 0,
        val metros: Double = 0.0,
        val erro: String? = null
    )

    private val _leitura = MutableStateFlow<LeituraFolha?>(null)
    val leitura: StateFlow<LeituraFolha?> = _leitura.asStateFlow()
    private var antesDaLeitura: Pair<String, List<TrechoEntity>>? = null

    fun fecharLeitura() { _leitura.value = null }

    /** Abre a foto da folha já reduzida (lado maior com até 1400 pixels). */
    private fun abrirImagemDaFolha(chave: String): LeitorDeFolha.Imagem? = try {
        val res = folhaRecurso(chave)
        val caminho = chave.removePrefix("arquivo:")
        val op = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        if (res != null) BitmapFactory.decodeResource(app().resources, res, op) else BitmapFactory.decodeFile(caminho, op)
        var amostra = 1
        while (maxOf(op.outWidth, op.outHeight) / (amostra * 2) >= 1400) amostra *= 2
        val op2 = BitmapFactory.Options().apply { inSampleSize = amostra; inScaled = false }
        var bmp = (if (res != null) BitmapFactory.decodeResource(app().resources, res, op2) else BitmapFactory.decodeFile(caminho, op2))
        if (bmp != null) {
            val f = 1400.0 / maxOf(bmp.width, bmp.height)
            if (f < 1) bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt(), (bmp.height * f).toInt(), true)
            val px = IntArray(bmp.width * bmp.height)
            bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            LeitorDeFolha.Imagem(bmp.width, bmp.height, px)
        } else null
    } catch (e: Throwable) {
        null
    }

    /**
     * Lê a foto da folha do setor: acha as ruas destacadas, encaixa no mapa e troca os trechos do setor
     * pelas ruas achadas (com os nomes). Dá para desfazer.
     */
    fun lerFolha(chave: String? = null, setorId: String? = null) {
        val id = setorId ?: setorAtivo.value?.id ?: return
        if (_execucao.value != null) return avisar("Encerre a varrição antes.")
        if (_leitura.value?.fim == false) return
        viewModelScope.launch {
            val s = repository.setor(id) ?: return@launch
            val k = chave ?: folhasDoSetor(s.folhas).firstOrNull()
            if (k == null) { avisar("Ponha a foto da folha primeiro."); return@launch }
            _leitura.value = LeituraFolha("Abrindo a foto…")
            val img = withContext(Dispatchers.IO) { abrirImagemDaFolha(k) }
            if (img == null) { _leitura.value = LeituraFolha(fim = true, erro = "Não consegui abrir a foto."); return@launch }
            // Onde procurar: carrinho (se o endereço foi achado), senão onde a pessoa está
            val pos = posicaoAtual.value
            val centro = when {
                s.geocodificado || s.carrinhoConfirmado -> carrinho(s)
                pos != null -> ponto(pos)
                else -> carrinho(s)
            }
            _leitura.value = LeituraFolha("Baixando o mapa da região…")
            val vias = try { OsmService.viasDaRegiao(centro, 2500) } catch (e: Exception) { null }
            if (vias.isNullOrEmpty()) {
                _leitura.value = LeituraFolha(fim = true, erro = "Sem internet para baixar o mapa da região. Tente de novo com internet.")
                return@launch
            }
            val r = withContext(Dispatchers.Default) {
                try {
                    LeitorDeFolha.ler(img, vias, centro) { etapa -> _leitura.value = LeituraFolha(etapa) }
                } catch (e: Throwable) {
                    null
                }
            }
            val confiavel = r != null && r.trechos.isNotEmpty() && r.acerto >= 0.6 && (r.confianca >= 6.5 || (r.confianca >= 5.5 && r.acerto >= 0.8))
            if (r == null || !confiavel) {
                _leitura.value = LeituraFolha(
                    fim = true,
                    erro = "Não consegui encaixar a foto no mapa.\n\n" +
                        "• Funciona melhor com o print do PDF da folha (o mapa com as ruas em vermelho e amarelo).\n" +
                        "• Se for foto do papel: de cima, com a folha inteira, reta e com boa luz.\n" +
                        "• Confira o endereço do carrinho: o app procura as ruas perto dele.\n" +
                        "• Ou marque as ruas à mão no mapa."
                )
                return@launch
            }
            antesDaLeitura = id to repository.trechosSync(id)
            val novos = r.trechos.mapIndexed { i, t -> novoTrecho(id, t.nome, t.pts, 2, i + 1) }
            repository.trocarTrechosDoSetor(id, novos)
            prefs.edit().putBoolean("editou_$id", true).apply()
            selecionarSetor(id)
            if (maxOf(img.w, img.h) < 900) avisar("A foto está pequena: ruas curtas podem ter ficado de fora. Um print maior ajuda.")
            _leitura.value = LeituraFolha(
                fim = true, ok = true,
                ruas = r.trechos.map { it.nome }.distinct().sorted(),
                trechos = r.trechos.size,
                metros = r.trechos.sumOf { it.metros }
            )
            completarAltitudes()
        }
    }

    /** Volta os trechos que o setor tinha antes de ler a foto. */
    fun desfazerLeitura() {
        val (id, antes) = antesDaLeitura ?: return
        _leitura.value = null
        viewModelScope.launch {
            repository.trocarTrechosDoSetor(id, antes)
            antesDaLeitura = null
            avisar("Voltei as ruas de antes.")
        }
    }

    /** Guarda as fotos da folha dentro do app (reduzidas e de pé, como foram tiradas). */
    private suspend fun guardarFotos(setorId: String, uris: List<Uri>): List<String> = withContext(Dispatchers.IO) {
        val ctx = getApplication<Application>()
        val pasta = File(ctx.filesDir, "folhas").apply { mkdirs() }
        uris.mapIndexedNotNull { i, uri ->
            try {
                val cr = ctx.contentResolver
                val orient = cr.openInputStream(uri)?.use {
                    android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)
                } ?: android.media.ExifInterface.ORIENTATION_NORMAL
                val giro = when (orient) {
                    android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
                val op = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, op) }
                var amostra = 1
                while (maxOf(op.outWidth, op.outHeight) / (amostra * 2) >= 2400) amostra *= 2
                var bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = amostra }) }
                    ?: return@mapIndexedNotNull null
                if (giro != 0f) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(giro) }, true)
                val arq = File(pasta, "${setorId}_${System.currentTimeMillis()}_$i.jpg")
                FileOutputStream(arq).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                "arquivo:" + arq.absolutePath
            } catch (e: Exception) {
                null
            }
        }
    }

    /** Põe fotos da folha da Prefeitura no setor escolhido. */
    fun adicionarFotosDaFolha(uris: List<Uri>) {
        val id = setorAtivo.value?.id ?: return
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val novas = guardarFotos(id, uris)
            if (novas.isEmpty()) return@launch avisar("Não consegui abrir a foto.")
            val s = repository.setor(id) ?: return@launch
            val atuais = s.folhas.split(",").map { it.trim() }.filter { it.isNotBlank() }
            repository.salvarSetor(s.copy(folhas = (atuais + novas).joinToString(",")))
            avisar(if (novas.size > 1) "${novas.size} fotos da folha guardadas." else "Foto da folha guardada.")
        }
    }

    /** Tira as fotos que a pessoa pôs (as folhas que vêm no app ficam). */
    fun tirarFotosDaFolha() {
        val id = setorAtivo.value?.id ?: return
        viewModelScope.launch {
            val s = repository.setor(id) ?: return@launch
            val (fotos, doApp) = s.folhas.split(",").map { it.trim() }.filter { it.isNotBlank() }.partition { it.startsWith("arquivo:") }
            withContext(Dispatchers.IO) { fotos.forEach { runCatching { File(it.removePrefix("arquivo:")).delete() } } }
            repository.salvarSetor(s.copy(folhas = doApp.joinToString(",")))
            avisar("Fotos tiradas.")
        }
    }

    fun apagarSetor() {
        val s = setorAtivo.value ?: return
        if (_execucao.value != null) return avisar("Encerre a varrição antes.")
        if (todosSetores.value.size < 2) return avisar("Precisa ter pelo menos um setor.")
        prefs.edit().putStringSet("setores_apagados", prefs.getStringSet("setores_apagados", emptySet())!!.toSet() + s.id).apply()
        viewModelScope.launch {
            repository.apagarSetor(s.id)
            todosSetores.value.firstOrNull { it.id != s.id }?.let { selecionarSetor(it.id) }
        }
    }

    /* ---------- Montar trechos ---------- */
    fun iniciarMontagem() {
        if (_execucao.value != null) return avisar("Encerre a varrição antes de mexer nos trechos.")
        _montagem.value = Montagem()
        _modoMapa.value = ModoMapa.MONTAR
    }

    fun refazerMontagem() {
        _montagem.value = Montagem()
    }

    fun toqueNoMapa(p: Ponto) {
        when (_modoMapa.value) {
            ModoMapa.CARRINHO -> setorAtivo.value?.let { salvarPontoCarrinho(it, p, false) }
            ModoMapa.DEVOLUCAO -> setorAtivo.value?.let { salvarPontoCarrinho(it, p, true) }
            ModoMapa.MONTAR -> toqueMontagem(p)
            ModoMapa.VER -> {
                val perto = trechos.value.map { it to Geo.projetar(p, it.pontos()) }.minByOrNull { it.second.distancia }
                if (perto != null && perto.second.distancia < 35) _ruaTocada.value = perto.first to perto.second.ponto
            }
        }
    }

    /* ---------- Opções de uma rua tocada no mapa ---------- */
    fun fecharRuaTocada() { _ruaTocada.value = null }

    private suspend fun novoDiaSeNecessario(s: SetorEntity) {
        if (prefs.getString("dia_${s.id}", "") != hoje()) {
            repository.zerarProgresso(s.id)
            prefs.edit().putString("dia_${s.id}", hoje()).apply()
            limparCobertura()
        }
    }

    private fun salvarForaHoje(ids: Set<String>) {
        _foraHoje.value = ids
        prefs.edit().putString("fora_dia", hoje()).putStringSet("fora_ids", ids).apply()
    }

    /** "Fazer esta agora": na varrição troca a rua atual; antes de começar, põe ela em primeiro na ordem. */
    fun fazerAgora(t: TrechoEntity) {
        _ruaTocada.value = null
        if (t.id in _foraHoje.value) salvarForaHoje(_foraHoje.value - t.id)
        if (_execucao.value != null) {
            trocarPara(t.id)
        } else {
            val atual = ordemManual.value.ifEmpty { plano.value?.passadas?.map { it.trechoId }?.distinct() ?: emptyList() }
            definirOrdem(listOf(t.id) + atual.filter { it != t.id })
        }
    }

    /**
     * "Rua finalizada" (tocando na rua no mapa ou na lista do setor).
     * Se for a rua atual da varrição, conta como concluída (com o tempo); se não, só marca como feita.
     */
    fun finalizarRua(t: TrechoEntity) {
        _ruaTocada.value = null
        val ex = _execucao.value
        val atual = ex?.let { passadaAtual(it) }
        if (ex != null && ex.porRua && atual?.second?.id == t.id) concluirPassada(false)
        else marcarFeita(t, true)
    }

    /** "Já está feita": marca a rua como varrida hoje e tira da rota. */
    fun marcarFeita(t: TrechoEntity, feita: Boolean = true) {
        _ruaTocada.value = null
        registrarNoDiario(posicaoAtual.value, (if (feita) "marcou_feita " else "desmarcou ") + t.nomeRua.replace(",", " "))
        val s = setorAtivo.value ?: return
        viewModelScope.launch {
            novoDiaSeNecessario(s)
            repository.marcarFeito(t.id, feita)
            if (!feita) limparCobertura(listOf(t.id))
            if (_execucao.value != null) replanejarResto(t.id, if (feita) "${t.nomeRua}: finalizada ✓" else "${t.nomeRua}: volta a faltar.")
            else avisar(if (feita) "${t.nomeRua}: finalizada ✓" else "${t.nomeRua}: volta a faltar.")
        }
    }

    /** "Não vou fazer hoje" (ou desfazer). */
    fun foraDeHoje(t: TrechoEntity, fora: Boolean = true) {
        _ruaTocada.value = null
        registrarNoDiario(posicaoAtual.value, (if (fora) "pulou " else "voltou ") + t.nomeRua.replace(",", " "))
        salvarForaHoje(if (fora) _foraHoje.value + t.id else _foraHoje.value - t.id)
        if (_execucao.value != null) {
            if (fora) replanejarResto(t.id, "${t.nomeRua}: fora da rota de hoje.")
            else replanejarResto(null, "${t.nomeRua}: volta para a rota.")
        } else avisar(if (fora) "${t.nomeRua}: fora da rota de hoje." else "${t.nomeRua}: volta para a rota.")
    }

    /** "Cortar a rua aqui": divide o trecho em dois pedaços no ponto tocado. */
    fun cortarRua(t: TrechoEntity, p: Ponto) {
        _ruaTocada.value = null
        val pts = t.pontos()
        val pr = Geo.projetar(p, pts)
        if (pr.avanco < 12 || pr.total - pr.avanco < 12) return avisar("Toque um pouco mais longe da ponta da rua para cortar.")
        val (a, b) = Geo.cortar(pts, pr.avanco)
        val frac = pr.avanco / pr.total
        val eMeio = if (t.elevInicio != null && t.elevFim != null) t.elevInicio + (t.elevFim - t.elevInicio) * frac else null
        val base = novoTrecho(t.setorId, t.nomeRua, a, t.lados, t.ordemPlanejada)
        val p1 = base.copy(ladosFeitos = t.ladosFeitos, elevInicio = t.elevInicio, elevFim = eMeio)
        val p2 = novoTrecho(t.setorId, t.nomeRua, b, t.lados, t.ordemPlanejada).copy(ladosFeitos = t.ladosFeitos, elevInicio = eMeio, elevFim = t.elevFim)
        prefs.edit().putBoolean("editou_${t.setorId}", true).apply()
        // A ordem escolhida pela equipe passa a ter os dois pedaços no lugar da rua
        val s = setorAtivo.value
        if (s != null && t.id in ordemManual.value) {
            salvarOrdens(_ordens.value + (s.id to ordemManual.value.flatMap { if (it == t.id) listOf(p1.id, p2.id) else listOf(it) }))
        }
        if (t.id in _foraHoje.value) salvarForaHoje(_foraHoje.value - t.id + p1.id + p2.id)
        viewModelScope.launch {
            repository.dividirTrecho(t.id, listOf(p1, p2))
            if (_execucao.value != null) replanejarResto(t.id, "${t.nomeRua} cortada em 2 pedaços. Toque no pedaço que não vai fazer.", novos = true)
            else avisar("${t.nomeRua} cortada em 2 pedaços. Toque no pedaço que não vai fazer.")
        }
    }

    /**
     * Refaz o que falta da varrição depois de mudar uma rua (feita, fora de hoje ou cortada).
     * A rua atual continua, a não ser que tenha sido ela a mudada.
     */
    private fun replanejarResto(mudou: String?, msg: String?, novos: Boolean = false) {
        val ex = _execucao.value ?: return
        val s = setorAtivo.value ?: return
        viewModelScope.launch {
            val lista = repository.trechosSync(s.id).filter { it.id !in _foraHoje.value }
            val atualP = ex.plano.getOrNull(ex.indice)?.takeIf { it.trechoId != mudou && lista.any { t -> t.id == it.trechoId } }
            // Tira a passada atual da lista (no modo lado a lado, só aquele lado)
            val semAtual = lista.mapNotNull { t ->
                when {
                    atualP == null || t.id != atualP.trechoId -> t
                    ex.porRua -> null
                    else -> t.copy(ladosFeitos = t.ladosFeitos or (1 shl atualP.lado))
                }
            }
            val base = if (ex.porRua) RouteEngine.porRua(semAtual) else semAtual
            val pos = posicaoAtual.value
            val o = when {
                atualP != null -> trechos.value.find { it.id == atualP.trechoId }?.let { RouteEngine.Local(RouteEngine.orientado(it, atualP.dir).last(), null) }
                pos != null -> RouteEngine.Local(ponto(pos), null)
                else -> null
            } ?: origem(s)
            val ordem = ordemManual.value
            val seq = withContext(Dispatchers.Default) { planejar(base, o, destino(s), ordem) }
            val novo = ex.plano.take(ex.indice) + listOfNotNull(atualP) + seq
            _execucao.value = ex.copy(
                plano = novo,
                fase = when {
                    ex.indice >= novo.size -> FaseExecucao.VOLTANDO
                    atualP != null -> ex.fase
                    else -> FaseExecucao.INDO
                },
                inicioPassada = if (atualP != null) ex.inicioPassada else System.currentTimeMillis()
            )
            limparDeteccao()
            salvarExecucao()
            msg?.let { avisar(it) }
            if (atualP == null) passadaAtual()?.let { (p2, t2) -> falar("Próxima: " + descreverPassada(p2, t2)) }
            pos?.let { acompanhar(it) }
        }
    }

    /** Baixa (uma vez por setor) a lista de ruas da região, para procurar pelo nome. */
    fun carregarRuasDaRegiao() {
        val s = setorAtivo.value ?: return
        if ((ruasDoSetor == s.id && _ruasRegiao.value != null) || _carregandoRuas.value) return
        _carregandoRuas.value = true
        viewModelScope.launch {
            val pts = trechos.value.flatMap { it.pontos() }
            val centro = if (pts.isNotEmpty()) Ponto(pts.map { it.lat }.average(), pts.map { it.lon }.average()) else carrinho(s)
            val r = try { OsmService.ruasDaRegiao(centro) } catch (e: Exception) { null }
            _carregandoRuas.value = false
            if (r == null) {
                avisar("Sem internet para baixar as ruas. Tente de novo.")
                return@launch
            }
            _ruasRegiao.value = r
            ruasDoSetor = s.id
        }
    }

    fun buscarRuas(texto: String): List<RuaOsm> = RouteEngine.buscarRuas(_ruasRegiao.value ?: emptyList(), texto)

    /** A pessoa escolheu a rua pelo nome: ela fica destacada e os toques "grudam" nela. */
    fun escolherRua(r: RuaOsm) {
        _modoMapa.value = ModoMapa.MONTAR
        _montagem.value = Montagem(nome = r.nome, ruaEscolhida = r.ways)
    }

    fun usarRuaInteira() {
        val m = _montagem.value
        val ways = m.ruaEscolhida ?: return
        viewModelScope.launch {
            val cam = withContext(Dispatchers.Default) { RouteEngine.ruaInteira(ways) }
            if (cam == null) {
                avisar("Não consegui juntar essa rua. Toque no começo e no fim.")
                return@launch
            }
            _montagem.value = m.copy(a = cam.first(), b = cam.last(), caminho = cam, reto = false, buscando = false)
        }
    }

    private fun toqueMontagem(p: Ponto) {
        val m = _montagem.value
        val rua = m.ruaEscolhida
        if (rua != null) {
            val enc = RouteEngine.pontoNasRuas(p, rua)
            if (enc == null || enc.second > 80) {
                avisar("Toque em cima da rua destacada em azul claro.")
                return
            }
            val aRua = m.a
            if (aRua == null || m.caminho != null) {
                _montagem.value = Montagem(nome = m.nome, ruaEscolhida = rua, a = enc.first)
            } else {
                val cam = RouteEngine.caminhoNasRuas(rua, aRua, enc.first)
                _montagem.value = m.copy(b = enc.first, caminho = cam ?: listOf(aRua, enc.first), reto = cam == null)
            }
            return
        }
        val a0 = m.a
        if (a0 == null || m.caminho != null) {
            _montagem.value = Montagem(a = p)
            viewModelScope.launch {
                val nome = try { OsmService.ruaMaisPerto(p) } catch (e: Exception) { null }
                if (nome == null) avisar("Não achei o nome da rua (sem internet?). Você pode digitar depois.")
                if (_montagem.value.a == p) _montagem.value = _montagem.value.copy(nome = nome)
            }
        } else if (m.b == null) {
            _montagem.value = m.copy(b = p, buscando = true)
            viewModelScope.launch {
                val nome = _montagem.value.nome
                val cam = if (nome != null) {
                    try { OsmService.tracar(a0, p, nome) } catch (e: Exception) { null }
                } else null
                _montagem.value = _montagem.value.copy(buscando = false, caminho = cam ?: listOf(a0, p), reto = cam == null)
            }
        }
    }

    fun salvarTrechoMontado(nome: String, lados: Int) {
        val s = setorAtivo.value ?: return
        prefs.edit().putBoolean("editou_${s.id}", true).apply()
        val m = _montagem.value
        val cam = m.caminho ?: return
        val nomeFinal = nome.trim().ifBlank { m.nome ?: "Trecho ${trechos.value.size + 1}" }
        val t = TrechoEntity(
            id = UUID.randomUUID().toString(),
            ruaId = nomeFinal,
            setorId = s.id,
            nomeRua = nomeFinal,
            ordemPlanejada = trechos.value.size + 1,
            pontoInicialLat = cam.first().lat, pontoInicialLon = cam.first().lon,
            pontoFinalLat = cam.last().lat, pontoFinalLon = cam.last().lon,
            numInicialEstimado = 0, numFinalEstimado = 0,
            distanciaEstimadaMetros = Geo.comprimento(cam),
            geometriaJson = Geo.paraJson(cam),
            lados = lados.coerceIn(1, 2)
        )
        viewModelScope.launch {
            repository.salvarTrecho(t)
            buscarAltitude(t)
        }
        _montagem.value = Montagem()
        avisar("Trecho salvo: $nomeFinal")
    }

    fun concluirMontagem() {
        _modoMapa.value = ModoMapa.VER
        _montagem.value = Montagem()
    }

    fun editarTrecho(t: TrechoEntity, nome: String, lados: Int) {
        prefs.edit().putBoolean("editou_${t.setorId}", true).apply()
        viewModelScope.launch {
            repository.salvarTrecho(t.copy(nomeRua = nome.trim().ifBlank { t.nomeRua }, ruaId = nome.trim().ifBlank { t.ruaId }, lados = lados.coerceIn(1, 2)))
        }
    }

    fun apagarTrecho(t: TrechoEntity) {
        if (_execucao.value != null) return avisar("Não dá para apagar durante a varrição.")
        prefs.edit().putBoolean("editou_${t.setorId}", true).apply()
        viewModelScope.launch { repository.apagarTrecho(t.id) }
    }

    fun zerarProgresso() {
        if (_execucao.value != null) return avisar("Encerre a varrição antes.")
        val s = setorAtivo.value ?: return
        viewModelScope.launch { repository.zerarProgresso(s.id); limparCobertura(); avisar("Progresso zerado.") }
    }

    /* ---------- Varrição (do carrinho ao carrinho) ---------- */
    fun iniciarRota() {
        val s = setorAtivo.value ?: return
        if (trechos.value.isEmpty()) return avisar("Monte os trechos do setor primeiro.")
        if (_calculando.value) return
        _calculando.value = true
        viewModelScope.launch {
            novoDiaSeNecessario(s)
            val lista = repository.trechosSync(s.id).filter { it.id !in _foraHoje.value }
            val rua = _porRua.value
            val base = if (rua) RouteEngine.porRua(lista) else lista
            val seq = withContext(Dispatchers.Default) { planejar(base, origem(s), destino(s), ordemManual.value) }
            _calculando.value = false
            if (seq.isEmpty()) {
                avisar("Tudo já foi varrido hoje. Use \"Zerar progresso\" na aba Setor para recomeçar.")
                return@launch
            }
            _modoMapa.value = ModoMapa.VER
            _execucao.value = ExecucaoRota(setorId = s.id, plano = seq, porRua = rua)
            abrirDiario(s.id)
            limparDeteccao()
            salvarExecucao()
            vibrar(80)
            passadaAtual()?.let { (p, t) -> falar("Rota iniciada. ${seq.size} ${if (rua) "ruas" else "lados"}. Primeira: ${descreverPassada(p, t)}") }
            posicaoAtual.value?.let { acompanhar(it) }
        }
    }

    /** Pontos da sarjeta atual, já no sentido certo. */
    fun passadaAtual(ex: ExecucaoRota? = _execucao.value): Pair<Passada, TrechoEntity>? {
        val e = ex ?: return null
        val p = e.plano.getOrNull(e.indice) ?: return null
        val t = trechos.value.find { it.id == p.trechoId } ?: return null
        return p to t
    }

    fun pontosOrientados(p: Passada, t: TrechoEntity): List<Ponto> = RouteEngine.orientado(t, p.dir)

    private fun acompanhar(pos: PontoGps) {
        val ex = _execucao.value
        val s = setorAtivo.value
        if (ex == null || s == null) {
            ultimaPos = pos
            _aviso.value = AvisoGps(
                StatusGpsAlerta.CINZA, "GPS OK",
                "Precisão de ${pos.precisaoMetros.toInt()} m. Toque em Começar varrição quando pegar o carrinho."
            )
            return
        }
        var metros = ex.metros
        val ant = ultimaPos
        if (ant != null && pos.precisaoMetros < 25f && !emPausa.value) {
            val d = Geo.dist(ponto(ant), ponto(pos))
            if (d > 3 && d < 100) metros += d
        }
        ultimaPos = pos
        if (emPausa.value) {
            _aviso.value = AvisoGps(StatusGpsAlerta.CINZA, "EM PAUSA", "Toque em Retomar para continuar.")
            return
        }
        val p = ponto(pos)
        // Caminho recente (para saber a velocidade e o sentido em que a pessoa vai)
        val agoraMs = System.currentTimeMillis()
        if (pos.precisaoMetros <= 30f) {
            rastro.addLast(agoraMs to p)
            while (rastro.size > 2 && agoraMs - rastro.first().first > 30_000) rastro.removeFirst()
        }
        // O que o GPS viu a equipe varrer
        val varrendoEm = registrarCobertura(ex, pos, p)
        registrarNoDiario(pos, if (varrendoEm != null) "varrendo ${trechos.value.find { it.id == varrendoEm }?.nomeRua?.replace(",", " ") ?: ""}" else "")
        if (_execucao.value !== ex) return     // a rua foi concluída agora; o resto já foi atualizado
        val atual0 = passadaAtual(ex)
        // Ordem livre: se estão varrendo outra rua que falta, o app passa a acompanhar essa
        if (_modoLivre.value && ex.porRua && varrendoEm != null && varrendoEm != atual0?.second?.id && ex.fase != FaseExecucao.VOLTANDO) {
            if (varrendoEm == trechoSeguido) vezesSeguido++ else { trechoSeguido = varrendoEm; vezesSeguido = 1 }
            if (vezesSeguido >= 4) {
                trechoSeguido = null; vezesSeguido = 0
                val t = trechos.value.find { it.id == varrendoEm }
                if (t != null) {
                    val h = rumoMovimento(p)
                    val dir = if (h != null) {
                        val o0 = RouteEngine.orientado(t, 0)
                        if (difAngulo(h, Geo.rumoNoAvanco(o0, Geo.projetar(p, o0).avanco)) <= 90) 0 else 1
                    } else null
                    trocarPara(t.id, dir, silencioso = true)
                    return
                }
            }
        } else if (varrendoEm == null || varrendoEm == atual0?.second?.id) {
            trechoSeguido = null; vezesSeguido = 0
        }
        val atual = atual0
        if (ex.fase == FaseExecucao.VOLTANDO || atual == null) {
            val d = Geo.dist(p, devolucao(s))
            if (d < 30) {
                _execucao.value = ex.copy(metros = metros, fase = FaseExecucao.VOLTANDO)
                vibrar(120, 80, 120)
                encerrarRota(true)
                return
            }
            _execucao.value = ex.copy(metros = metros, fase = FaseExecucao.VOLTANDO)
            _aviso.value = AvisoGps(StatusGpsAlerta.AMARELO, "ENTREGAR O CARRINHO", "Siga a linha tracejada até o ponto do carrinho.", d)
            salvarExecucao()
            return
        }
        val (passada, trecho) = atual
        val pts = pontosOrientados(passada, trecho)
        val pr = Geo.projetar(p, pts)
        when (ex.fase) {
            FaseExecucao.INDO -> {
                val d0 = Geo.dist(p, pts.first())
                val d1 = Geo.dist(p, pts.last())
                // A equipe entrou pela outra ponta: vira o sentido em vez de mandar dar a volta
                if (d1 < 25 && d1 < d0 && pr.total > 60 || (pr.distancia < 18 && pr.avanco > pr.total * 0.75 && pr.total > 60)) {
                    val nova = ex.plano.toMutableList()
                    nova[ex.indice] = passada.copy(dir = 1 - passada.dir)
                    _execucao.value = ex.copy(plano = nova, metros = metros, fase = FaseExecucao.VARRENDO, inicioPassada = System.currentTimeMillis())
                    _aviso.value = AvisoGps(StatusGpsAlerta.VERDE, "PODE VARRER", trecho.nomeRua)
                    vibrar(150)
                    falar("Pode varrer. " + descreverPassada(nova[ex.indice], trecho))
                    salvarExecucao()
                    return
                }
                if (d0 < 25 || (pr.distancia < 18 && pr.avanco < pr.total * 0.3)) {
                    _execucao.value = ex.copy(metros = metros, fase = FaseExecucao.VARRENDO, inicioPassada = System.currentTimeMillis())
                    _aviso.value = AvisoGps(StatusGpsAlerta.VERDE, "PODE VARRER", if (ex.porRua || trecho.lados <= 1) trecho.nomeRua else "${trecho.nomeRua} · sarjeta à sua ${RouteEngine.ladoDaMao(passada.lado, passada.dir)}")
                    vibrar(150)
                    falar("Pode varrer. " + descreverPassada(passada, trecho))
                } else {
                    _execucao.value = ex.copy(metros = metros)
                    _aviso.value = AvisoGps(StatusGpsAlerta.AMARELO, "VÁ ATÉ A ${trecho.nomeRua.uppercase()}", "Siga a linha tracejada até a ponta da rua.", minOf(d0, d1))
                }
            }
            FaseExecucao.VARRENDO -> {
                val fora = pr.distancia > 40
                // Rua inteira: o quanto foi varrido vem do GPS (pedaços por onde a equipe passou)
                val cob = if (ex.porRua) _cobertura.value[trecho.id] else null
                val prog = when {
                    cob != null && cob.isNotEmpty() -> cob.count { it == '1' }.toDouble() / cob.length
                    pr.total > 0 -> pr.avanco / pr.total
                    else -> 0.0
                }
                val falta = if (cob != null && cob.isNotEmpty()) pr.total * (1 - prog) else pr.total - pr.avanco
                if (ex.porRua && fora && _modoLivre.value) {
                    // Ordem livre: saiu da rua sem terminar. Sem alarme — o app acompanha para onde forem.
                    _execucao.value = ex.copy(metros = metros, fora = false, progresso = prog)
                    _aviso.value = AvisoGps(StatusGpsAlerta.AMARELO, "FALTA TERMINAR A ${trecho.nomeRua.uppercase()}", "Faltam ~${falta.toInt()} m dela. Se forem para outra rua, o app acompanha.", pr.distancia)
                    salvarExecucao()
                    return
                }
                // Lado a lado: conclui ao chegar no fim. Rua inteira: só pela cobertura do GPS (acima).
                if (!ex.porRua && _concluirSozinho.value && pr.distancia < 30 && pr.total - pr.avanco < 12) {
                    _execucao.value = ex.copy(metros = metros, progresso = 1.0)
                    concluirPassada(auto = true)
                    return
                }
                if (fora && !ex.fora) {
                    vibrar(300, 150, 300)
                    falar("Atenção: você saiu da ${trecho.nomeRua}.")
                }
                _execucao.value = ex.copy(metros = metros, fora = fora, progresso = prog)
                _aviso.value = if (fora) {
                    AvisoGps(StatusGpsAlerta.VERMELHO, "FORA DA ROTA", "Você saiu da ${trecho.nomeRua}. Volte para a linha laranja.", pr.distancia)
                } else {
                    AvisoGps(StatusGpsAlerta.VERDE, "RUA CORRETA", "Varrido ${(prog * 100).toInt()}% · faltam ~${falta.toInt()} m", falta)
                }
            }
            FaseExecucao.VOLTANDO -> {}
        }
        salvarExecucao()
    }

    fun concluirPassada(auto: Boolean = false) {
        val ex = _execucao.value ?: return
        val atual = passadaAtual(ex)
        val pos = posicaoAtual.value
        if (!auto) registrarNoDiario(pos, "botao_terminei ${atual?.second?.nomeRua?.replace(",", " ") ?: ""}")
        if (atual != null) {
            val (p, t) = atual
            val inicio = ex.inicioPassada
            viewModelScope.launch {
                repository.registrarPassada(t.id, if (ex.porRua) -1 else p.lado, inicio, System.currentTimeMillis(), Geo.comprimento(t.pontos()), pos)
            }
        }
        val novoIndice = ex.indice + 1
        if (atual != null && ex.porRua) {
            // Rua terminada: some a cobertura dela (fica toda verde no mapa)
            val t = atual.second
            concluidasGps.add(t.id)
            val n = maxOf(1, Math.ceil(Geo.comprimento(t.pontos()) / passoCob).toInt())
            salvarCobertura(_cobertura.value + (t.id to "1".repeat(n)), forcar = true)
        }
        val planoNovo = if (_modoLivre.value && ex.porRua) proximaPorDirecao(ex.plano, novoIndice, pos?.let { ponto(it) }) else ex.plano
        var fase = if (novoIndice >= planoNovo.size) FaseExecucao.VOLTANDO else FaseExecucao.INDO
        val prox = passadaAtual(ex.copy(plano = planoNovo, indice = novoIndice))
        if (prox != null && pos != null && Geo.dist(ponto(pos), pontosOrientados(prox.first, prox.second).first()) < 25) {
            fase = FaseExecucao.VARRENDO
        }
        _execucao.value = ex.copy(plano = planoNovo, indice = novoIndice, fase = fase, inicioPassada = System.currentTimeMillis(), progresso = 0.0, fora = false)
        limparDeteccao()
        salvarExecucao()
        if (auto) vibrar(100, 60, 100) else vibrar(60)
        val oQue = if (ex.porRua) "Rua" else "Lado"
        if (fase == FaseExecucao.VOLTANDO) falar("Última ${if (ex.porRua) "rua" else "passada"} feita. Agora leve o carrinho de volta.")
        else prox?.let { (p2, t2) ->
            val mesma = atual != null && atual.second.id == t2.id
            falar("$oQue concluíd${if (ex.porRua) "a" else "o"}. " + if (mesma) "Agora o outro lado da mesma rua." else "Próxima: " + descreverPassada(p2, t2))
        }
        avisar(
            when {
                fase == FaseExecucao.VOLTANDO -> "Tudo feito! Agora leve o carrinho de volta."
                auto -> "$oQue concluíd${if (ex.porRua) "a" else "o"} pelo GPS ✓"
                else -> "$oQue concluíd${if (ex.porRua) "a" else "o"} ✓"
            }
        )
        pos?.let { acompanhar(it) }
    }

    /** Pular a rua atual: sai da rota de hoje (dá para trazer de volta tocando nela no mapa). */
    fun pularRuaAtual() {
        val atual = passadaAtual() ?: return
        foraDeHoje(atual.second, true)
    }

    fun trazerTodasDeVolta() {
        salvarForaHoje(emptySet())
        if (_execucao.value != null) replanejarResto(null, "Ruas puladas voltaram para a rota.") else avisar("Ruas puladas voltaram para a rota.")
    }

    /** Recalcula o resto da rota a partir de onde a pessoa está. */
    fun refazerRota() {
        val ex = _execucao.value ?: return
        val s = setorAtivo.value ?: return
        val pos = posicaoAtual.value
        viewModelScope.launch {
            _calculando.value = true
            val lista = repository.trechosSync(s.id).filter { it.id !in _foraHoje.value }
            val o = if (pos != null) RouteEngine.Local(ponto(pos), null) else origem(s)
            val base = if (ex.porRua) RouteEngine.porRua(lista) else lista
            val seq = withContext(Dispatchers.Default) { planejar(base, o, destino(s), ordemManual.value) }
            _calculando.value = false
            val novo = ex.plano.take(ex.indice) + seq
            _execucao.value = ex.copy(
                plano = novo,
                fase = if (ex.indice >= novo.size) FaseExecucao.VOLTANDO else FaseExecucao.INDO,
                inicioPassada = System.currentTimeMillis()
            )
            salvarExecucao()
            avisar("Rota refeita a partir de onde você está.")
            pos?.let { acompanhar(it) }
        }
    }

    fun encerrarRota(chegou: Boolean) {
        val ex = _execucao.value ?: return
        val s = setorAtivo.value
        val fim = System.currentTimeMillis()
        val pausasDaRota = pausas.value.filter { it.horaInicio >= ex.inicio }
        val tempoPausa = pausasDaRota.sumOf { ((it.horaFim ?: fim) - it.horaInicio) / 1000 }
        val feitos = (ex.indice - ex.pulados.size).coerceIn(0, ex.plano.size)
        val h = HistoricoSessaoEntity(
            id = UUID.randomUUID().toString(),
            setorId = ex.setorId,
            nomeSetor = s?.codigo ?: ex.setorId,
            dataInicio = ex.inicio,
            dataFim = fim,
            totalTrechos = ex.plano.size,
            trechosCompletados = feitos,
            distanciaTotalMetros = ex.metros,
            tempoTotalSegundos = ((fim - ex.inicio) / 1000 - tempoPausa).coerceAtLeast(0),
            totalPausas = pausasDaRota.size,
            totalOcorrencias = ocorrencias.value.count { it.timestamp >= ex.inicio },
            eficienciaScore = if (ex.plano.isEmpty()) 0 else feitos * 100 / ex.plano.size
        )
        viewModelScope.launch {
            if (emPausa.value) repository.retomarPausa(ex.setorId)
            repository.salvarHistorico(h)
        }
        registrarNoDiario(posicaoAtual.value, if (chegou) "fim_entregou_carrinho" else "fim_encerrou")
        fecharDiario()
        _execucao.value = null
        prefs.edit().remove("execucao").apply()
        _resultado.value = h
        _aviso.value = AvisoGps(StatusGpsAlerta.CINZA, if (chegou) "SETOR CONCLUÍDO" else "VARRIÇÃO ENCERRADA", "Bom trabalho!")
        falar(if (chegou) "Setor concluído. Bom trabalho!" else "Varrição encerrada.")
    }

    fun fecharResultado() {
        _resultado.value = null
    }

    fun registrarOcorrencia(tipo: TipoOcorrencia, observacao: String) {
        val s = setorAtivo.value ?: return
        val atual = passadaAtual()
        val pos = posicaoAtual.value ?: PontoGps(s.pontoRetiradaLat, s.pontoRetiradaLon)
        viewModelScope.launch {
            repository.registrarOcorrencia(s.id, atual?.second?.id, atual?.second?.nomeRua, tipo, observacao, pos)
        }
    }

    fun alternarPausa(motivo: TipoPausa = TipoPausa.DESCANSO, obs: String = "") {
        val s = setorAtivo.value ?: return
        val pos = posicaoAtual.value ?: PontoGps(s.pontoRetiradaLat, s.pontoRetiradaLon)
        viewModelScope.launch {
            if (emPausa.value) repository.retomarPausa(s.id) else repository.registrarPausa(s.id, motivo, obs, pos)
        }
    }

    fun sincronizarFilaOffline() {
        viewModelScope.launch { repository.sincronizarFilaOffline() }
    }

    /* ---------- Modo teste (simulador) ---------- */
    fun simularIrAoComeco() {
        val a = passadaAtual()
        if (a == null) {
            setorAtivo.value?.let { gpsManager.setPosicaoManual(devolucao(it)) }
            return
        }
        gpsManager.setPosicaoManual(pontosOrientados(a.first, a.second).first())
    }

    fun simularAvancar() {
        val a = passadaAtual() ?: return simularIrAoComeco()
        val pts = pontosOrientados(a.first, a.second)
        val total = Geo.comprimento(pts)
        val pos = posicaoAtual.value
        val atual = if (pos != null) Geo.projetar(ponto(pos), pts).avanco else 0.0
        gpsManager.setPosicaoManual(Geo.pontoNoAvanco(pts, (atual + total / 3).coerceAtMost(total)))
    }

    fun simularDesvio() {
        val pos = posicaoAtual.value ?: return
        gpsManager.setPosicaoManual(Ponto(pos.lat + 0.0006, pos.lon + 0.0006))
    }

    /* ---------- Passar o setor para os colegas ---------- */
    fun exportarSetor(): String {
        val s = setorAtivo.value ?: return ""
        val o = JSONObject()
        o.put("rotaVarredor", 2)
        o.put("setor", JSONObject().apply {
            put("codigo", s.codigo)
            put("dias", s.diasSemana)
            put("periodo", s.periodo)
            put("endereco", s.enderecoCarrinho)
            put("carrinho", JSONArray().put(s.pontoRetiradaLat).put(s.pontoRetiradaLon))
            put("confirmado", s.carrinhoConfirmado)
            if (s.devolucaoSeparada) put("devolucao", JSONArray().put(s.pontoDevolucaoLat).put(s.pontoDevolucaoLon))
        })
        val arr = JSONArray()
        trechos.value.forEach { t ->
            arr.put(JSONObject().apply {
                put("nome", t.nomeRua)
                put("lados", t.lados)
                put("pts", JSONArray(Geo.paraJson(t.pontos())))
                if (t.elevInicio != null && t.elevFim != null) put("ele", JSONArray().put(t.elevInicio).put(t.elevFim))
            })
        }
        o.put("trechos", arr)
        return o.toString()
    }

    /** Aceita o texto do app (Android) e também o do app web. */
    fun importarSetor(texto: String): Boolean {
        return try {
            val raiz = JSONObject(texto.trim().substring(texto.trim().indexOf('{')))
            val so = raiz.getJSONObject("setor")
            val codigo = so.optString("codigo", so.optString("cod")).trim().uppercase()
            if (codigo.isBlank()) return false
            val dias = so.opt("dias").let { d ->
                when (d) {
                    is JSONArray -> (0 until d.length()).joinToString(",") { d.getInt(it).toString() }
                    is String -> d
                    else -> ""
                }
            }
            val carr = so.optJSONArray("carrinho") ?: so.optJSONObject("carrinho")?.optJSONArray("p")
            val dev = so.optJSONArray("devolucao") ?: so.optJSONObject("devolucao")?.optJSONArray("p")
            val conf = so.optBoolean("confirmado", so.optJSONObject("carrinho")?.optBoolean("conf") ?: false)
            val endereco = so.optString("endereco", so.optJSONObject("carrinho")?.optString("endereco") ?: "")
            val listaTr = raiz.optJSONArray("trechos") ?: so.optJSONArray("trechos") ?: JSONArray()
            val existente = todosSetores.value.find { it.id == codigo }
            val cLat = carr?.getDouble(0) ?: existente?.pontoRetiradaLat ?: -23.54
            val cLon = carr?.getDouble(1) ?: existente?.pontoRetiradaLon ?: -46.47
            val setor = (existente ?: SetorEntity(
                id = codigo, codigo = codigo, nome = "Setor $codigo", descricao = "Varrição manual de sarjetas",
                pontoRetiradaLat = cLat, pontoRetiradaLon = cLon, pontoRetiradaNome = endereco.ifBlank { "Ponto do carrinho" },
                pontoDevolucaoLat = cLat, pontoDevolucaoLon = cLon, pontoDevolucaoNome = endereco.ifBlank { "Ponto do carrinho" },
                dataCriacao = System.currentTimeMillis()
            )).copy(
                diasSemana = dias.ifBlank { existente?.diasSemana ?: "" },
                periodo = so.optString("periodo", existente?.periodo ?: ""),
                enderecoCarrinho = endereco.ifBlank { existente?.enderecoCarrinho ?: "" },
                pontoRetiradaLat = cLat, pontoRetiradaLon = cLon, carrinhoConfirmado = conf, geocodificado = true,
                devolucaoSeparada = dev != null,
                pontoDevolucaoLat = dev?.getDouble(0) ?: cLat, pontoDevolucaoLon = dev?.getDouble(1) ?: cLon
            )
            val novos = (0 until listaTr.length()).mapNotNull { i ->
                val to = listaTr.getJSONObject(i)
                val pa = to.optJSONArray("pts") ?: return@mapNotNull null
                val pts = (0 until pa.length()).map { k -> val q = pa.getJSONArray(k); Ponto(q.getDouble(0), q.getDouble(1)) }
                if (pts.size < 2) return@mapNotNull null
                val ele = to.optJSONArray("ele")
                val nome = to.optString("nome", "Trecho ${i + 1}")
                TrechoEntity(
                    id = UUID.randomUUID().toString(), ruaId = nome, setorId = codigo, nomeRua = nome,
                    ordemPlanejada = i + 1,
                    pontoInicialLat = pts.first().lat, pontoInicialLon = pts.first().lon,
                    pontoFinalLat = pts.last().lat, pontoFinalLon = pts.last().lon,
                    numInicialEstimado = 0, numFinalEstimado = 0,
                    distanciaEstimadaMetros = Geo.comprimento(pts),
                    geometriaJson = Geo.paraJson(pts),
                    lados = to.optInt("lados", 2).coerceIn(1, 2),
                    elevInicio = ele?.optDouble(0)?.takeIf { !it.isNaN() },
                    elevFim = ele?.optDouble(1)?.takeIf { !it.isNaN() }
                )
            }
            prefs.edit().putBoolean("editou_$codigo", true).apply()
            viewModelScope.launch {
                repository.salvarSetor(setor)
                repository.trocarTrechosDoSetor(codigo, novos)
                selecionarSetor(codigo)
                avisar("Setor $codigo importado com ${novos.size} trechos.")
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    /* ---------- Guardar a varrição em andamento (se o app fechar, continua de onde parou) ---------- */
    private fun salvarExecucao() {
        val ex = _execucao.value ?: return
        val o = JSONObject()
        o.put("setor", ex.setorId)
        o.put("plano", JSONArray().apply { ex.plano.forEach { put("${it.trechoId}|${it.lado}|${it.dir}") } })
        o.put("indice", ex.indice)
        o.put("fase", ex.fase.name)
        o.put("inicio", ex.inicio)
        o.put("inicioPassada", ex.inicioPassada)
        o.put("metros", ex.metros)
        o.put("pulados", JSONArray(ex.pulados))
        o.put("porRua", ex.porRua)
        prefs.edit().putString("execucao", o.toString()).apply()
    }

    private fun carregarExecucao(): ExecucaoRota? = try {
        prefs.getString("execucao", null)?.let { txt ->
            val o = JSONObject(txt)
            val pa = o.getJSONArray("plano")
            val plano = (0 until pa.length()).map {
                val partes = pa.getString(it).split("|")
                Passada(partes[0], partes[1].toInt(), partes[2].toInt())
            }
            val pul = o.optJSONArray("pulados")
            ExecucaoRota(
                setorId = o.getString("setor"),
                plano = plano,
                indice = o.getInt("indice"),
                fase = FaseExecucao.valueOf(o.getString("fase")),
                inicio = o.getLong("inicio"),
                inicioPassada = o.getLong("inicioPassada"),
                metros = o.getDouble("metros"),
                pulados = if (pul == null) emptyList() else (0 until pul.length()).map { pul.getString(it) },
                porRua = o.optBoolean("porRua", false)
            )
        }
    } catch (e: Exception) {
        null
    }
}
