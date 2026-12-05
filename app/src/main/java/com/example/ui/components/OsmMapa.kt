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
    val enquadrar: Int
)

private fun gp(p: Ponto) = GeoPoint(p.lat, p.lon)

private class EstadoMapa {
    var ultimoEnquadramento: String = ""
    var ultimaSeguida: PontoGps? = null
    var ultimaRua: String = ""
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
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 5.0
            maxZoomLevel = 20.0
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
    mv.overlays.clear()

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
    // Trechos do setor
    d.trechos.forEach { t ->
        val pts = t.pontos()
        val feito = t.ladosPendentes() == 0
        val parcial = !feito && t.ladosFeitos != 0
        mv.overlays.add(linha(pts, 0xFFFFFFFF.toInt(), 9f))
        val cor = when {
            feito -> 0xFF10B981.toInt()
            emRota -> 0xFF64748B.toInt()
            else -> 0xFF1E3A8A.toInt()
        }
        mv.overlays.add(linha(pts, cor, 5f, parcial))
        val n = d.ordem[t.id]
        if (n != null && !emRota) {
            mv.overlays.add(marcador(Geo.pontoNoAvanco(pts, Geo.comprimento(pts) / 2), icone(ctx, n.toString(), if (feito) 0xFF10B981.toInt() else 0xFF1E3A8A.toInt(), 13)))
        }
    }

    // Lado que está sendo varrido agora, com setas mostrando o sentido
    d.destaque?.let { pts ->
        mv.overlays.add(linha(pts, 0xFFFFFFFF.toInt(), 13f))
        mv.overlays.add(linha(pts, 0xFFF59E0B.toInt(), 9f))
        val total = Geo.comprimento(pts)
        listOf(0.2, 0.5, 0.8).forEach { f ->
            val p = Geo.pontoNoAvanco(pts, total * f)
            mv.overlays.add(marcador(p, seta(ctx, Geo.rumoNoAvanco(pts, total * f).toFloat())))
        }
    }
    // Caminho até o começo do próximo lado / até o carrinho
    d.guia?.let { mv.overlays.add(linha(it, 0xFF2563EB.toInt(), 4f, tracejada = true)) }

    // Montagem de trecho
    if (d.modo == ModoMapa.MONTAR) {
        d.montagem.ruaEscolhida?.forEach { w -> mv.overlays.add(linha(w, 0x9938BDF8.toInt(), 14f)) }
        d.montagem.caminho?.let { mv.overlays.add(linha(it, 0xFFF59E0B.toInt(), 8f)) }
        d.montagem.a?.let { mv.overlays.add(marcador(it, icone(ctx, "1", 0xFF16A34A.toInt(), 15))) }
        d.montagem.b?.let { mv.overlays.add(marcador(it, icone(ctx, "2", 0xFFDC2626.toInt(), 15))) }
    }

    // Carrinho
    d.carrinho?.let { mv.overlays.add(marcador(it, icone(ctx, "C", 0xFFEA580C.toInt(), 17))) }
    if (d.devolucao != null && d.carrinho != null && Geo.dist(d.devolucao, d.carrinho) > 5) {
        mv.overlays.add(marcador(d.devolucao, icone(ctx, "E", 0xFF7C3AED.toInt(), 17)))
    }

    // Você
    d.posicao?.let { mv.overlays.add(marcador(Ponto(it.lat, it.lon), voce(ctx))) }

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

    // Seguir a pessoa durante a varrição
    val pos = d.posicao
    if (d.seguir && pos != null && pos != estado.ultimaSeguida) {
        estado.ultimaSeguida = pos
        if (mv.zoomLevelDouble < 17.0) mv.controller.setZoom(18.0)
        mv.controller.animateTo(GeoPoint(pos.lat, pos.lon))
    }

    mv.invalidate()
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

private fun seta(ctx: Context, graus: Float): BitmapDrawable {
    val chave = "seta|${(graus / 5).toInt()}"
    return cacheIcones.getOrPut(chave) {
        val dens = ctx.resources.displayMetrics.density
        val tam = (28 * dens).toInt()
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
        p.style = Paint.Style.FILL
        p.color = 0xFFB45309.toInt()
        c.drawPath(path, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2 * dens
        p.color = 0xFFFFFFFF.toInt()
        c.drawPath(path, p)
        BitmapDrawable(ctx.resources, bmp)
    }
}

private fun voce(ctx: Context): BitmapDrawable = cacheIcones.getOrPut("voce") {
    val dens = ctx.resources.displayMetrics.density
    val tam = (30 * dens).toInt()
    val bmp = Bitmap.createBitmap(tam, tam, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = 0x552563EB
    c.drawCircle(tam / 2f, tam / 2f, tam / 2f, p)
    p.color = 0xFFFFFFFF.toInt()
    c.drawCircle(tam / 2f, tam / 2f, 9 * dens, p)
    p.color = 0xFF2563EB.toInt()
    c.drawCircle(tam / 2f, tam / 2f, 6.5f * dens, p)
    BitmapDrawable(ctx.resources, bmp)
}
