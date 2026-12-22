package com.example.model

enum class StatusSetor(val label: String) {
    RASCUNHO("Rascunho"),
    PRONTO("Pronto para Iniciar"),
    EM_EXECUCAO("Em Execução"),
    CONCLUIDO("Concluído")
}

enum class StatusTrecho(val label: String) {
    PENDENTE("Pendente"),
    EM_EXECUCAO("Em Varrição"),
    CONCLUIDO("Concluído"),
    BLOQUEADO("Bloqueado")
}

enum class StatusGpsAlerta(val label: String, val descricao: String) {
    VERDE("RUA CORRETA", "Você está no trecho planejado da rota"),
    AMARELO("APROXIMANDO-SE", "Aproximando-se do início do próximo trecho"),
    VERMELHO("FORA DA ROTA", "Atenção: você se afastou da rota planejada"),
    CINZA("GPS AGUARDANDO", "Inicie a varrição ou ative o simulador")
}

enum class TipoOcorrencia(val label: String, val iconName: String) {
    RUA_BLOQUEADA("Rua Bloqueada", "Block"),
    OBRA_NA_VIA("Obra na Via", "Construction"),
    ACESSO_IMPOSSIVEL("Acesso Impossível", "Warning"),
    CHUVA_FORTE("Chuva Forte / Temporal", "Cloud"),
    RISCO_SEGURANCA("Risco à Segurança", "Shield"),
    PROBLEMA_LOCAL("Problema no Local", "Report"),
    OUTRO("Outro Motivo", "Info")
}

enum class TipoPausa(val label: String) {
    DESCANSO("Descanso Regulamentar"),
    ALMOCO("Horário de Almoço"),
    CHUVA("Parada por Chuva"),
    HIDRATACAO("Pausa Hidratação"),
    MANUTENCAO_CARRINHO("Manutenção do Carrinho"),
    OUTRO("Outro")
}

data class PontoGps(
    val lat: Double,
    val lon: Double,
    val timestamp: Long = System.currentTimeMillis(),
    val precisaoMetros: Float = 5.0f,
    /** Rumo do movimento (graus, 0 = norte), quando a pessoa está andando */
    val rumo: Float? = null,
    val velocidade: Float? = null,
    /** Posição que o GPS deu, antes do filtro (para o diário do GPS) */
    val latBruta: Double? = null,
    val lonBruta: Double? = null
)

data class ResumoSetor(
    val totalTrechos: Int,
    val trechosConcluidos: Int,
    val trechosPendentes: Int,
    val percentualConcluido: Float,
    val distanciaTotalMetros: Double,
    val tempoTotalSegundos: Long,
    val totalOcorrencias: Int,
    val totalPausas: Int
)

data class EstatisticaRua(
    val nomeRua: String,
    val totalTrechos: Int,
    val trechosConcluidos: Int,
    val tempoMedioSegundos: Long,
    val distanciaMediaMetros: Double,
    val sentidoMaisEficiente: String
)

data class SugestaoAprendizado(
    val titulo: String,
    val descricao: String,
    val ganhoEstimado: String,
    val tipo: String
)

/* ---------- Rota do carrinho ao carrinho ---------- */

data class Ponto(val lat: Double, val lon: Double)

/** Uma passada = varrer UMA sarjeta de um trecho, num sentido (dir 0 = sentido do desenho, 1 = contrário). */
data class Passada(val trechoId: String, val lado: Int, val dir: Int)

data class PlanoRota(
    val passadas: List<Passada>,
    val metrosVarrendo: Double,
    val metrosVazio: Double,
    val minutos: Int
)

enum class FaseExecucao { INDO, VARRENDO, VOLTANDO }

data class ExecucaoRota(
    val setorId: String,
    val plano: List<Passada>,
    val indice: Int = 0,
    val fase: FaseExecucao = FaseExecucao.INDO,
    val inicio: Long = System.currentTimeMillis(),
    val inicioPassada: Long = System.currentTimeMillis(),
    val metros: Double = 0.0,
    val progresso: Double = 0.0,
    val fora: Boolean = false,
    val pulados: List<String> = emptyList(),
    /** Equipe varre os dois lados juntos: cada passada é a rua inteira */
    val porRua: Boolean = false
)

enum class ModoMapa { VER, MONTAR, CARRINHO, DEVOLUCAO }

data class Montagem(
    val a: Ponto? = null,
    val b: Ponto? = null,
    val nome: String? = null,
    val caminho: List<Ponto>? = null,
    val buscando: Boolean = false,
    val reto: Boolean = false,
    /** Rua escolhida pelo nome (todas as partes dela no mapa) */
    val ruaEscolhida: List<List<Ponto>>? = null
)

/** Uma rua do mapa da região, com todas as partes que têm o mesmo nome. */
data class RuaOsm(val nome: String, val ways: List<List<Ponto>>, val busca: String)

data class AvisoGps(
    val status: StatusGpsAlerta,
    val titulo: String,
    val detalhe: String,
    val metros: Double = 0.0
)
