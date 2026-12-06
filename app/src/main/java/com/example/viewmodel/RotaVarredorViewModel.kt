package com.example.viewmodel

import android.app.Application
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
import com.example.service.OsmService
import com.example.service.RouteEngine
import com.example.service.Voz
import com.example.service.ladosPendentes
import com.example.service.pontos
import kotlinx.coroutines.Dispatchers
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

    /** Prévia da rota (ordem das ruas) para o setor escolhido. */
    val plano: StateFlow<PlanoRota?> = combine(setorAtivo, trechos, ritmoVarrer) { s, t, r -> Triple(s, t, r) }
        .mapLatest { (s, t, r) ->
            if (s == null || t.isEmpty()) null else withContext(Dispatchers.Default) {
                val o = origem(s)
                val d = destino(s)
                val seq = RouteEngine.otimizar(t, o, d)
                RouteEngine.resumo(seq, t, o, d, r)
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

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
            carregarTrechosIniciais()
            localizarCarrinhos()
            completarAltitudes()
        }
        _execucao.value?.let { _setorIdSelecionado.value = it.setorId }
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
                if (forcar != null || atuais.isEmpty() || !mexeu) {
                    val lt = so.getJSONArray("trechos")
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
        if (t.lados.coerceIn(1, 2) == 1) "${t.nomeRua}." else "${t.nomeRua}, sarjeta à sua ${RouteEngine.ladoDaMao(p.lado, p.dir)}."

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

    fun buscarEnderecoCarrinho(endereco: String) {
        val s = setorAtivo.value ?: return
        viewModelScope.launch {
            val p = OsmService.geocodificar(endereco)
            if (p == null) {
                avisar("Não achei esse endereço. Marque o ponto no mapa.")
                return@launch
            }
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

    fun criarSetor(codigo: String, endereco: String, dias: String, periodo: String) {
        val cod = codigo.trim().uppercase()
        if (cod.isBlank()) return avisar("Digite o código do setor.")
        if (todosSetores.value.any { it.id == cod }) return avisar("Esse setor já existe.")
        val base = setorAtivo.value?.let { carrinho(it) } ?: Ponto(-23.54, -46.47)
        viewModelScope.launch {
            repository.salvarSetor(
                SetorEntity(
                    id = cod, codigo = cod, nome = "Setor $cod", descricao = "Varrição manual de sarjetas",
                    pontoRetiradaLat = base.lat, pontoRetiradaLon = base.lon, pontoRetiradaNome = endereco.ifBlank { "Ponto do carrinho" },
                    pontoDevolucaoLat = base.lat, pontoDevolucaoLon = base.lon, pontoDevolucaoNome = endereco.ifBlank { "Ponto do carrinho" },
                    dataCriacao = System.currentTimeMillis(),
                    diasSemana = dias, periodo = periodo, enderecoCarrinho = endereco
                )
            )
            selecionarSetor(cod)
            if (endereco.isNotBlank()) buscarEnderecoCarrinho(endereco)
        }
    }

    fun apagarSetor() {
        val s = setorAtivo.value ?: return
        if (_execucao.value != null) return avisar("Encerre a varrição antes.")
        if (todosSetores.value.size < 2) return avisar("Precisa ter pelo menos um setor.")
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
            ModoMapa.VER -> {}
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
        viewModelScope.launch { repository.zerarProgresso(s.id); avisar("Progresso zerado.") }
    }

    /* ---------- Varrição (do carrinho ao carrinho) ---------- */
    fun iniciarRota() {
        val s = setorAtivo.value ?: return
        if (trechos.value.isEmpty()) return avisar("Monte os trechos do setor primeiro.")
        if (_calculando.value) return
        _calculando.value = true
        viewModelScope.launch {
            if (prefs.getString("dia_${s.id}", "") != hoje()) {
                repository.zerarProgresso(s.id)
                prefs.edit().putString("dia_${s.id}", hoje()).apply()
            }
            val lista = repository.trechosSync(s.id)
            val seq = withContext(Dispatchers.Default) { RouteEngine.otimizar(lista, origem(s), destino(s)) }
            _calculando.value = false
            if (seq.isEmpty()) {
                avisar("Tudo já foi varrido hoje. Use \"Zerar progresso\" na aba Setor para recomeçar.")
                return@launch
            }
            _modoMapa.value = ModoMapa.VER
            _execucao.value = ExecucaoRota(setorId = s.id, plano = seq)
            salvarExecucao()
            vibrar(80)
            passadaAtual()?.let { (p, t) -> falar("Rota iniciada. ${seq.size} lados. Primeiro: ${descreverPassada(p, t)} Siga a linha azul até o começo.") }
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
        val atual = passadaAtual(ex)
        if (ex.fase == FaseExecucao.VOLTANDO || atual == null) {
            val d = Geo.dist(p, devolucao(s))
            if (d < 30) {
                _execucao.value = ex.copy(metros = metros, fase = FaseExecucao.VOLTANDO)
                vibrar(120, 80, 120)
                encerrarRota(true)
                return
            }
            _execucao.value = ex.copy(metros = metros, fase = FaseExecucao.VOLTANDO)
            _aviso.value = AvisoGps(StatusGpsAlerta.AMARELO, "ENTREGAR O CARRINHO", "Siga a linha azul até o ponto do carrinho.", d)
            salvarExecucao()
            return
        }
        val (passada, trecho) = atual
        val pts = pontosOrientados(passada, trecho)
        val pr = Geo.projetar(p, pts)
        when (ex.fase) {
            FaseExecucao.INDO -> {
                val d0 = Geo.dist(p, pts.first())
                if (d0 < 25 || (pr.distancia < 18 && pr.avanco < pr.total * 0.3)) {
                    _execucao.value = ex.copy(metros = metros, fase = FaseExecucao.VARRENDO, inicioPassada = System.currentTimeMillis())
                    _aviso.value = AvisoGps(StatusGpsAlerta.VERDE, "PODE VARRER", "${trecho.nomeRua} · sarjeta à sua ${RouteEngine.ladoDaMao(passada.lado, passada.dir)}")
                    vibrar(150)
                    falar("Pode varrer. " + descreverPassada(passada, trecho))
                } else {
                    _execucao.value = ex.copy(metros = metros)
                    _aviso.value = AvisoGps(StatusGpsAlerta.AMARELO, "VÁ ATÉ O COMEÇO", "Siga a linha azul até o início da ${trecho.nomeRua}.", d0)
                }
            }
            FaseExecucao.VARRENDO -> {
                val fora = pr.distancia > 40
                val prog = if (pr.total > 0) pr.avanco / pr.total else 0.0
                if (_concluirSozinho.value && pr.distancia < 30 && pr.total - pr.avanco < 12) {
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
                    AvisoGps(StatusGpsAlerta.VERDE, "RUA CORRETA", "Varrendo ${(prog * 100).toInt()}% · faltam ${(pr.total - pr.avanco).toInt()} m", pr.total - pr.avanco)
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
        if (atual != null) {
            val (p, t) = atual
            val inicio = ex.inicioPassada
            viewModelScope.launch {
                repository.registrarPassada(t.id, p.lado, inicio, System.currentTimeMillis(), Geo.comprimento(t.pontos()), pos)
            }
        }
        val novoIndice = ex.indice + 1
        var fase = if (novoIndice >= ex.plano.size) FaseExecucao.VOLTANDO else FaseExecucao.INDO
        val prox = passadaAtual(ex.copy(indice = novoIndice))
        if (prox != null && pos != null && Geo.dist(ponto(pos), pontosOrientados(prox.first, prox.second).first()) < 25) {
            fase = FaseExecucao.VARRENDO
        }
        _execucao.value = ex.copy(indice = novoIndice, fase = fase, inicioPassada = System.currentTimeMillis(), progresso = 0.0, fora = false)
        salvarExecucao()
        if (auto) vibrar(100, 60, 100) else vibrar(60)
        if (fase == FaseExecucao.VOLTANDO) falar("Último lado feito. Agora leve o carrinho de volta.")
        else prox?.let { (p2, t2) ->
            val mesma = atual != null && atual.second.id == t2.id
            falar("Lado concluído. " + if (mesma) "Agora o outro lado da mesma rua." else "Agora: " + descreverPassada(p2, t2))
        }
        avisar(
            when {
                fase == FaseExecucao.VOLTANDO -> "Último lado feito! Agora leve o carrinho de volta."
                auto -> "Lado concluído pelo GPS ✓"
                else -> "Lado concluído ✓"
            }
        )
        pos?.let { acompanhar(it) }
    }

    fun pularPassada(motivo: String) {
        val ex = _execucao.value ?: return
        val atual = passadaAtual(ex)
        if (atual != null) {
            val tipo = when {
                motivo.contains("bloque", true) || motivo.contains("obra", true) -> TipoOcorrencia.RUA_BLOQUEADA
                motivo.contains("chuva", true) -> TipoOcorrencia.CHUVA_FORTE
                motivo.contains("segur", true) -> TipoOcorrencia.RISCO_SEGURANCA
                motivo.contains("carro", true) -> TipoOcorrencia.ACESSO_IMPOSSIVEL
                else -> TipoOcorrencia.OUTRO
            }
            registrarOcorrencia(tipo, "Lado pulado: $motivo")
        }
        val novoIndice = ex.indice + 1
        _execucao.value = ex.copy(
            indice = novoIndice,
            fase = if (novoIndice >= ex.plano.size) FaseExecucao.VOLTANDO else FaseExecucao.INDO,
            inicioPassada = System.currentTimeMillis(), progresso = 0.0, fora = false,
            pulados = ex.pulados + "${atual?.second?.nomeRua ?: "?"} ($motivo)"
        )
        salvarExecucao()
        passadaAtual()?.let { (p2, t2) -> falar("Pulado. Próximo: " + descreverPassada(p2, t2)) }
        posicaoAtual.value?.let { acompanhar(it) }
    }

    /** Recalcula o resto da rota a partir de onde a pessoa está. */
    fun refazerRota() {
        val ex = _execucao.value ?: return
        val s = setorAtivo.value ?: return
        val pos = posicaoAtual.value
        viewModelScope.launch {
            _calculando.value = true
            val lista = repository.trechosSync(s.id)
            val o = if (pos != null) RouteEngine.Local(ponto(pos), null) else origem(s)
            val seq = withContext(Dispatchers.Default) { RouteEngine.otimizar(lista, o, destino(s)) }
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
                pulados = if (pul == null) emptyList() else (0 until pul.length()).map { pul.getString(it) }
            )
        }
    } catch (e: Exception) {
        null
    }
}
