package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.SetorEntity
import com.example.data.TrechoEntity
import com.example.model.ModoMapa
import com.example.model.Montagem
import com.example.model.PontoGps
import com.example.model.Ponto
import com.example.service.Geo
import com.example.service.ladosPendentes
import com.example.service.pontos
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/** Tudo que o mapa precisa desenhar. */
data class DadosMapa(
    val setor: SetorEntity?,
    val trechos: List<TrechoEntity>,
    val ordem: Map<String, Int>,
    val carrinho: Ponto?,
    val devolucao: Ponto?,
    val destaque: List<Ponto>?,
    val guia: List<Ponto>?,
    val posicao: PontoGps?,
    val montagem: Montagem,
    val modo: ModoMapa,
    val seguir: Boolean,
    /** Muda de valor quando é para enquadrar o setor inteiro de novo */
    val enquadrar: Int,
    /** Para onde a pessoa está virada (bússola), graus */
    val rumoVoce: Float? = null,
    /** Mapa gira junto com a pessoa (para onde ela olha fica para cima) */
    val girar: Boolean = false,
    /** Próxima rua (aparece tracejada) */
    val proxima: List<Ponto>? = null,
    /** Contadores: cada vez que mudam, o mapa aproxima, afasta ou centraliza na pessoa */
    val zoomMais: Int = 0,
    val zoomMenos: Int = 0,
    val centrar: Int = 0,
    /** Ruas puladas hoje (aparecem cinza, tracejadas) */
    val foraHoje: Set<String> = emptySet(),
    /** Rua que está sendo varrida agora */
    val atualId: String? = null,
    /** "limpo" (mapa claro, CARTO) ou "osm" (OpenStreetMap padrão) */
    val estilo: String = "osm",
    /** Pedaços de cada rua por onde o GPS viu a equipe varrer (trechoId -> "0110…") */
    val cobertura: Map<String, String> = emptyMap(),
    /** Sem internet: ruas guardadas no celular, desenhadas pelo app com os nomes */
    val ruasBase: List<com.example.service.LeitorDeFolha.Via>? = null
)

/** Nome da rua escrito ao longo dela (para o mapa sem internet). */
private fun rotulo(ctx: Context, texto: String, grausBrutos: Float): BitmapDrawable {
    var g = ((grausBrutos % 360f) + 360f) % 360f
    // texto nunca de cabeça para baixo
    if (g > 90f && g < 270f) g = (g + 180f) % 360f
    val chave = "rot|$texto|${(g / 5).toInt()}"
    return cacheIcones.getOrPut(chave) {
        val dens = ctx.resources.displayMetrics.density
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11.5f * dens; typeface = android.graphics.Typeface.DEFAULT_BOLD }
        val largura = p.measureText(texto)
        val lado = (largura + 12 * dens).toInt()
        val bmp = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.rotate(g - 90f, lado / 2f, lado / 2f)
        val y = lado / 2f + p.textSize / 3f
        p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f * dens; p.color = 0xFFFFFFFF.toInt()
        c.drawText(texto, (lado - largura) / 2f, y, p)
        p.style = Paint.Style.FILL; p.color = 0xFF3F4A44.toInt()
        c.drawText(texto, (lado - largura) / 2f, y, p)
        BitmapDrawable(ctx.resources, bmp)
    }
}

/** Pedaço da linha entre "a" e "b" metros do começo. */
private fun subLinha(pts: List<Ponto>, a: Double, b: Double): List<Ponto> {
    val depois = Geo.cortar(pts, a).second
    return Geo.cortar(depois, b - a).first
}

/** Partes da rua já varridas (sequências de "1" na cobertura). */
private fun partesVarridas(pts: List<Ponto>, cob: String): List<List<Ponto>> {
    if (cob.isEmpty() || !cob.contains('1') || pts.size < 2) return emptyList()
    val total = Geo.comprimento(pts)
    val passo = total / cob.length
    val partes = mutableListOf<List<Ponto>>()
    var i = 0
    while (i < cob.length) {
        if (cob[i] == '1') {
            var j = i
            while (j + 1 < cob.length && cob[j + 1] == '1') j++
            partes.add(subLinha(pts, i * passo, minOf(total, (j + 1) * passo)))
            i = j + 1
        } else i++
    }
    return partes.filter { it.size >= 2 }
}

/* Cores do mapa: dá para ver de relance o que falta e o que já foi feito */
private val COR_FALTA = 0xFFF97316.toInt()        // laranja: falta varrer
private val COR_FALTA_ESCURA = 0xFFEA580C.toInt()
private val COR_FEITA = 0xFF16A34A.toInt()        // verde: já varrida
private val COR_ATUAL_BORDA = 0xFF7C2D12.toInt()  // borda marrom da rua de agora
private val COR_PULADA = 0xFF94A3B8.toInt()       // cinza: pulada hoje
private val COR_CAMINHO = 0xFF1D4ED8.toInt()      // azul: caminho até a próxima rua
private val COR_CARRINHO = 0xFF0E5A3C.toInt()

/** Mapa claro e nítido (imagens em alta resolução), bom para ver as ruas coloridas por cima. */
private val MAPA_LIMPO = org.osmdroid.tileprovider.tilesource.XYTileSource(
    "CartoVoyager2x", 0, 20, 256, "@2x.png",
    arrayOf(
        "https://a.basemaps.cartocdn.com/rastertiles/voyager/",
        "https://b.basemaps.cartocdn.com/rastertiles/voyager/",
        "https://c.basemaps.cartocdn.com/rastertiles/voyager/",
        "https://d.basemaps.cartocdn.com/rastertiles/voyager/"
    ),
    "© OpenStreetMap © CARTO"
)

private fun fonteDoMapa(estilo: String) = if (estilo == "osm") TileSourceFactory.MAPNIK else MAPA_LIMPO

private fun gp(p: Ponto) = GeoPoint(p.lat, p.lon)

private class EstadoMapa {
    var ultimoEnquadramento: String = ""
    var ultimaSeguida: PontoGps? = null
    var ultimaRua: String = ""
    var chaveDesenho: Int = 0
    var giro: Float = 0f
    var zoomMais = 0
    var zoomMenos = 0
    var centrar = 0
    var voce: Marker? = null
    var circulo: org.osmdroid.views.overlay.Polygon? = null
    var estilo: String = ""
    val setas = mutableListOf<Pair<Marker, Float>>()
}

@SuppressLint("ClickableViewAccessibility")
@Composable
fun OsmMapa(
    dados: DadosMapa,
    onToque: (Ponto) -> Unit,
    onArrastou: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val toque by rememberUpdatedState(onToque)
    val arrastou by rememberUpdatedState(onArrastou)
    val estado = remember { EstadoMapa() }

    val mapView = remember {
        MapView(context).apply {
            setTileSource(fonteDoMapa(dados.estilo))
            // Onde o mapa ainda não carregou (ou sem internet): fundo claro liso, sem a grade cinza
            overlayManager.tilesOverlay.loadingBackgroundColor = 0xFFF2EFE9.toInt()
            overlayManager.tilesOverlay.loadingLineColor = 0xFFF2EFE9.toInt()
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 5.0
            maxZoomLevel = 21.0
            controller.setZoom(16.0)
            isTilesScaledToDpi = true
            setOnTouchListener { _, ev ->
                if (ev.action == MotionEvent.ACTION_MOVE) arrastou()
                false
            }
        }
    }
    val eventos = remember {
        MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                toque(Ponto(p.latitude, p.longitude))
                return true
            }

            override fun longPressHelper(p: GeoPoint): Boolean = false
        })
    }

    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        mapView.onResume()
        onDispose {
            lifecycle.removeObserver(obs)
            mapView.onPause()
            mapView.onDetach()
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { mv -> desenhar(mv, dados, eventos, estado) }
    )
}

private fun desenhar(mv: MapView, d: DadosMapa, eventos: MapEventsOverlay, estado: EstadoMapa) {
    val ctx = mv.context
    val dens = ctx.resources.displayMetrics.density

    if (d.estilo != estado.estilo) {
        if (estado.estilo.isNotEmpty()) mv.setTileSource(fonteDoMapa(d.estilo))
        estado.estilo = d.estilo
    }

    // Giro do mapa: para onde a pessoa olha fica para cima
    val giro = if (d.girar && d.rumoVoce != null) -d.rumoVoce else 0f
    if (Math.abs(giro - estado.giro) >= 2f || (giro == 0f && estado.giro != 0f)) {
        estado.giro = giro
        mv.mapOrientation = giro
        estado.setas.forEach { (m, r) -> m.icon = seta(ctx, r + giro) }
    }

    val chave = listOf(
        d.trechos.map { it.id to it.ladosFeitos }, d.trechos.map { it.geometriaJson.length }, d.ordem, d.destaque, d.guia,
        d.montagem, d.modo, d.carrinho, d.devolucao, d.enquadrar, d.setor?.id, d.foraHoje, d.atualId, d.cobertura,
        d.ruasBase?.size
    ).hashCode()
    if (chave != estado.chaveDesenho || estado.voce == null) {
        estado.chaveDesenho = chave
        redesenhar(mv, d, eventos, estado, ctx, dens)
    }
    atualizarVoce(mv, d, estado, ctx)
    comandos(mv, d, estado)
    mv.invalidate()
}

/** Você: bolinha azul com o "farol" para onde está virado, e o círculo de precisão do GPS. */
private fun atualizarVoce(mv: MapView, d: DadosMapa, estado: EstadoMapa, ctx: Context) {
    val m = estado.voce ?: return
    val c = estado.circulo ?: return
    val pos = d.posicao
    if (pos == null) {
        m.isEnabled = false
        c.isEnabled = false
        return
    }
    val gp = GeoPoint(pos.lat, pos.lon)
    m.position = gp
    m.isEnabled = true
    val rumo = d.rumoVoce ?: pos.rumo
    m.icon = voce(ctx, rumo?.let { it + estado.giro })
    val prec = pos.precisaoMetros.toDouble().coerceIn(3.0, 200.0)
    c.points = org.osmdroid.views.overlay.Polygon.pointsAsCircle(gp, prec)
    c.isEnabled = prec > 6
}

private fun comandos(mv: MapView, d: DadosMapa, estado: EstadoMapa) {
    if (d.zoomMais != estado.zoomMais) {
        estado.zoomMais = d.zoomMais
        mv.controller.setZoom((mv.zoomLevelDouble + 1).coerceAtMost(mv.maxZoomLevel))
    }
    if (d.zoomMenos != estado.zoomMenos) {
        estado.zoomMenos = d.zoomMenos
        mv.controller.setZoom((mv.zoomLevelDouble - 1).coerceAtLeast(mv.minZoomLevel))
    }
    val pos = d.posicao
    if (d.centrar != estado.centrar) {
        estado.centrar = d.centrar
        if (pos != null) {
            if (mv.zoomLevelDouble < 17.0) mv.controller.setZoom(17.5)
            mv.controller.animateTo(GeoPoint(pos.lat, pos.lon))
        }
    }
    // Seguir a pessoa durante a varrição
    if (d.seguir && pos != null && pos != estado.ultimaSeguida) {
        estado.ultimaSeguida = pos
        if (mv.zoomLevelDouble < 16.5) mv.controller.setZoom(17.5)
        mv.controller.animateTo(GeoPoint(pos.lat, pos.lon))
    }
}

private fun redesenhar(mv: MapView, d: DadosMapa, eventos: MapEventsOverlay, estado: EstadoMapa, ctx: Context, dens: Float) {
    mv.overlays.clear()
    estado.setas.clear()

    fun linha(pts: List<Ponto>, cor: Int, largura: Float, tracejada: Boolean = false): Polyline {
        val pl = Polyline(mv)
        pl.setPoints(pts.map { gp(it) })
        pl.outlinePaint.color = cor
        pl.outlinePaint.strokeWidth = largura * dens
        pl.outlinePaint.strokeCap = Paint.Cap.ROUND
        pl.outlinePaint.strokeJoin = Paint.Join.ROUND
        if (tracejada) pl.outlinePaint.pathEffect = DashPathEffect(floatArrayOf(10f * dens, 8f * dens), 0f)
        return pl
    }

    fun marcador(p: Ponto, icone: BitmapDrawable, centro: Boolean = true): Marker {
        val m = Marker(mv)
        m.position = gp(p)
        m.icon = icone
        m.setAnchor(Marker.ANCHOR_CENTER, if (centro) Marker.ANCHOR_CENTER else Marker.ANCHOR_BOTTOM)
        m.setOnMarkerClickListener { _, _ -> false }
        return m
    }

    val emRota = d.destaque != null
    // Sem internet: desenha as ruas guardadas (como um mapa simples) por baixo de tudo
    d.ruasBase?.let { base ->
        for (v in base) {
            if (v.pts.size < 2) continue
            val larga = v.tipo in setOf("primary", "secondary", "trunk", "tertiary")
            mv.overlays.add(linha(v.pts, 0xFFC9C3B8.toInt(), if (larga) 10f else 7.5f))
            mv.overlays.add(linha(v.pts, 0xFFFFFFFF.toInt(), if (larga) 7.5f else 5f))
        }
        // um nome por rua, no meio do pedaço mais comprido
        base.filter { it.nome != null && it.pts.size >= 2 }.groupBy { it.nome!! }.forEach { (nome, vs) ->
            val v = vs.maxByOrNull { Geo.comprimento(it.pts) } ?: return@forEach
            val L = Geo.comprimento(v.pts)
            if (L < 60) return@forEach
            val p = Geo.pontoNoAvanco(v.pts, L / 2)
            val r = Geo.rumoNoAvanco(v.pts, L / 2).toFloat()
            mv.overlays.add(marcador(p, rotulo(ctx, nome.removePrefix("Rua ").removePrefix("Avenida ").let { if (nome.startsWith("Avenida")) "Av. $it" else it }, r + estado.giro)))
        }
    }
    // Ruas do setor. Ordem de desenho: feitas embaixo, as que faltam por cima (nos cruzamentos aparece o que falta)
    val ordenadas = d.trechos.sortedBy { if (it.ladosPendentes() == 0) 0 else 1 }
    val marcas = mutableListOf<Marker>()
    ordenadas.forEach { t ->
        if (t.id == d.atualId) return@forEach
        val pts = t.pontos()
        val feito = t.ladosPendentes() == 0
        val parcial = !feito && t.ladosFeitos != 0
        val meio = Geo.pontoNoAvanco(pts, Geo.comprimento(pts) / 2)
        when {
            feito -> {
                mv.overlays.add(linha(pts, 0xFFFFFFFF.toInt(), 10f))
                mv.overlays.add(linha(pts, COR_FEITA, 6.5f))
                marcas.add(marcador(meio, icone(ctx, "✓", COR_FEITA, 9)))
            }
            t.id in d.foraHoje -> {
                mv.overlays.add(linha(pts, 0xCCFFFFFF.toInt(), 8f))
                mv.overlays.add(linha(pts, COR_PULADA, 4.5f, tracejada = true))
            }
            else -> {
                mv.overlays.add(linha(pts, 0xFFFFFFFF.toInt(), 11.5f))
                mv.overlays.add(linha(pts, COR_FALTA, 7.5f))
                // O pedaço que o GPS já viu varrer fica verde
                d.cobertura[t.id]?.let { cob -> partesVarridas(pts, cob).forEach { mv.overlays.add(linha(it, COR_FEITA, 7.5f)) } }
                // Lado a lado: metade feita aparece com um fio verde no meio
                if (parcial) mv.overlays.add(linha(pts, COR_FEITA, 2.5f))
                val n = d.ordem[t.id]
                if (n != null && !emRota) marcas.add(marcador(meio, icone(ctx, n.toString(), COR_FALTA_ESCURA, 11)))
            }
        }
    }
    marcas.forEach { mv.overlays.add(it) }

    // Rua de agora: mais grossa, com borda escura e setas brancas mostrando o sentido
    d.destaque?.let { pts ->
        mv.overlays.add(linha(pts, 0xFFFFFFFF.toInt(), 18f))
        mv.overlays.add(linha(pts, COR_ATUAL_BORDA, 14f))
        mv.overlays.add(linha(pts, COR_FALTA, 9.5f))
        d.trechos.find { it.id == d.atualId }?.let { t ->
            d.cobertura[t.id]?.let { cob -> partesVarridas(t.pontos(), cob).forEach { mv.overlays.add(linha(it, COR_FEITA, 9.5f)) } }
        }
        val total = Geo.comprimento(pts)
        val qtd = (total / 70).toInt().coerceIn(2, 6)
        (1..qtd).forEach { k ->
            val f = k / (qtd + 1.0)
            val p = Geo.pontoNoAvanco(pts, total * f)
            val r = Geo.rumoNoAvanco(pts, total * f).toFloat()
            val m = marcador(p, seta(ctx, r + estado.giro))
            estado.setas.add(m to r)
            mv.overlays.add(m)
        }
    }
    // Caminho até o começo da próxima rua / até o carrinho
    d.guia?.let {
        mv.overlays.add(linha(it, 0xFFFFFFFF.toInt(), 7f, tracejada = true))
        mv.overlays.add(linha(it, COR_CAMINHO, 4f, tracejada = true))
    }

    // Montagem de trecho
    if (d.modo == ModoMapa.MONTAR) {
        d.montagem.ruaEscolhida?.forEach { w -> mv.overlays.add(linha(w, 0x99F97316.toInt(), 14f)) }
        d.montagem.caminho?.let { mv.overlays.add(linha(it, 0xFFEA580C.toInt(), 8f)) }
        d.montagem.a?.let { mv.overlays.add(marcador(it, icone(ctx, "1", 0xFF0E5A3C.toInt(), 15))) }
        d.montagem.b?.let { mv.overlays.add(marcador(it, icone(ctx, "2", 0xFFEA580C.toInt(), 15))) }
    }

    // Carrinho
    d.carrinho?.let { mv.overlays.add(marcador(it, icone(ctx, "C", COR_CARRINHO, 16))) }
    if (d.devolucao != null && d.carrinho != null && Geo.dist(d.devolucao, d.carrinho) > 5) {
        mv.overlays.add(marcador(d.devolucao, icone(ctx, "E", COR_CARRINHO, 16)))
    }

    // Você (posição e ícone são atualizados sem redesenhar o resto)
    val circulo = org.osmdroid.views.overlay.Polygon(mv).apply {
        fillPaint.color = 0x262563EB
        outlinePaint.color = 0x662563EB
        outlinePaint.strokeWidth = 1.5f * dens
        setOnClickListener { _, _, _ -> false }
    }
    estado.circulo = circulo
    mv.overlays.add(circulo)
    val eu = Marker(mv).apply {
        position = GeoPoint(0.0, 0.0)
        icon = voce(ctx, null)
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        setOnMarkerClickListener { _, _ -> false }
        isEnabled = false
    }
    estado.voce = eu
    mv.overlays.add(eu)

    // Toques no mapa ficam por cima de tudo
    mv.overlays.add(eventos)

    // Enquadrar o setor
    val chave = "${d.setor?.id}:${d.enquadrar}"
    if (chave != estado.ultimoEnquadramento && d.setor != null) {
        estado.ultimoEnquadramento = chave
        val pontos = d.trechos.flatMap { it.pontos() } + listOfNotNull(d.carrinho, d.devolucao)
        val acao: () -> Unit = {
            if (pontos.size >= 2 && pontos.distinct().size >= 2) {
                val box = BoundingBox.fromGeoPoints(pontos.map { gp(it) })
                mv.zoomToBoundingBox(box.increaseByScale(1.15f), false)
            } else if (pontos.isNotEmpty()) {
                mv.controller.setZoom(17.5)
                mv.controller.setCenter(gp(pontos.first()))
            }
        }
        if (mv.width > 0 && mv.height > 0) acao() else mv.addOnFirstLayoutListener { _, _, _, _, _ -> acao() }
    }

    // Rua escolhida pelo nome: mostra ela inteira
    val rua = d.montagem.ruaEscolhida
    val chaveRua = if (rua != null) "${d.montagem.nome}:${rua.size}" else ""
    if (rua != null && chaveRua != estado.ultimaRua) {
        val pts = rua.flatten()
        if (pts.size >= 2) {
            val box = BoundingBox.fromGeoPoints(pts.map { gp(it) })
            val zoom: () -> Unit = { mv.zoomToBoundingBox(box.increaseByScale(1.3f), true) }
            if (mv.width > 0 && mv.height > 0) zoom() else mv.addOnFirstLayoutListener { _, _, _, _, _ -> zoom() }
        }
    }
    estado.ultimaRua = chaveRua

}

/* ---------- Ícones desenhados no próprio app ---------- */

private val cacheIcones = HashMap<String, BitmapDrawable>()

private fun icone(ctx: Context, texto: String, cor: Int, raioDp: Int): BitmapDrawable =
    cacheIcones.getOrPut("$texto|$cor|$raioDp") {
        val dens = ctx.resources.displayMetrics.density
        val r = raioDp * dens
        val tam = (r * 2 + 6 * dens).toInt()
        val bmp = Bitmap.createBitmap(tam, tam, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0x55000000
        c.drawCircle(tam / 2f, tam / 2f + 1.5f * dens, r + 1.5f * dens, p)
        p.color = 0xFFFFFFFF.toInt()
        c.drawCircle(tam / 2f, tam / 2f, r + 1.5f * dens, p)
        p.color = cor
        c.drawCircle(tam / 2f, tam / 2f, r, p)
        p.color = 0xFFFFFFFF.toInt()
        p.textAlign = Paint.Align.CENTER
        p.isFakeBoldText = true
        p.textSize = r * (if (texto.length > 2) 0.8f else 1.0f)
        val y = tam / 2f - (p.descent() + p.ascent()) / 2
        c.drawText(texto, tam / 2f, y, p)
        BitmapDrawable(ctx.resources, bmp)
    }

private fun seta(ctx: Context, grausBrutos: Float): BitmapDrawable {
    val graus = ((grausBrutos % 360f) + 360f) % 360f
    val chave = "seta|${(graus / 5).toInt()}"
    return cacheIcones.getOrPut(chave) {
        val dens = ctx.resources.displayMetrics.density
        val tam = (24 * dens).toInt()
        val bmp = Bitmap.createBitmap(tam, tam, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.rotate(((graus / 5).toInt() * 5).toFloat(), tam / 2f, tam / 2f)
        val path = Path().apply {
            moveTo(tam / 2f, 2 * dens)
            lineTo(tam - 4 * dens, tam - 3 * dens)
            lineTo(tam / 2f, tam - 9 * dens)
            lineTo(4 * dens, tam - 3 * dens)
            close()
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f * dens
        p.strokeJoin = Paint.Join.ROUND
        p.color = COR_ATUAL_BORDA
        c.drawPath(path, p)
        p.style = Paint.Style.FILL
        p.color = 0xFFFFFFFF.toInt()
        c.drawPath(path, p)
        BitmapDrawable(ctx.resources, bmp)
    }
}

private fun voce(ctx: Context, rumoTela: Float?): BitmapDrawable {
    val bucket = rumoTela?.let { (((it % 360f) + 360f) % 360f / 5).toInt() }
    return cacheIcones.getOrPut("voce|$bucket") {
        val dens = ctx.resources.displayMetrics.density
        val tam = (64 * dens).toInt()
        val meio = tam / 2f
        val bmp = Bitmap.createBitmap(tam, tam, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (bucket != null) {
            // Farol: para onde a pessoa está virada
            c.save()
            c.rotate(bucket * 5f, meio, meio)
            val farol = Path().apply {
                moveTo(meio, meio)
                lineTo(meio - 15 * dens, 3 * dens)
                quadTo(meio, -3 * dens, meio + 15 * dens, 3 * dens)
                close()
            }
            p.shader = android.graphics.RadialGradient(meio, meio, meio, 0xAA2563EB.toInt(), 0x102563EB, android.graphics.Shader.TileMode.CLAMP)
            c.drawPath(farol, p)
            p.shader = null
            c.restore()
        }
        p.color = 0x55000000
        c.drawCircle(meio, meio + 1.5f * dens, 12 * dens, p)
        p.color = 0xFFFFFFFF.toInt()
        c.drawCircle(meio, meio, 12 * dens, p)
        p.color = 0xFF2563EB.toInt()
        c.drawCircle(meio, meio, 8.5f * dens, p)
        BitmapDrawable(ctx.resources, bmp)
    }
}
