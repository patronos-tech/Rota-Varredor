package com.example.service

import com.example.model.Ponto
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lê a folha da Prefeitura (foto ou print do mapa do setor) e acha as ruas destacadas:
 *  1. separa o destaque pela cor (a cor mais forte da foto: vermelho/amarelo do PDF, azul da folha impressa);
 *  2. afina o destaque até virar uma linha no meio da rua;
 *  3. encaixa essa linha nas ruas do OpenStreetMap da região (escala, giro e posição);
 *  4. pega as ruas do mapa que ficaram embaixo do destaque, com os nomes.
 * Tudo em Kotlin puro (sem Android), para dar para testar fora do celular.
 */
object LeitorDeFolha {

    /** Pixels ARGB. */
    class Imagem(val w: Int, val h: Int, val px: IntArray)

    data class Via(val nome: String?, val tipo: String, val pts: List<Ponto>)

    data class TrechoLido(val nome: String, val pts: List<Ponto>, val metros: Double)

    data class Resultado(
        val trechos: List<TrechoLido>,
        val metrosPorPixel: Double,
        val giroGraus: Double,
        /** Parte da linha da foto que caiu em cima de rua do mapa (0..1) */
        val acerto: Double,
        val erroMedianoMetros: Double,
        /** Quanto o encaixe se destaca de encaixes ao acaso (acima de ~6,5 é seguro) */
        val confianca: Double
    )

    val CARROS = setOf(
        "primary", "secondary", "tertiary", "residential", "unclassified", "living_street", "trunk",
        "primary_link", "secondary_link", "tertiary_link"
    )

    /* ======================= 1. Destaque ======================= */

    class Destaque(
        val w: Int, val h: Int,
        /** Faixa destacada (largura toda, incluindo etiquetas) — serve para fechar buracos */
        val faixa: BooleanArray,
        /** Linha do meio do destaque (x, y) */
        val linha: List<IntArray>
    )

    private fun hsv(c: Int, out: FloatArray) {
        val r = (c shr 16 and 255) / 255f
        val g = (c shr 8 and 255) / 255f
        val b = (c and 255) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val d = mx - mn
        var h = 0f
        if (d > 1e-6f) {
            h = when (mx) {
                r -> 60f * (((g - b) / d) % 6f)
                g -> 60f * ((b - r) / d + 2f)
                else -> 60f * ((r - g) / d + 4f)
            }
            if (h < 0) h += 360f
        }
        out[0] = h
        out[1] = if (mx > 0) d / mx else 0f
        out[2] = mx
    }

    private fun dilatar(m: BooleanArray, w: Int, h: Int, r: Int): BooleanArray {
        if (r <= 0) return m.copyOf()
        // separável: primeiro na horizontal, depois na vertical
        val t = BooleanArray(w * h)
        for (y in 0 until h) {
            var ultimo = -100000
            for (x in 0 until w) { if (m[y * w + x]) ultimo = x; if (x - ultimo <= r) t[y * w + x] = true }
            ultimo = 100000
            for (x in w - 1 downTo 0) { if (m[y * w + x]) ultimo = x; if (ultimo - x <= r) t[y * w + x] = true }
        }
        val o = BooleanArray(w * h)
        for (x in 0 until w) {
            var ultimo = -100000
            for (y in 0 until h) { if (t[y * w + x]) ultimo = y; if (y - ultimo <= r) o[y * w + x] = true }
            ultimo = 100000
            for (y in h - 1 downTo 0) { if (t[y * w + x]) ultimo = y; if (ultimo - y <= r) o[y * w + x] = true }
        }
        return o
    }

    private fun erodir(m: BooleanArray, w: Int, h: Int, r: Int): BooleanArray {
        val inv = BooleanArray(m.size) { !m[it] }
        val d = dilatar(inv, w, h, r)
        return BooleanArray(m.size) { !d[it] }
    }

    /** Distância (em pixels, aproximada 3-4) até o fundo, para cada pixel do destaque. */
    private fun distanciaAoFundo(m: BooleanArray, w: Int, h: Int): IntArray {
        val inf = 1 shl 28
        val d = IntArray(w * h) { if (m[it]) inf else 0 }
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (d[i] == 0) continue
            var v = d[i]
            if (x > 0) v = min(v, d[i - 1] + 3)
            if (y > 0) {
                v = min(v, d[i - w] + 3)
                if (x > 0) v = min(v, d[i - w - 1] + 4)
                if (x < w - 1) v = min(v, d[i - w + 1] + 4)
            }
            d[i] = v
        }
        for (y in h - 1 downTo 0) for (x in w - 1 downTo 0) {
            val i = y * w + x
            if (d[i] == 0) continue
            var v = d[i]
            if (x < w - 1) v = min(v, d[i + 1] + 3)
            if (y < h - 1) {
                v = min(v, d[i + w] + 3)
                if (x < w - 1) v = min(v, d[i + w + 1] + 4)
                if (x > 0) v = min(v, d[i + w - 1] + 4)
            }
            d[i] = v
        }
        return d
    }

    /** Afinamento de Zhang-Suen: deixa só a linha do meio. */
    private fun afinar(m0: BooleanArray, w: Int, h: Int): BooleanArray {
        val m = m0.copyOf()
        for (x in 0 until w) { m[x] = false; m[(h - 1) * w + x] = false }
        for (y in 0 until h) { m[y * w] = false; m[y * w + w - 1] = false }
        val apagar = ArrayList<Int>()
        var mudou = true
        var volta = 0
        while (mudou && volta < 200) {
            mudou = false
            volta++
            for (passo in 0..1) {
                apagar.clear()
                for (y in 1 until h - 1) {
                    val l = y * w
                    for (x in 1 until w - 1) {
                        val i = l + x
                        if (!m[i]) continue
                        val p2 = m[i - w]; val p3 = m[i - w + 1]; val p4 = m[i + 1]; val p5 = m[i + w + 1]
                        val p6 = m[i + w]; val p7 = m[i + w - 1]; val p8 = m[i - 1]; val p9 = m[i - w - 1]
                        var b = 0
                        if (p2) b++; if (p3) b++; if (p4) b++; if (p5) b++; if (p6) b++; if (p7) b++; if (p8) b++; if (p9) b++
                        if (b < 2 || b > 6) continue
                        var a = 0
                        if (!p2 && p3) a++; if (!p3 && p4) a++; if (!p4 && p5) a++; if (!p5 && p6) a++
                        if (!p6 && p7) a++; if (!p7 && p8) a++; if (!p8 && p9) a++; if (!p9 && p2) a++
                        if (a != 1) continue
                        if (passo == 0) {
                            if (p2 && p4 && p6) continue
                            if (p4 && p6 && p8) continue
                        } else {
                            if (p2 && p4 && p8) continue
                            if (p2 && p6 && p8) continue
                        }
                        apagar.add(i)
                    }
                }
                if (apagar.isNotEmpty()) { mudou = true; for (i in apagar) m[i] = false }
            }
        }
        return m
    }

    /** Componentes ligados (8 vizinhos): rótulo de cada pixel e tamanho/caixa de cada componente. */
    private class Componentes(val rotulo: IntArray, val tamanho: IntArray, val caixa: Array<IntArray>)

    private fun componentes(m: BooleanArray, w: Int, h: Int): Componentes {
        val rot = IntArray(w * h)
        val tam = ArrayList<Int>()
        val cx = ArrayList<IntArray>()
        val pilha = IntArray(w * h)
        var n = 0
        for (s in m.indices) {
            if (!m[s] || rot[s] != 0) continue
            n++
            var topo = 0
            pilha[topo++] = s
            rot[s] = n
            var cont = 0
            val bb = intArrayOf(Int.MAX_VALUE, Int.MAX_VALUE, -1, -1)
            while (topo > 0) {
                val i = pilha[--topo]
                cont++
                val x = i % w; val y = i / w
                if (x < bb[0]) bb[0] = x; if (y < bb[1]) bb[1] = y; if (x > bb[2]) bb[2] = x; if (y > bb[3]) bb[3] = y
                for (dy in -1..1) for (dx in -1..1) {
                    val xx = x + dx; val yy = y + dy
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
                    val j = yy * w + xx
                    if (m[j] && rot[j] == 0) { rot[j] = n; pilha[topo++] = j }
                }
            }
            tam.add(cont); cx.add(bb)
        }
        return Componentes(rot, tam.toIntArray(), cx.toTypedArray())
    }

    /**
     * Acha o destaque da folha. corEscolhida: cor (ARGB) tocada pela pessoa, se ela escolheu;
     * senão o app usa a cor forte que mais aparece.
     */
    fun acharDestaque(img: Imagem, corEscolhida: Int? = null): Destaque? {
        val w = img.w; val h = img.h; val n = w * h
        val H = FloatArray(n); val S = FloatArray(n); val V = FloatArray(n)
        val tmp = FloatArray(3)
        val histS = IntArray(101)
        for (i in 0 until n) {
            hsv(img.px[i], tmp); H[i] = tmp[0]; S[i] = tmp[1]; V[i] = tmp[2]
            histS[(tmp[1] * 100).toInt().coerceIn(0, 100)]++
        }
        // limite de "cor forte": os 3% mais saturados da foto (no mínimo 0,22)
        var acum = 0; var p97 = 100
        for (k in 100 downTo 0) { acum += histS[k]; if (acum >= n * 0.03) { p97 = k; break } }
        val lim = max(0.22f, p97 / 100f)

        fun mascara(hc: Float, lim2: Float): BooleanArray = BooleanArray(n) { i ->
            val dh = abs(H[i] - hc).let { min(it, 360f - it) }
            dh <= 22f && S[i] >= lim2 && V[i] > 0.15f
        }

        val faixa0: BooleanArray
        var linhaFina: BooleanArray? = null
        if (corEscolhida != null) {
            hsv(corEscolhida, tmp)
            faixa0 = mascara(tmp[0], max(0.18f, tmp[1] * 0.6f))
        } else {
            val hist = DoubleArray(36)
            var total = 0
            for (i in 0 until n) if (S[i] >= lim && V[i] > 0.15f) { hist[(H[i] / 10).toInt().coerceIn(0, 35)]++; total++ }
            if (total < n * 0.002) return null
            val suave = DoubleArray(36) { k -> hist[(k + 35) % 36] + hist[k] + hist[(k + 1) % 36] }
            val k1 = suave.indices.maxByOrNull { suave[it] }!!
            val m1 = mascara(k1 * 10f + 5f, lim * 0.75f)
            for (j in -3..3) suave[(k1 + j + 36) % 36] = 0.0
            val k2 = suave.indices.maxByOrNull { suave[it] }!!
            var junta = m1
            if (suave[k2] > total * 0.08) {
                // Segunda cor (ex.: linha vermelha dentro do destaque amarelo): junta se uma estiver colada na outra
                val m2 = mascara(k2 * 10f + 5f, lim * 0.75f)
                val raioPerto = max(4, (0.01 * max(w, h)).roundToInt())
                val perto1 = dilatar(m1, w, h, raioPerto)
                val perto2 = dilatar(m2, w, h, raioPerto)
                var c1 = 0; var c2 = 0; var d21 = 0; var d12 = 0
                for (i in 0 until n) {
                    if (m1[i]) { c1++; if (perto2[i]) d12++ }
                    if (m2[i]) { c2++; if (perto1[i]) d21++ }
                }
                if (System.getProperty("folha.debug") != null) println("   cores: k1=${k1 * 10} ($c1 px, $d12 perto) k2=${k2 * 10} ($c2 px, $d21 perto) lim=$lim")
                if (c1 > 0 && c2 > 0 && (d21 >= c2 * 0.6 || d12 >= c1 * 0.6)) {
                    junta = BooleanArray(n) { m1[it] || m2[it] }
                    // A cor com menos pixels é a linha fina no meio do destaque: é a posição exata da rua.
                    // Aceita saturação menor (borda borrada) e fecha os buracos das bolinhas dos vértices.
                    val (kFina, pertoLarga) = if (c1 < c2) k1 to perto2 else k2 to perto1
                    val mf = mascara(kFina * 10f + 5f, max(0.3f, lim * 0.45f))
                    linhaFina = erodir(dilatar(BooleanArray(n) { mf[it] && pertoLarga[it] }, w, h, 3), w, h, 2)
                }
            }
            // A faixa inclui a linha fina (em print ampliado, o miolo do destaque fica claro e só a borda é forte)
            val lf0 = linhaFina
            faixa0 = if (lf0 != null) { val d = dilatar(lf0, w, h, 3); BooleanArray(n) { junta[it] || d[it] } } else junta
        }
        // Fecha buracos pequenos (pontinhos dos vértices, letras em cima do destaque)
        var faixa = erodir(dilatar(faixa0, w, h, 2), w, h, 2)
        run {
            val fundo = BooleanArray(n) { !faixa[it] }
            val cf = componentes(fundo, w, h)
            // só buracos pequenos (bolinha, letra); quarteirão entre ruas destacadas fica vazio
            val maxLado = max(10.0, 0.009 * max(w, h))
            val encher = BooleanArray(cf.tamanho.size + 1)
            for (c in cf.tamanho.indices) {
                val bb = cf.caixa[c]
                val naBorda = bb[0] == 0 || bb[1] == 0 || bb[2] == w - 1 || bb[3] == h - 1
                encher[c + 1] = !naBorda && max(bb[2] - bb[0], bb[3] - bb[1]) + 1 <= maxLado && cf.tamanho[c] <= maxLado * maxLado
            }
            faixa = BooleanArray(n) { faixa[it] || (fundo[it] && encher[cf.rotulo[it]]) }
        }
        // Tira letras soltas e manchas pequenas (nomes de rua escritos na mesma cor)
        val comp = componentes(faixa, w, h)
        val totalPx = comp.tamanho.sum().coerceAtLeast(1)
        val diagMin = 0.10 * max(w, h)
        val manter = BooleanArray(comp.tamanho.size + 1)
        for (c in comp.tamanho.indices) {
            val bb = comp.caixa[c]
            val diag = hypot((bb[2] - bb[0]).toDouble(), (bb[3] - bb[1]).toDouble())
            manter[c + 1] = comp.tamanho[c] >= totalPx * 0.01 || diag >= diagMin
        }
        faixa = BooleanArray(n) { faixa[it] && manter[comp.rotulo[it]] }
        if (System.getProperty("folha.debug") != null) println("   faixa0 ${faixa0.count { it }}  final ${faixa.count { it }}  componentes ${comp.tamanho.size} mantidos ${manter.count { it }}")
        if (faixa.count { it } < n * 0.001) return null
        // Manchas grossas (etiqueta com o código do setor): ficam na faixa, mas saem da linha
        val dist = distanciaAoFundo(faixa, w, h)
        val vals = ArrayList<Int>()
        for (i in 0 until n) if (faixa[i]) vals.add(dist[i])
        vals.sort()
        val meiaLargura = vals[(vals.size * 0.9).toInt().coerceAtMost(vals.size - 1)].coerceAtLeast(3)
        val grosso = BooleanArray(n) { dist[it] > meiaLargura * 2.2 }
        val zonaGrossa = dilatar(grosso, w, h, (meiaLargura * 2.2 / 3).roundToInt() + 2)
        // Miolo do destaque: pixels longe da borda (vira uma faixa fina no meio da rua, sem os "anéis" de afinar)
        val limMiolo = max(2, (meiaLargura * 0.55).roundToInt())
        val linha = ArrayList<IntArray>()
        val lf = linhaFina
        if (System.getProperty("folha.debug") != null && lf != null) println("   linhaFina ${lf.count { it }}  naFaixa ${(0 until n).count { lf[it] && faixa[it] }}  semGrosso ${(0 until n).count { lf[it] && faixa[it] && !zonaGrossa[it] }}  meiaLargura $meiaLargura")
        if (lf != null) {
            for (i in 0 until n) if (lf[i] && faixa[i] && !zonaGrossa[i]) linha.add(intArrayOf(i % w, i / w))
        } else {
            for (i in 0 until n) if (faixa[i] && !zonaGrossa[i] && dist[i] >= limMiolo) linha.add(intArrayOf(i % w, i / w))
        }
        if (linha.size < 30) return null
        return Destaque(w, h, dilatar(faixa, w, h, 1), linha)
    }

    /* ======================= 2. Encaixe no mapa ======================= */

    /** Projeção local em metros (x leste, y norte). */
    private class Proj(val lat0: Double, val lon0: Double) {
        val kx = cos(Math.toRadians(lat0)) * 111320.0
        val ky = 110540.0
        fun x(p: Ponto) = (p.lon - lon0) * kx
        fun y(p: Ponto) = (p.lat - lat0) * ky
        fun ponto(x: Double, y: Double) = Ponto(lat0 + y / ky, lon0 + x / kx)
    }

    /** Grade com a distância até a rua mais perto (e qual ponto de rua é). */
    private class Grade(val x0: Double, val y0: Double, val res: Double, val w: Int, val h: Int) {
        val dist = FloatArray(w * h)
        val perto = IntArray(w * h) { -1 }
        lateinit var nota: FloatArray

        fun idx(x: Double, y: Double): Int {
            val i = floor((x - x0) / res).toInt(); val j = floor((y - y0) / res).toInt()
            return if (i < 0 || j < 0 || i >= w || j >= h) -1 else j * w + i
        }
    }

    private fun montarGrade(px: DoubleArray, py: DoubleArray, x0: Double, y0: Double, x1: Double, y1: Double, res: Double, sigma: Double): Grade {
        val w = ((x1 - x0) / res).toInt() + 1
        val h = ((y1 - y0) / res).toInt() + 1
        val g = Grade(x0, y0, res, w, h)
        val inf = Float.MAX_VALUE
        java.util.Arrays.fill(g.dist, inf)
        for (k in px.indices) {
            val i = g.idx(px[k], py[k])
            if (i >= 0) { g.dist[i] = 0f; g.perto[i] = k }
        }
        // Propaga o ponto de rua mais perto (duas passadas, 8 vizinhos)
        fun tenta(i: Int, j: Int) {
            val k = g.perto[j]
            if (k < 0) return
            val cx = g.x0 + (i % w + 0.5) * res; val cy = g.y0 + (i / w + 0.5) * res
            val d = hypot(cx - px[k], cy - py[k]).toFloat()
            if (d < g.dist[i]) { g.dist[i] = d; g.perto[i] = k }
        }
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (x > 0) tenta(i, i - 1)
            if (y > 0) { tenta(i, i - w); if (x > 0) tenta(i, i - w - 1); if (x < w - 1) tenta(i, i - w + 1) }
        }
        for (y in h - 1 downTo 0) for (x in w - 1 downTo 0) {
            val i = y * w + x
            if (x < w - 1) tenta(i, i + 1)
            if (y < h - 1) { tenta(i, i + w); if (x < w - 1) tenta(i, i + w + 1); if (x > 0) tenta(i, i + w - 1) }
        }
        val s2 = sigma * sigma
        g.nota = FloatArray(w * h) { i -> val d = g.dist[i]; if (d == inf) 0f else exp(-(d * d) / s2).toFloat() }
        return g
    }

    /** foto (px, py) -> mapa (metros): [a, b, tx; c, d, ty] (a foto tem y para baixo). */
    private class Transf(val a: Double, val b: Double, val c: Double, val d: Double, val tx: Double, val ty: Double) {
        fun x(px: Double, py: Double) = a * px + b * py + tx
        fun y(px: Double, py: Double) = c * px + d * py + ty
        fun inversa(): Transf {
            val det = a * d - b * c
            val ia = d / det; val ib = -b / det; val ic = -c / det; val id = a / det
            return Transf(ia, ib, ic, id, -(ia * tx + ib * ty), -(ic * tx + id * ty))
        }
        val escala get() = sqrt(abs(a * d - b * c))
        val giro get() = Math.toDegrees(atan2(c, a))

        companion object {
            /** escala s (m/px), giro g (graus), centro da foto (cx, cy) vai para (mx, my). */
            fun de(s: Double, g: Double, cx: Double, cy: Double, mx: Double, my: Double): Transf {
                val r = Math.toRadians(g)
                val co = cos(r) * s; val si = sin(r) * s
                // flip de y: (px - cx, -(py - cy)) girado
                val a = co; val b = si; val c = si; val d = -co
                return Transf(a, b, c, d, mx - (a * cx + b * cy), my - (c * cx + d * cy))
            }
        }
    }

    private class Candidato(val s: Double, val g: Double, val mx: Double, val my: Double, val nota: Double)

    private fun nota(gr: Grade, t: Transf, xs: DoubleArray, ys: DoubleArray): Double {
        var soma = 0.0
        for (k in xs.indices) {
            val i = gr.idx(t.x(xs[k], ys[k]), t.y(xs[k], ys[k]))
            if (i >= 0) soma += gr.nota[i]
        }
        return soma / xs.size
    }

    /**
     * Lê a folha e devolve as ruas com nomes. centro = ideia de onde fica o setor (endereço do carrinho ou GPS).
     */
    fun ler(
        img: Imagem,
        vias: List<Via>,
        centro: Ponto,
        raioBusca: Double = 1600.0,
        corEscolhida: Int? = null,
        aviso: (String) -> Unit = {}
    ): Resultado? {
        aviso("Procurando as ruas destacadas na foto…")
        val dest = acharDestaque(img, corEscolhida) ?: return null
        val proj = Proj(centro.lat, centro.lon)
        val carros = vias.filter { it.tipo in CARROS && it.pts.size >= 2 }
        if (carros.isEmpty()) return null

        // Ruas do mapa como pontos a cada 2 m
        val ox = ArrayList<Double>(); val oy = ArrayList<Double>()
        for (v in carros) {
            for (k in 1 until v.pts.size) {
                val ax = proj.x(v.pts[k - 1]); val ay = proj.y(v.pts[k - 1])
                val bx = proj.x(v.pts[k]); val by = proj.y(v.pts[k])
                val L = hypot(bx - ax, by - ay)
                val m = max(1, (L / 2).toInt())
                for (t in 0 until m) { ox.add(ax + (bx - ax) * t / m); oy.add(ay + (by - ay) * t / m) }
            }
            val u = v.pts.last(); ox.add(proj.x(u)); oy.add(proj.y(u))
        }
        val opx = ox.toDoubleArray(); val opy = oy.toDoubleArray()
        var xmin = opx.minOrNull()!!; var xmax = opx.maxOrNull()!!
        var ymin = opy.minOrNull()!!; var ymax = opy.maxOrNull()!!
        xmin -= 50; ymin -= 50; xmax += 50; ymax += 50

        // Pontos da linha da foto (centrados)
        val L = dest.linha
        val cx = L.sumOf { it[0].toDouble() } / L.size
        val cy = L.sumOf { it[1].toDouble() } / L.size
        val rnd = java.util.Random(7)
        fun amostra(n: Int): Pair<DoubleArray, DoubleArray> {
            val idx = if (L.size <= n) L.indices.toList() else List(n) { rnd.nextInt(L.size) }
            return DoubleArray(idx.size) { L[idx[it]][0].toDouble() } to DoubleArray(idx.size) { L[idx[it]][1].toDouble() }
        }

        // ---- Etapa 1: busca grossa (escala, giro, posição) ----
        aviso("Encaixando a foto no mapa…")
        val grossa = montarGrade(opx, opy, xmin, ymin, xmax, ymax, 8.0, 10.0)
        val (gx, gy) = amostra(70)
        val ladoFoto = max(dest.w, dest.h).toDouble()
        // escala: a foto inteira cobre de ~500 m a ~5 km (um setor de varrição e o entorno)
        val sMin = 500.0 / ladoFoto; val sMax = 5000.0 / ladoFoto
        val escalas = ArrayList<Double>()
        var s = sMin
        while (s <= sMax) { escalas.add(s); s *= 1.07 }
        val melhores = ArrayList<Candidato>()
        fun guardar(c: Candidato) {
            // mantém os 40 melhores, sem repetir lugar parecido
            val parecido = melhores.indexOfFirst { abs(it.mx - c.mx) < 60 && abs(it.my - c.my) < 60 && abs(ln(it.s / c.s)) < 0.1 }
            if (parecido >= 0) { if (melhores[parecido].nota < c.nota) melhores[parecido] = c; return }
            melhores.add(c)
            if (melhores.size > 60) { melhores.sortByDescending { it.nota }; while (melhores.size > 40) melhores.removeAt(melhores.size - 1) }
        }
        fun buscar(giros: List<Double>) {
            val passo = 16.0
            for (g in giros) for (esc in escalas) {
                val t0 = Transf.de(esc, g, cx, cy, 0.0, 0.0)
                val qx = DoubleArray(gx.size) { t0.x(gx[it], gy[it]) }
                val qy = DoubleArray(gx.size) { t0.y(gx[it], gy[it]) }
                // Foto muito maior que a região baixada: não serve
                val spanX = qx.maxOrNull()!! - qx.minOrNull()!!; val spanY = qy.maxOrNull()!! - qy.minOrNull()!!
                if (spanX > (xmax - xmin) * 1.1 || spanY > (ymax - ymin) * 1.1) continue
                // Nota de cada posição; no fim vale o quanto a melhor se destaca das outras (z),
                // senão a foto encolhida num bairro cheio de ruas "acerta" em qualquer lugar
                var s1 = 0.0; var s2 = 0.0; var cont = 0
                val locais = ArrayList<Candidato>()
                var my = -raioBusca
                while (my <= raioBusca) {
                    var mx = -raioBusca
                    while (mx <= raioBusca) {
                        var soma = 0.0
                        for (k in qx.indices) {
                            val i = grossa.idx(qx[k] + mx, qy[k] + my)
                            if (i >= 0) soma += grossa.nota[i]
                        }
                        val nt = soma / qx.size
                        s1 += nt; s2 += nt * nt; cont++
                        if (locais.size < 6 || nt > locais.last().nota) {
                            locais.add(Candidato(esc, g, mx, my, nt))
                            locais.sortByDescending { it.nota }
                            if (locais.size > 6) locais.removeAt(locais.size - 1)
                        }
                        mx += passo
                    }
                    my += passo
                }
                val media = s1 / cont
                val dp = sqrt(max(1e-9, s2 / cont - media * media))
                for (c in locais) if (c.nota > 0.3) guardar(Candidato(c.s, c.g, c.mx, c.my, (c.nota - media) / dp))
            }
        }
        val fina = montarGrade(opx, opy, xmin, ymin, xmax, ymax, 3.0, 5.0)
        val (fx, fy) = amostra(220)
        fun ajustar(): Candidato? {
            melhores.sortByDescending { it.nota }
            if (System.getProperty("folha.debug") != null) melhores.take(8).forEach { println("   cand s=%.3f g=%.0f m=(%.0f,%.0f) z=%.2f".format(it.s, it.g, it.mx, it.my, it.nota)) }
            var melhor: Candidato? = null
            for (c0 in melhores.take(36)) {
                var c = c0
                var bestN = nota(fina, Transf.de(c.s, c.g, cx, cy, c.mx, c.my), fx, fy)
                for (rodada in 0 until 3) {
                    val ds = listOf(0.97, 0.985, 1.0, 1.015, 1.03)
                    val dg = listOf(-2.0, -1.0, 0.0, 1.0, 2.0)
                    var achou = c
                    for (fs in ds) for (gg in dg) {
                        val es = c.s * fs; val gi = c.g + gg
                        val t0 = Transf.de(es, gi, cx, cy, 0.0, 0.0)
                        val qx = DoubleArray(fx.size) { t0.x(fx[it], fy[it]) }
                        val qy = DoubleArray(fx.size) { t0.y(fx[it], fy[it]) }
                        var dy = -30.0
                        while (dy <= 30.0) {
                            var dx = -30.0
                            while (dx <= 30.0) {
                                var soma = 0.0
                                for (k in qx.indices) {
                                    val ii = fina.idx(qx[k] + c.mx + dx, qy[k] + c.my + dy)
                                    if (ii >= 0) soma += fina.nota[ii]
                                }
                                val nt = soma / qx.size
                                if (nt > bestN) { bestN = nt; achou = Candidato(es, gi, c.mx + dx, c.my + dy, nt) }
                                dx += 5.0
                            }
                            dy += 5.0
                        }
                    }
                    if (achou === c) break
                    c = achou
                }
                // Quanto essa posição se destaca de posições ao acaso com a mesma escala e giro
                val t0 = Transf.de(c.s, c.g, cx, cy, 0.0, 0.0)
                val qx = DoubleArray(fx.size) { t0.x(fx[it], fy[it]) }
                val qy = DoubleArray(fx.size) { t0.y(fx[it], fy[it]) }
                var s1 = 0.0; var s2 = 0.0
                val nAleat = 250
                for (r in 0 until nAleat) {
                    val ox2 = (rnd.nextDouble() * 2 - 1) * raioBusca; val oy2 = (rnd.nextDouble() * 2 - 1) * raioBusca
                    var soma = 0.0
                    for (k in qx.indices) { val ii = fina.idx(qx[k] + ox2, qy[k] + oy2); if (ii >= 0) soma += fina.nota[ii] }
                    val nt = soma / qx.size
                    s1 += nt; s2 += nt * nt
                }
                val media = s1 / nAleat
                val dp = sqrt(max(1e-9, s2 / nAleat - media * media))
                val z = (bestN - media) / dp
                if (System.getProperty("folha.debug") != null) println("   fino s=%.3f g=%.1f nota=%.3f z=%.1f".format(c.s, c.g, bestN, z))
                if (melhor == null || z > melhor.nota) melhor = Candidato(c.s, c.g, c.mx, c.my, z)
            }
            return melhor
        }
        buscar(listOf(-8.0, -4.0, 0.0, 4.0, 8.0))
        aviso("Ajustando…")
        var melhor = ajustar()
        if (melhor == null || melhor.nota < 6.0) {
            // Foto de lado ou de cabeça para baixo
            aviso("Tentando a foto girada…")
            val anterior = melhor
            melhores.clear()
            val giros = ArrayList<Double>()
            for (base in listOf(90.0, 180.0, 270.0)) for (d in listOf(-8.0, -4.0, 0.0, 4.0, 8.0)) giros.add(base + d)
            buscar(giros)
            aviso("Ajustando…")
            val girada = ajustar()
            melhor = listOfNotNull(anterior, girada).maxByOrNull { it.nota }
        }
        val m0 = melhor ?: return null
        if (m0.nota < 5.0) return null

        // ---- Etapa 3: ICP (aproxima cada ponto da foto da rua mais perto) ----
        var t = Transf.de(m0.s, m0.g, cx, cy, m0.mx, m0.my)
        val (ix, iy) = amostra(3000)
        for (it in 0 until 25) {
            val raio = 20.0 + (6.0 - 20.0) * it / 24.0
            val ax = ArrayList<Double>(); val ay = ArrayList<Double>(); val bx = ArrayList<Double>(); val by = ArrayList<Double>()
            for (k in ix.indices) {
                val mx = t.x(ix[k], iy[k]); val my = t.y(ix[k], iy[k])
                val i = fina.idx(mx, my)
                if (i < 0) continue
                val q = fina.perto[i]
                if (q < 0 || fina.dist[i] > raio) continue
                ax.add(ix[k]); ay.add(iy[k]); bx.add(opx[q]); by.add(opy[q])
            }
            if (ax.size < 20) break
            val nova = similaridade(ax, ay, bx, by) ?: break
            // não deixa a escala fugir do que a busca achou (evita encolher a foto num cantinho)
            if (abs(ln(nova.escala / m0.s)) > 0.12) break
            t = nova
        }
        // Erro final
        val erros = ArrayList<Double>()
        var dentro = 0
        for (k in ix.indices) {
            val i = fina.idx(t.x(ix[k], iy[k]), t.y(ix[k], iy[k]))
            val d = if (i >= 0) fina.dist[i].toDouble() else 999.0
            erros.add(d)
            if (d < 6) dentro++
        }
        erros.sort()
        val acerto = dentro.toDouble() / ix.size
        val mediana = erros[erros.size / 2]

        // ---- Etapa 4: ruas do mapa embaixo do destaque ----
        aviso("Pegando os nomes das ruas…")
        val trechos = extrair(carros, proj, t, dest)
        return Resultado(trechos, t.escala, t.giro, acerto, mediana, m0.nota)
    }

    /** Similaridade (escala, giro, posição; com o y da foto invertido) por mínimos quadrados. */
    private fun similaridade(ax: List<Double>, ay: List<Double>, bx: List<Double>, by: List<Double>): Transf? {
        val n = ax.size
        // foto com y invertido vira (x, -y): z = x - i*y
        var cax = 0.0; var cay = 0.0; var cbx = 0.0; var cby = 0.0
        for (k in 0 until n) { cax += ax[k]; cay += -ay[k]; cbx += bx[k]; cby += by[k] }
        cax /= n; cay /= n; cbx /= n; cby /= n
        var num_r = 0.0; var num_i = 0.0; var den = 0.0
        for (k in 0 until n) {
            val zr = ax[k] - cax; val zi = -ay[k] - cay
            val wr = bx[k] - cbx; val wi = by[k] - cby
            // conj(z)*w
            num_r += zr * wr + zi * wi
            num_i += zr * wi - zi * wr
            den += zr * zr + zi * zi
        }
        if (den < 1e-9) return null
        val kr = num_r / den; val ki = num_i / den
        // mapa = K * (x, -y) + c  ->  [kr, -ki; ki, kr] * [x; -y]
        val a = kr; val b = ki; val c = ki; val d = -kr
        val tx = cbx - (kr * cax - ki * cay)
        val ty = cby - (ki * cax + kr * cay)
        return Transf(a, b, c, d, tx, ty)
    }

    private fun extrair(vias: List<Via>, proj: Proj, t: Transf, dest: Destaque): List<TrechoLido> {
        val esc = t.escala
        val tol = max(6.0, 2.2 * esc)
        // Linha da foto passada para o mapa, numa grade de 2 m para achar "tem destaque perto?"
        val lx = DoubleArray(dest.linha.size) { t.x(dest.linha[it][0].toDouble(), dest.linha[it][1].toDouble()) }
        val ly = DoubleArray(dest.linha.size) { t.y(dest.linha[it][0].toDouble(), dest.linha[it][1].toDouble()) }
        val x0 = lx.minOrNull()!! - 60; val y0 = ly.minOrNull()!! - 60
        val x1 = lx.maxOrNull()!! + 60; val y1 = ly.maxOrNull()!! + 60
        val grade = montarGrade(lx, ly, x0, y0, x1, y1, 2.0, 5.0)
        val inv = t.inversa()
        fun naFaixa(x: Double, y: Double): Boolean {
            val px = inv.x(x, y).roundToInt(); val py = inv.y(x, y).roundToInt()
            return px >= 0 && py >= 0 && px < dest.w && py < dest.h && dest.faixa[py * dest.w + px]
        }

        class Pedaco(val nome: String, var pts: MutableList<DoubleArray>, var metros: Double)
        val pedacos = ArrayList<Pedaco>()
        val densos = HashMap<Via, Triple<List<DoubleArray>, DoubleArray, BooleanArray>>()

        for (v in vias) {
            val pts = ArrayList<DoubleArray>()
            for (k in 1 until v.pts.size) {
                val ax = proj.x(v.pts[k - 1]); val ay = proj.y(v.pts[k - 1])
                val bx = proj.x(v.pts[k]); val by = proj.y(v.pts[k])
                val Lk = hypot(bx - ax, by - ay); val m = max(1, (Lk / 2).toInt())
                for (q in 0 until m) pts.add(doubleArrayOf(ax + (bx - ax) * q / m, ay + (by - ay) * q / m))
            }
            pts.add(doubleArrayOf(proj.x(v.pts.last()), proj.y(v.pts.last())))
            if (pts.none { it[0] in x0..x1 && it[1] in y0..y1 }) continue
            val n = pts.size
            val acum = DoubleArray(n)
            for (k in 1 until n) acum[k] = acum[k - 1] + hypot(pts[k][0] - pts[k - 1][0], pts[k][1] - pts[k - 1][1])
            val red = BooleanArray(n) { val i = grade.idx(pts[it][0], pts[it][1]); i >= 0 && grade.dist[i] < tol }
            val hal = BooleanArray(n) { naFaixa(pts[it][0], pts[it][1]) }
            densos[v] = Triple(pts, acum, hal)
            // Pedaços com destaque; junta os separados por buraco curto ou todo dentro da faixa (etiqueta/texto)
            val runs = ArrayList<IntArray>()
            var i = 0
            while (i < n) {
                if (red[i]) { var j = i; while (j + 1 < n && red[j + 1]) j++; runs.add(intArrayOf(i, j)); i = j + 1 } else i++
            }
            val juntos = ArrayList<IntArray>()
            for (r in runs) {
                val u = juntos.lastOrNull()
                if (u != null) {
                    val a = u[1]; val b = r[0]
                    var tudoFaixa = true
                    for (q in a..b) if (!hal[q]) { tudoFaixa = false; break }
                    if (acum[b] - acum[a] < 12 || tudoFaixa) { u[1] = r[1]; continue }
                }
                juntos.add(intArrayOf(r[0], r[1]))
            }
            val nome = v.nome ?: "Rua sem nome"
            for (r in juntos) {
                var a = r[0]; var b = r[1]
                val Lr = acum[b] - acum[a]
                if (Lr < (if (v.nome == null) 40.0 else 25.0)) continue
                // Estende as pontas pela faixa (até ~10 m) para chegar no fim da rua
                while (a > 0 && hal[a - 1] && acum[r[0]] - acum[a - 1] <= 10) a--
                while (b < n - 1 && hal[b + 1] && acum[b + 1] - acum[r[1]] <= 10) b++
                pedacos.add(Pedaco(nome, pts.subList(a, b + 1).map { it.copyOf() }.toMutableList(), acum[b] - acum[a]))
            }
        }
        // 2ª passada: pedaço embaixo da etiqueta que liga dois pedaços da mesma rua
        val porNome = pedacos.groupBy { it.nome }
        val extras = ArrayList<Pedaco>()
        for ((v, dd) in densos) {
            val nome = v.nome ?: continue
            val meus = porNome[nome] ?: continue
            val (pts, acum, hal) = dd
            fun distAos(p: DoubleArray): Double = meus.minOf { pe -> pe.pts.minOf { q -> hypot(q[0] - p[0], q[1] - p[1]) } }
            val n = pts.size
            val ja = BooleanArray(n) { distAos(pts[it]) < 3 }
            var i = 0
            while (i < n) {
                if (hal[i] && !ja[i]) {
                    var j = i
                    while (j + 1 < n && hal[j + 1] && !ja[j + 1]) j++
                    val a0 = max(0, i - 1); val b0 = min(n - 1, j + 1)
                    if (acum[j] - acum[i] >= 12 && distAos(pts[a0]) < 10 && distAos(pts[b0]) < 10) {
                        extras.add(Pedaco(nome, pts.subList(a0, b0 + 1).map { it.copyOf() }.toMutableList(), acum[b0] - acum[a0]))
                    }
                    i = j + 1
                } else i++
            }
        }
        pedacos.addAll(extras)
        // Junta pedaços da mesma rua que se encostam
        var junt = true
        while (junt) {
            junt = false
            loop@ for (i in pedacos.indices) for (j in pedacos.indices) {
                if (i == j || pedacos[i].nome != pedacos[j].nome) continue
                for (ra in listOf(false, true)) for (rb in listOf(false, true)) {
                    val A = if (ra) pedacos[i].pts.reversed() else pedacos[i].pts
                    val B = if (rb) pedacos[j].pts.reversed() else pedacos[j].pts
                    if (hypot(A.last()[0] - B.first()[0], A.last()[1] - B.first()[1]) < 6) {
                        pedacos[i].pts = (A + B.drop(1)).toMutableList()
                        pedacos[i].metros += pedacos[j].metros
                        pedacos.removeAt(j)
                        junt = true
                        break@loop
                    }
                }
            }
        }
        return pedacos.map { pe ->
            // Simplifica: tira pontos quase em linha reta
            val s = ArrayList<DoubleArray>()
            s.add(pe.pts.first())
            for (k in 1 until pe.pts.size - 1) {
                val a = s.last(); val b = pe.pts[k]; val c = pe.pts[k + 1]
                val ux = b[0] - a[0]; val uy = b[1] - a[1]; val vx = c[0] - a[0]; val vy = c[1] - a[1]
                val cr = abs(ux * vy - uy * vx) / max(hypot(vx, vy), 1e-6)
                if (cr > 0.6 || hypot(ux, uy) > 40) s.add(b)
            }
            s.add(pe.pts.last())
            TrechoLido(pe.nome, s.map { proj.ponto(it[0], it[1]) }, pe.metros)
        }.filter { it.pts.size >= 2 }
    }
}
