package com.example.service

import com.example.data.ExecucaoTrechoEntity
import com.example.data.HistoricoSessaoEntity
import com.example.data.TrechoEntity
import com.example.model.EstatisticaRua
import com.example.model.SugestaoAprendizado

object AnalyticsLearningService {

    fun gerarEstatisticasPorRua(
        trechos: List<TrechoEntity>,
        execucoes: List<ExecucaoTrechoEntity>
    ): List<EstatisticaRua> {
        val gruposPorRua = trechos.groupBy { it.nomeRua }

        return gruposPorRua.map { (nomeRua, trechosRua) ->
            val trechoIds = trechosRua.map { it.id }.toSet()
            val execsRua = execucoes.filter { it.trechoId in trechoIds && it.duracaoSegundos > 0 }

            val totalConcluidos = execsRua.size
            val tempoMedio = if (execsRua.isNotEmpty()) {
                execsRua.map { it.duracaoSegundos }.average().toLong()
            } else {
                360L // ~6 minutos padrão
            }

            val distMedia = if (execsRua.isNotEmpty()) {
                execsRua.map { it.distanciaPercorridaMetros }.average()
            } else {
                trechosRua.sumOf { it.distanciaEstimadaMetros } / maxOf(1, trechosRua.size)
            }

            val sentido = if (execsRua.size >= 2) {
                "Sentido Crescente (Núm. ${trechosRua.firstOrNull()?.numInicialEstimado ?: 1} → ${trechosRua.lastOrNull()?.numFinalEstimado ?: 100})"
            } else {
                "Sentido Recomendado Padrão"
            }

            EstatisticaRua(
                nomeRua = nomeRua,
                totalTrechos = trechosRua.size,
                trechosConcluidos = totalConcluidos,
                tempoMedioSegundos = tempoMedio,
                distanciaMediaMetros = distMedia,
                sentidoMaisEficiente = sentido
            )
        }
    }

    /** Dicas tiradas só do que foi realmente registrado no celular (nada inventado). */
    fun gerarSugestoesAprendizado(
        historicos: List<HistoricoSessaoEntity>,
        execucoes: List<ExecucaoTrechoEntity>
    ): List<SugestaoAprendizado> {
        val sugestoes = mutableListOf<SugestaoAprendizado>()

        if (historicos.isEmpty()) {
            sugestoes.add(
                SugestaoAprendizado(
                    titulo = "Complete a primeira rota",
                    descricao = "Depois de algumas varrições o app mostra aqui quanto tempo cada rua leva e onde dá para economizar caminhada.",
                    ganhoEstimado = "Aprendendo",
                    tipo = "INICIO"
                )
            )
            return sugestoes
        }

        val completos = historicos.filter { it.trechosCompletados >= it.totalTrechos && it.totalTrechos > 0 }
        if (completos.isNotEmpty()) {
            val medioMin = completos.map { it.tempoTotalSegundos }.average() / 60.0
            val melhor = completos.minByOrNull { it.tempoTotalSegundos }!!
            sugestoes.add(
                SugestaoAprendizado(
                    titulo = "Tempo do setor completo",
                    descricao = "Em média você fecha o setor em %.0f min. O melhor dia foi %.0f min.".format(medioMin, melhor.tempoTotalSegundos / 60.0),
                    ganhoEstimado = "%d rotas completas".format(completos.size),
                    tipo = "METRICA_RITMO"
                )
            )
        }

        val ultima = historicos.first()
        if (ultima.totalOcorrencias > 0 || ultima.trechosCompletados < ultima.totalTrechos) {
            sugestoes.add(
                SugestaoAprendizado(
                    titulo = "Última rota ficou incompleta",
                    descricao = "Faltaram %d de %d lados. Use \"Refazer rota\" quando uma rua estiver bloqueada: o app recalcula a partir de onde você está.".format(
                        (ultima.totalTrechos - ultima.trechosCompletados).coerceAtLeast(0), ultima.totalTrechos
                    ),
                    ganhoEstimado = "Revisar",
                    tipo = "ROTA_EFICIENTE"
                )
            )
        }

        val porRua = execucoes.filter { it.duracaoSegundos > 0 && it.distanciaPercorridaMetros > 0 }.groupBy { it.nomeRua }
        val ritmo = porRua.mapValues { (_, l) -> l.sumOf { it.distanciaPercorridaMetros } / l.sumOf { it.duracaoSegundos } * 3.6 }
        val lenta = ritmo.minByOrNull { it.value }
        if (lenta != null && ritmo.size >= 3) {
            sugestoes.add(
                SugestaoAprendizado(
                    titulo = "Rua mais demorada: ${lenta.key}",
                    descricao = "Nela você varre a %.1f km/h. Vale checar se tem muita folha, carro parado ou subida forte.".format(lenta.value),
                    ganhoEstimado = "Atenção",
                    tipo = "HORARIO_OTIMO"
                )
            )
        }

        if (execucoes.isNotEmpty()) {
            val totalDist = execucoes.sumOf { it.distanciaPercorridaMetros }
            val totalTempo = execucoes.sumOf { it.duracaoSegundos }
            if (totalTempo > 0) {
                sugestoes.add(
                    SugestaoAprendizado(
                        titulo = "Ritmo médio varrendo",
                        descricao = "Você varre em média a %.1f km/h de sarjeta.".format((totalDist / totalTempo) * 3.6),
                        ganhoEstimado = "%d lados registrados".format(execucoes.size),
                        tipo = "METRICA_RITMO"
                    )
                )
            }
        }
        return sugestoes
    }
}
