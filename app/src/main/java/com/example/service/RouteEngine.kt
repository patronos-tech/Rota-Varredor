package com.example.service

import com.example.data.TrechoEntity
import com.example.model.Passada
import com.example.model.PlanoRota
import com.example.model.Ponto
import org.json.JSONArray
import java.util.PriorityQueue
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Contas de distância no mapa. */
object Geo {
    private const val R = 6371000.0
    private const val RAD = Math.PI / 180.0

    fun dist(a: Ponto, b: Ponto): Double {
        val dLat = (b.lat - a.lat) * RAD
        val dLon = (b.lon - a.lon) * RAD
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(a.lat * RAD) * cos(b.lat * RAD) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * R * atan2(sqrt(h), sqrt(1 - h))
    }

    fun comprimento(pts: List<Ponto>): Double {
        var s = 0.0
        for (i in 1 until pts.size) s += dist(pts[i - 1], pts[i])
        return s
    }

    /** Direção de A para B em graus (0 = norte, 90 = leste). */
    fun rumo(a: Ponto, b: Ponto): Double {
        val y = sin((b.lon - a.lon) * RAD) * cos(b.lat * RAD)
        val x = cos(a.lat * RAD) * sin(b.lat * RAD) -
            sin(a.lat * RAD) * cos(b.lat * RAD) * cos((b.lon - a.lon) * RAD)
        return (atan2(y, x) / RAD + 360.0) % 360.0
    }

    data class Projecao(val distancia: Double, val avanco: Double, val total: Double, val ponto: Ponto)

    /** Distância do ponto até a linha e quanto já se andou ao longo dela. */
    fun projetar(p: Ponto, pts: List<Ponto>): Projecao {
        if (pts.size < 2) {
            val q = pts.firstOrNull() ?: p
            return Projecao(dist(p, q), 0.0, 0.0, q)
        }
        var melhorD = Double.MAX_VALUE
        var melhorAv = 0.0
        var melhorP = pts[0]
        var acum = 0.0
        val cosLat = cos(p.lat * RAD)
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            val ax = (a.lon - p.lon) * cosLat
            val ay = a.lat - p.lat
            val bx = (b.lon - p.lon) * cosLat
            val by = b.lat - p.lat
            val dx = bx - ax
            val dy = by - ay
            val l2 = dx * dx + dy * dy
            var t = if (l2 > 0) -(ax * dx + ay * dy) / l2 else 0.0
            t = max(0.0, min(1.0, t))
            val q = Ponto(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
            val d = dist(p, q)
            val seg = dist(a, b)
            if (d < melhorD) {
                melhorD = d; melhorAv = acum + seg * t; melhorP = q
            }
            acum += seg
        }
        return Projecao(melhorD, melhorAv, acum, melhorP)
    }

    /** Ponto que fica a X metros do começo da linha. */
    fun pontoNoAvanco(pts: List<Ponto>, metros: Double): Ponto {
        if (pts.isEmpty()) return Ponto(0.0, 0.0)
        var a = 0.0
        for (i in 1 until pts.size) {
            val d = dist(pts[i - 1], pts[i])
            if (a + d >= metros && d > 0) {
                val t = (metros - a) / d
                return Ponto(
                    pts[i - 1].lat + (pts[i].lat - pts[i - 1].lat) * t,
                    pts[i - 1].lon + (pts[i].lon - pts[i - 1].lon) * t
                )
            }
            a += d
        }
        return pts.last()
    }

    /** Direção da rua no ponto onde a pessoa está. */
    fun rumoNoAvanco(pts: List<Ponto>, metros: Double): Double {
        if (pts.size < 2) return 0.0
        var a = 0.0
        for (i in 1 until pts.size) {
            val d = dist(pts[i - 1], pts[i])
            if (a + d >= metros) return rumo(pts[i - 1], pts[i])
            a += d
        }
        return rumo(pts[pts.size - 2], pts.last())
    }

    /** Divide a linha em dois pedaços a X metros do começo. */
    fun cortar(pts: List<Ponto>, metros: Double): Pair<List<Ponto>, List<Ponto>> {
        val antes = mutableListOf(pts.first())
        var a = 0.0
        var i = 1
        while (i < pts.size) {
            val d = dist(pts[i - 1], pts[i])
            if (a + d >= metros) break
            antes.add(pts[i]); a += d; i++
        }
        val q = pontoNoAvanco(pts, metros)
        if (antes.last() != q) antes.add(q)
        val depois = mutableListOf(q)
        for (k in i until pts.size) if (pts[k] != depois.last()) depois.add(pts[k])
        return antes to depois
    }

    fun pontosDeJson(json: String): List<Ponto> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).map { i ->
            val p = arr.getJSONArray(i)
            Ponto(p.getDouble(0), p.getDouble(1))
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun paraJson(pts: List<Ponto>): String {
        val arr = JSONArray()
        pts.forEach { p ->
            val par = JSONArray()
            par.put(Math.round(p.lat * 1e6) / 1e6)
            par.put(Math.round(p.lon * 1e6) / 1e6)
            arr.put(par)
        }
        return arr.toString()
    }
}

/** Desenho da rua do trecho (ou linha reta entre início e fim, se não tiver desenho). */
fun TrechoEntity.pontos(): List<Ponto> {
    val g = Geo.pontosDeJson(geometriaJson)
    return if (g.size >= 2) g else listOf(Ponto(pontoInicialLat, pontoInicialLon), Ponto(pontoFinalLat, pontoFinalLon))
}

fun TrechoEntity.ladoFeito(lado: Int): Boolean = (ladosFeitos shr lado) and 1 == 1

fun TrechoEntity.ladosPendentes(): Int = (0 until lados.coerceIn(1, 2)).count { !ladoFeito(it) }

/**
 * Calcula a ordem das ruas: sai do carrinho, faz todas as sarjetas e volta para entregar o carrinho,
 * com o menor esforço. Leva em conta:
 *  - andar o mínimo possível "de vazio" (sem varrer) empurrando o carrinho de 9-10 kg;
 *  - subidas: varrer e empurrar morro acima cansa mais, então ele prefere descer varrendo.
 */
object RouteEngine {
    private const val K_VARRER = 6.0   // peso da subida enquanto varre
    private const val K_ANDAR = 8.0    // peso da subida andando de vazio com o carrinho
    private const val DESVIO = 1.3     // ruas não são linha reta

    class Info(val t: TrechoEntity, val pts: List<Ponto>) {
        val len: Double = Geo.comprimento(pts)
    }

    data class Local(val p: Ponto, val e: Double?)

    private data class It(val info: Info, val lado: Int, val dir: Int)

    private fun subida(e0: Double?, e1: Double?): Double =
        if (e0 == null || e1 == null) 0.0 else max(0.0, e1 - e0)

    private fun ini(i: Info, dir: Int) = if (dir == 0) i.pts.first() else i.pts.last()
    private fun fim(i: Info, dir: Int) = if (dir == 0) i.pts.last() else i.pts.first()
    private fun eIni(i: Info, dir: Int) = if (dir == 0) i.t.elevInicio else i.t.elevFim
    private fun eFim(i: Info, dir: Int) = if (dir == 0) i.t.elevFim else i.t.elevInicio

    private fun custoVarrer(i: Info, dir: Int): Double {
        val s = subida(eIni(i, dir), eFim(i, dir))
        return i.len * (1 + K_VARRER * (if (i.len > 0) s / i.len else 0.0))
    }

    private fun custoAndar(a: Ponto, ea: Double?, b: Ponto, eb: Double?): Double {
        val d = Geo.dist(a, b) * DESVIO
        if (d < 1) return d
        return d * (1 + K_ANDAR * subida(ea, eb) / d)
    }

    private fun custoTotal(seq: List<It>, origem: Local, destino: Local?): Double {
        var c = 0.0
        var pos = origem.p
        var ele = origem.e
        for (x in seq) {
            c += custoAndar(pos, ele, ini(x.info, x.dir), eIni(x.info, x.dir)) + custoVarrer(x.info, x.dir)
            pos = fim(x.info, x.dir); ele = eFim(x.info, x.dir)
        }
        if (destino != null) c += custoAndar(pos, ele, destino.p, destino.e)
        return c
    }

    fun otimizar(trechos: List<TrechoEntity>, origem: Local, destino: Local?): List<Passada> {
        val lista = mutableListOf<It>()
        trechos.forEach { t ->
            val info = Info(t, t.pontos())
            for (lado in 0 until t.lados.coerceIn(1, 2)) if (!t.ladoFeito(lado)) lista.add(It(info, lado, 0))
        }
        if (lista.isEmpty()) return emptyList()

        // 1) Começa pelo mais perto em esforço
        var seq = mutableListOf<It>()
        var pos = origem.p
        var ele = origem.e
        while (lista.isNotEmpty()) {
            var best = 0
            var bestDir = 0
            var bestC = Double.MAX_VALUE
            for (i in lista.indices) for (d in 0..1) {
                val inf = lista[i].info
                val c = custoAndar(pos, ele, ini(inf, d), eIni(inf, d)) + custoVarrer(inf, d)
                if (c < bestC) { bestC = c; best = i; bestDir = d }
            }
            val x = lista.removeAt(best).copy(dir = bestDir)
            seq.add(x)
            pos = fim(x.info, x.dir); ele = eFim(x.info, x.dir)
        }

        // 2) Melhora: virar sentido, inverter blocos (2-opt) e mudar passadas de lugar
        var atual = custoTotal(seq, origem, destino)
        val n = seq.size
        var voltas = 0
        var melhorou = true
        val inicioCalc = System.currentTimeMillis()
        fun tentar(nova: MutableList<It>): Boolean {
            val c = custoTotal(nova, origem, destino)
            if (c < atual - 0.5) { seq = nova; atual = c; melhorou = true; return true }
            return false
        }
        while (melhorou && voltas++ < 40 && System.currentTimeMillis() - inicioCalc < 6000) {
            melhorou = false
            for (a in 0 until n) {
                val v = seq.toMutableList()
                v[a] = v[a].copy(dir = 1 - v[a].dir)
                tentar(v)
            }
            for (i in 0 until n - 1) for (j in i + 1 until n) {
                val nova = ArrayList<It>(n)
                nova.addAll(seq.subList(0, i))
                for (k in j downTo i) nova.add(seq[k].copy(dir = 1 - seq[k].dir))
                nova.addAll(seq.subList(j + 1, n))
                tentar(nova)
            }
            for (f in 0 until n) for (g in 0 until n) {
                if (g == f || g == f + 1) continue
                val w = seq.toMutableList()
                val x = w.removeAt(f)
                w.add(if (g > f) g - 1 else g, x)
                tentar(w)
            }
        }
        // 3) Começa sempre pelas ruas mais perto do carrinho (ou de onde a pessoa está):
        //    se a volta ao contrário começa mais perto e custa quase o mesmo, usa ela.
        if (seq.size > 1) {
            val inv = seq.reversed().map { it.copy(dir = 1 - it.dir) }.toMutableList()
            val d0 = Geo.dist(origem.p, ini(seq.first().info, seq.first().dir))
            val d1 = Geo.dist(origem.p, ini(inv.first().info, inv.first().dir))
            if (d1 + 20 < d0 && custoTotal(inv, origem, destino) < atual * 1.08) seq = inv
        }
        return seq.map { Passada(it.info.t.id, it.lado, it.dir) }
    }

    /** Modo equipe: cada rua é uma passada só (os dois lados são varridos juntos). */
    fun porRua(trechos: List<TrechoEntity>): List<TrechoEntity> =
        trechos.filter { it.ladosPendentes() > 0 }.map { it.copy(lados = 1, ladosFeitos = 0) }

    /** Escolhe o sentido de cada passada de uma ordem fixa, com o menor esforço total. */
    private fun melhoresSentidos(itens: List<It>, origem: Local, destino: Local?): List<It> {
        if (itens.isEmpty()) return itens
        val n = itens.size
        val custo = Array(n) { DoubleArray(2) }
        val de = Array(n) { IntArray(2) }
        for (d in 0..1) {
            val i0 = itens[0].info
            custo[0][d] = custoAndar(origem.p, origem.e, ini(i0, d), eIni(i0, d)) + custoVarrer(i0, d)
        }
        for (k in 1 until n) for (d in 0..1) {
            val ant = itens[k - 1].info
            val cur = itens[k].info
            var melhor = Double.MAX_VALUE
            var arg = 0
            for (pd in 0..1) {
                val c = custo[k - 1][pd] + custoAndar(fim(ant, pd), eFim(ant, pd), ini(cur, d), eIni(cur, d))
                if (c < melhor) { melhor = c; arg = pd }
            }
            custo[k][d] = melhor + custoVarrer(cur, d)
            de[k][d] = arg
        }
        val ult = itens[n - 1].info
        fun final(d: Int): Double = custo[n - 1][d] + (destino?.let { custoAndar(fim(ult, d), eFim(ult, d), it.p, it.e) } ?: 0.0)
        var d = if (final(0) <= final(1)) 0 else 1
        val dirs = IntArray(n)
        for (k in n - 1 downTo 0) { dirs[k] = d; d = de[k][d] }
        return itens.mapIndexed { k, x -> x.copy(dir = dirs[k]) }
    }

    /**
     * Segue a ordem de ruas que a equipe escolheu. O app só decide por qual ponta entrar em cada rua;
     * as ruas que ficaram fora da lista entram no fim, na melhor ordem.
     */
    fun seguirOrdem(trechos: List<TrechoEntity>, ordem: List<String>, origem: Local, destino: Local?): List<Passada> {
        val mapa = trechos.associateBy { it.id }
        val itens = mutableListOf<It>()
        ordem.distinct().forEach { id ->
            val t = mapa[id] ?: return@forEach
            val info = Info(t, t.pontos())
            for (lado in 0 until t.lados.coerceIn(1, 2)) if (!t.ladoFeito(lado)) itens.add(It(info, lado, 0))
        }
        val resto = trechos.filter { it.id !in ordem && it.ladosPendentes() > 0 }
        val escolhidos = melhoresSentidos(itens, origem, if (resto.isEmpty()) destino else null)
        val ultimo = escolhidos.lastOrNull()
        val depois = if (ultimo != null) Local(fim(ultimo.info, ultimo.dir), eFim(ultimo.info, ultimo.dir)) else origem
        return escolhidos.map { Passada(it.info.t.id, it.lado, it.dir) } + otimizar(resto, depois, destino)
    }

    /** Ritmo de referência: varrição ~1,05 km/h de sarjeta (média de SP), andando com o carrinho ~4,2 km/h. */
    const val KMH_VARRER = 1.05
    const val KMH_ANDAR = 4.2

    private fun minutosAndando(a: Ponto, ea: Double?, b: Ponto, eb: Double?, kmhAndar: Double): Double {
        val d = Geo.dist(a, b) * DESVIO
        if (d < 1) return 0.0
        val s = if (ea != null && eb != null) (eb - ea) / d else 0.0
        val tobler = Math.exp(-3.5 * (Math.abs(s + 0.05) - 0.05))   // subida/descida andando
        return d / (kmhAndar * 1000 / 60 * tobler)
    }

    /**
     * Minutos para fazer as passadas: varrendo (mais devagar na subida), andando entre elas e
     * pausas de 10 min a cada 50 min trabalhados.
     */
    fun estimarMinutos(
        plano: List<Passada>, trechos: List<TrechoEntity>, origem: Local?, destino: Local?,
        kmhVarrer: Double = KMH_VARRER, kmhAndar: Double = KMH_ANDAR, comPausas: Boolean = true
    ): Int {
        val mapa = trechos.associateBy { it.id }
        val vV = kmhVarrer * 1000 / 60
        var min = 0.0
        var pos = origem?.p
        var ele = origem?.e
        for (p in plano) {
            val t = mapa[p.trechoId] ?: continue
            val pts = orientado(t, p.dir)
            val e0 = if (p.dir == 0) t.elevInicio else t.elevFim
            val e1 = if (p.dir == 0) t.elevFim else t.elevInicio
            if (pos != null) min += minutosAndando(pos, ele, pts.first(), e0, kmhAndar)
            val L = Geo.comprimento(pts)
            val s = if (e0 != null && e1 != null && L > 0) (e1 - e0) / L else 0.0
            val f = if (s > 0) 1 + 7 * s else max(0.93, 1 + s)
            min += L / vV * f
            pos = pts.last(); ele = e1
        }
        if (destino != null && pos != null) min += minutosAndando(pos, ele, destino.p, destino.e, kmhAndar)
        if (comPausas) min += Math.floor(min / 50) * 10
        return min.roundToInt()
    }

    fun resumo(plano: List<Passada>, trechos: List<TrechoEntity>, origem: Local, destino: Local?, kmhVarrer: Double = KMH_VARRER): PlanoRota {
        val mapa = trechos.associateBy { it.id }
        var varrer = 0.0
        var vazio = 0.0
        var pos = origem.p
        plano.forEach { p ->
            val t = mapa[p.trechoId] ?: return@forEach
            val pts = orientado(t, p.dir)
            vazio += Geo.dist(pos, pts.first()) * DESVIO
            varrer += Geo.comprimento(pts)
            pos = pts.last()
        }
        if (destino != null) vazio += Geo.dist(pos, destino.p) * DESVIO
        return PlanoRota(plano, varrer, vazio, estimarMinutos(plano, trechos, origem, destino, kmhVarrer))
    }

    fun orientado(t: TrechoEntity, dir: Int): List<Ponto> = if (dir == 0) t.pontos() else t.pontos().reversed()

    /** Lado da sarjeta para quem anda no sentido da passada. */
    fun ladoDaMao(lado: Int, dir: Int): String = if ((lado == 0) == (dir == 0)) "direita" else "esquerda"

    /** Ponto da rua mais perto do toque (e a distância até ela). */
    fun pontoNasRuas(p: Ponto, ways: List<List<Ponto>>): Pair<Ponto, Double>? {
        var melhor: Pair<Ponto, Double>? = null
        ways.filter { it.size > 1 }.forEach { w ->
            val pr = Geo.projetar(p, w)
            if (melhor == null || pr.distancia < melhor!!.second) melhor = pr.ponto to pr.distancia
        }
        return melhor
    }

    /**
     * Menor caminho seguindo as ruas de mesmo nome (desenho do OpenStreetMap).
     * Os pontos tocados são "encaixados" no pedaço de rua mais perto, mesmo no meio de um quarteirão.
     */
    fun caminhoNasRuas(ways: List<List<Ponto>>, a: Ponto, b: Ponto, maxDist: Double = 80.0): List<Ponto>? {
        val idx = HashMap<String, Int>()
        val nos = ArrayList<Ponto>()
        val viz = ArrayList<MutableList<Pair<Int, Double>>>()
        val segs = ArrayList<Pair<Int, Int>>()
        fun chave(p: Ponto) = "%.7f,%.7f".format(java.util.Locale.US, p.lat, p.lon)
        fun novoNo(p: Ponto): Int { nos.add(p); viz.add(mutableListOf()); return nos.size - 1 }
        fun no(p: Ponto): Int = idx.getOrPut(chave(p)) { novoNo(p) }
        fun ligar(x: Int, y: Int, d: Double) { viz[x].add(y to d); viz[y].add(x to d) }
        ways.forEach { w ->
            for (i in w.indices) {
                val k = no(w[i])
                if (i > 0) {
                    val k0 = no(w[i - 1])
                    if (k0 != k) { ligar(k0, k, Geo.dist(w[i - 1], w[i])); segs.add(k0 to k) }
                }
            }
        }
        if (segs.isEmpty()) return null
        data class Encaixe(val seg: Int, val q: Ponto, val d: Double)
        fun encaixar(p: Ponto): Encaixe {
            var best = Encaixe(0, nos[segs[0].first], Double.MAX_VALUE)
            segs.forEachIndexed { i, (x, y) ->
                val pr = Geo.projetar(p, listOf(nos[x], nos[y]))
                if (pr.distancia < best.d) best = Encaixe(i, pr.ponto, pr.distancia)
            }
            return best
        }
        val ea = encaixar(a)
        val eb = encaixar(b)
        if (ea.d > maxDist || eb.d > maxDist) return null
        fun inserir(e: Encaixe): Int {
            val n = novoNo(e.q)
            val (x, y) = segs[e.seg]
            ligar(n, x, Geo.dist(e.q, nos[x])); ligar(n, y, Geo.dist(e.q, nos[y]))
            return n
        }
        val s = inserir(ea)
        val t = inserir(eb)
        if (ea.seg == eb.seg) ligar(s, t, Geo.dist(ea.q, eb.q))
        val dist = DoubleArray(nos.size) { Double.MAX_VALUE }
        val prev = IntArray(nos.size) { -1 }
        dist[s] = 0.0
        val fila = PriorityQueue<Pair<Int, Double>>(compareBy { it.second })
        fila.add(s to 0.0)
        while (fila.isNotEmpty()) {
            val (u, du) = fila.poll()!!
            if (du > dist[u]) continue
            if (u == t) break
            for ((v, w) in viz[u]) {
                val nd = du + w
                if (nd < dist[v]) { dist[v] = nd; prev[v] = u; fila.add(v to nd) }
            }
        }
        if (dist[t] == Double.MAX_VALUE) return null
        val cam = ArrayList<Ponto>()
        var c = t
        while (c != -1) { cam.add(0, nos[c]); c = prev[c] }
        return if (cam.size >= 2 && Geo.comprimento(cam) > 1.0) cam else null
    }

    /** A rua inteira: o caminho mais comprido entre as pontas das partes com o mesmo nome. */
    fun ruaInteira(ways: List<List<Ponto>>): List<Ponto>? {
        val pontas = ways.filter { it.size > 1 }.flatMap { listOf(it.first(), it.last()) }
            .distinctBy { "%.6f,%.6f".format(java.util.Locale.US, it.lat, it.lon) }.take(40)
        var melhor: List<Ponto>? = null
        var melhorL = 0.0
        for (i in pontas.indices) for (j in i + 1 until pontas.size) {
            val c = caminhoNasRuas(ways, pontas[i], pontas[j], 5.0) ?: continue
            val l = Geo.comprimento(c)
            if (l > melhorL) { melhorL = l; melhor = c }
        }
        return melhor
    }

    /** Texto sem acento e em minúsculas, para achar a rua pelo nome. */
    fun normalizar(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private val PREFIXOS = Regex("^(rua|r|avenida|av|travessa|tv|alameda|al|praca|estrada|estr|viela|largo) ")

    /** Ruas da região cujo nome bate com o que a pessoa digitou (sem precisar de acento ou de "Rua"). */
    fun buscarRuas(ruas: List<com.example.model.RuaOsm>, texto: String): List<com.example.model.RuaOsm> {
        val q = normalizar(texto).replace(PREFIXOS, "")
        if (q.length < 2) return emptyList()
        return ruas.filter { it.busca.contains(q) }
            .sortedWith(compareBy({ !it.busca.replace(PREFIXOS, "").startsWith(q) }, { it.nome }))
            .take(30)
    }
}
