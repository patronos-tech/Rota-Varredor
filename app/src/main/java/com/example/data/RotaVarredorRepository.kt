package com.example.data

import com.example.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.UUID

class RotaVarredorRepository(private val db: AppDatabase) {

    val todosSetores: Flow<List<SetorEntity>> = db.setorDao().getAllSetores()
    val pendingSyncCount: Flow<Int> = db.syncQueueDao().getPendingCount()
    val historicoSessoes: Flow<List<HistoricoSessaoEntity>> = db.historicoDao().getAllHistorico()

    fun getTrechos(setorId: String): Flow<List<TrechoEntity>> = db.trechoDao().getTrechosBySetor(setorId)
    fun getExecucoes(setorId: String): Flow<List<ExecucaoTrechoEntity>> = db.execucaoTrechoDao().getExecucoesBySetor(setorId)
    fun getOcorrencias(setorId: String): Flow<List<OcorrenciaEntity>> = db.ocorrenciaDao().getOcorrenciasBySetor(setorId)
    fun getPausas(setorId: String): Flow<List<PausaEntity>> = db.pausaDao().getPausasBySetor(setorId)

    suspend fun trechosSync(setorId: String) = withContext(Dispatchers.IO) { db.trechoDao().getTrechosBySetorSync(setorId) }
    suspend fun setoresSync() = withContext(Dispatchers.IO) { db.setorDao().getAllSetoresSync() }
    suspend fun setor(id: String) = withContext(Dispatchers.IO) { db.setorDao().getSetorById(id) }

    companion object {
        const val SETOR_0091 = "IQ20304VJ0091"
        const val SETOR_0033 = "IQ20302VJ0033"
        const val SETOR_0066 = "IQ20303VJ0066"

        /** Setores das folhas da Prefeitura (plano 01/12/2026 a 30/11/2027). */
        fun setoresIniciais(): List<SetorEntity> = listOf(
            SetorEntity(
                id = SETOR_0091, codigo = SETOR_0091,
                nome = "Setor IQ20304VJ0091",
                descricao = "Varrição manual de sarjetas · Itaquera · Lote 5",
                pontoRetiradaLat = -23.5425, pontoRetiradaLon = -46.4720,
                pontoRetiradaNome = "Rua Tucuxi (atrás do Shopping Itaquera)",
                pontoDevolucaoLat = -23.5425, pontoDevolucaoLon = -46.4720,
                pontoDevolucaoNome = "Rua Tucuxi (atrás do Shopping Itaquera)",
                dataCriacao = 2L,
                diasSemana = "3,6", periodo = "Vespertino", subprefeitura = "Itaquera",
                validade = "01/12/2026 a 30/11/2027",
                enderecoCarrinho = "Rua Tucuxi, Itaquera, São Paulo",
                folhas = "folha_0091_mapa,folha_0091_ficha"
            ),
            SetorEntity(
                id = SETOR_0033, codigo = SETOR_0033,
                nome = "Setor IQ20302VJ0033",
                descricao = "Varrição manual de sarjetas · Itaquera · Lote 5",
                pontoRetiradaLat = -23.5605, pontoRetiradaLon = -46.4905,
                pontoRetiradaNome = "Ecoponto Cidade Líder · R. Charles Manguin, 1",
                pontoDevolucaoLat = -23.5605, pontoDevolucaoLon = -46.4905,
                pontoDevolucaoNome = "Ecoponto Cidade Líder · R. Charles Manguin, 1",
                dataCriacao = 1L,
                diasSemana = "1,4", periodo = "Vespertino", subprefeitura = "Itaquera",
                validade = "01/12/2026 a 30/11/2027",
                enderecoCarrinho = "Rua Charles Manguin, 1, Jardim Marília, São Paulo, 03579-150",
                folhas = "folha_0033_mapa,folha_0033_ficha"
            ),
            SetorEntity(
                id = SETOR_0066, codigo = SETOR_0066,
                nome = "Setor IQ20303VJ0066",
                descricao = "Varrição manual de sarjetas · José Bonifácio",
                pontoRetiradaLat = -23.5507923, pontoRetiradaLon = -46.4256101,
                pontoRetiradaNome = "R. Luís Mateus, 900",
                pontoDevolucaoLat = -23.5507923, pontoDevolucaoLon = -46.4256101,
                pontoDevolucaoNome = "R. Luís Mateus, 900",
                dataCriacao = 3L,
                diasSemana = "2,5", periodo = "", subprefeitura = "Itaquera",
                enderecoCarrinho = "Rua Luís Mateus, 900, José Bonifácio, São Paulo",
                geocodificado = true,
                folhas = "folha_0066_mapa"
            )
        )
    }

    suspend fun inicializarSeNecessario() = withContext(Dispatchers.IO) {
        if (db.setorDao().contar() == 0) db.setorDao().insertSetores(setoresIniciais())
    }

    /** Setores novos que chegaram numa atualização do app (não volta os que a pessoa apagou). */
    suspend fun adicionarSetoresQueFaltam(apagados: Set<String>) = withContext(Dispatchers.IO) {
        setoresIniciais().forEach { s ->
            if (s.id !in apagados && db.setorDao().getSetorById(s.id) == null) db.setorDao().insertSetor(s)
        }
    }

    suspend fun salvarSetor(setor: SetorEntity) = withContext(Dispatchers.IO) {
        db.setorDao().insertSetor(setor.copy(dataAtualizacao = System.currentTimeMillis()))
    }

    suspend fun apagarSetor(id: String) = withContext(Dispatchers.IO) {
        db.trechoDao().deleteTrechosDoSetor(id)
        db.setorDao().deleteSetor(id)
    }

    suspend fun salvarTrecho(trecho: TrechoEntity) = withContext(Dispatchers.IO) {
        db.trechoDao().insertTrechos(listOf(trecho))
    }

    suspend fun salvarTrechos(trechos: List<TrechoEntity>) = withContext(Dispatchers.IO) {
        db.trechoDao().insertTrechos(trechos)
    }

    suspend fun apagarTrecho(id: String) = withContext(Dispatchers.IO) { db.trechoDao().deleteTrecho(id) }

    /** Marca a rua como feita (todos os lados) ou como não feita, sem registrar tempo. */
    suspend fun marcarFeito(trechoId: String, feito: Boolean) = withContext(Dispatchers.IO) {
        val t = db.trechoDao().getTrechoById(trechoId) ?: return@withContext
        val total = t.lados.coerceIn(1, 2)
        db.trechoDao().updateTrecho(
            t.copy(ladosFeitos = if (feito) (1 shl total) - 1 else 0, status = if (feito) StatusTrecho.CONCLUIDO else StatusTrecho.PENDENTE)
        )
    }

    /** Troca um trecho por dois pedaços (cortar a rua num ponto). */
    suspend fun dividirTrecho(original: String, pedacos: List<TrechoEntity>) = withContext(Dispatchers.IO) {
        db.trechoDao().deleteTrecho(original)
        db.trechoDao().insertTrechos(pedacos)
    }

    suspend fun trocarTrechosDoSetor(setorId: String, trechos: List<TrechoEntity>) = withContext(Dispatchers.IO) {
        db.trechoDao().deleteTrechosDoSetor(setorId)
        db.trechoDao().insertTrechos(trechos)
    }

    suspend fun zerarProgresso(setorId: String) = withContext(Dispatchers.IO) { db.trechoDao().zerarProgresso(setorId) }

    /** Marca uma sarjeta como varrida e guarda o tempo gasto (para as estatísticas). */
    suspend fun registrarPassada(
        trechoId: String,
        lado: Int,
        inicio: Long,
        fim: Long,
        distancia: Double,
        gps: PontoGps?
    ) = withContext(Dispatchers.IO) {
        val t = db.trechoDao().getTrechoById(trechoId) ?: return@withContext
        val total = t.lados.coerceIn(1, 2)
        // lado < 0 = a rua inteira (os dois lados juntos)
        val feitos = if (lado < 0) (1 shl total) - 1 else t.ladosFeitos or (1 shl lado)
        val completo = (0 until total).all { (feitos shr it) and 1 == 1 }
        db.trechoDao().updateTrecho(
            t.copy(ladosFeitos = feitos, status = if (completo) StatusTrecho.CONCLUIDO else StatusTrecho.EM_EXECUCAO)
        )
        db.execucaoTrechoDao().insertExecucao(
            ExecucaoTrechoEntity(
                id = UUID.randomUUID().toString(),
                trechoId = t.id,
                setorId = t.setorId,
                ruaId = t.ruaId,
                nomeRua = t.nomeRua,
                ordemPlanejada = t.ordemPlanejada,
                trabalhadorNome = "Varredor",
                horaInicial = inicio,
                horaFinal = fim,
                gpsFinalLat = gps?.lat,
                gpsFinalLon = gps?.lon,
                distanciaPercorridaMetros = distancia,
                duracaoSegundos = ((fim - inicio) / 1000).coerceAtLeast(0),
                status = "CONCLUIDO"
            )
        )
        db.syncQueueDao().enqueueItem(
            SyncQueueEntity(
                id = UUID.randomUUID().toString(),
                tipoEntidade = "LADO_VARRIDO",
                payloadJson = "{\"trechoId\":\"${t.id}\",\"lado\":$lado,\"segundos\":${(fim - inicio) / 1000}}"
            )
        )
    }

    suspend fun salvarHistorico(h: HistoricoSessaoEntity) = withContext(Dispatchers.IO) {
        db.historicoDao().insertHistorico(h)
    }

    suspend fun registrarOcorrencia(
        setorId: String,
        trechoId: String?,
        nomeRua: String?,
        tipo: TipoOcorrencia,
        observacao: String,
        gps: PontoGps
    ) = withContext(Dispatchers.IO) {
        db.ocorrenciaDao().insertOcorrencia(
            OcorrenciaEntity(
                id = UUID.randomUUID().toString(),
                setorId = setorId,
                trechoId = trechoId,
                nomeRua = nomeRua,
                tipo = tipo,
                observacao = observacao,
                lat = gps.lat,
                lon = gps.lon
            )
        )
        val obs = observacao.replace("\\", " ").replace("\"", "'")
        db.syncQueueDao().enqueueItem(
            SyncQueueEntity(
                id = UUID.randomUUID().toString(),
                tipoEntidade = "OCORRENCIA",
                payloadJson = "{\"tipo\":\"${tipo.name}\",\"obs\":\"$obs\",\"lat\":${gps.lat},\"lon\":${gps.lon}}"
            )
        )
    }

    suspend fun registrarPausa(setorId: String, motivo: TipoPausa, observacao: String, gps: PontoGps) =
        withContext(Dispatchers.IO) {
            db.pausaDao().insertPausa(
                PausaEntity(
                    id = UUID.randomUUID().toString(),
                    setorId = setorId,
                    motivo = motivo,
                    observacao = observacao,
                    lat = gps.lat,
                    lon = gps.lon
                )
            )
        }

    suspend fun retomarPausa(setorId: String) = withContext(Dispatchers.IO) {
        val ativa = db.pausaDao().getPausaAtiva(setorId)
        if (ativa != null) {
            val fim = System.currentTimeMillis()
            db.pausaDao().updatePausa(ativa.copy(horaFim = fim, duracaoSegundos = (fim - ativa.horaInicio) / 1000))
        }
    }

    suspend fun sincronizarFilaOffline() = withContext(Dispatchers.IO) {
        db.syncQueueDao().markAllAsSynced()
    }
}
