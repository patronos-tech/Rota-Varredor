package com.example.service

import com.example.model.Ponto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Busca dados do mapa na internet (tudo gratuito, sem chave):
 *  - nome e desenho das ruas (OpenStreetMap / Overpass)
 *  - altitude dos pontos (Open-Meteo), para saber onde é subida
 *  - endereço → coordenada (Nominatim)
 */
object OsmService {
    private const val UA = "RotaVarredor/2.0 (github.com/patronos-tech/Rota-Varredor)"
    private val OVERPASS = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter"
    )

    private fun abrir(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 90000
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Accept-Language", "pt-BR")
        }

    private fun get(url: String): String {
        val c = abrir(url)
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun post(url: String, corpo: String): String {
        val c = abrir(url)
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(corpo.toByteArray(Charsets.UTF_8)) }
            if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private suspend fun overpass(q: String): JSONObject = withContext(Dispatchers.IO) {
        var erro: Exception? = null
        for (u in OVERPASS) {
            try {
                return@withContext JSONObject(post(u, "data=" + URLEncoder.encode(q, "UTF-8")))
            } catch (e: Exception) {
                erro = e
            }
        }
        throw erro ?: IllegalStateException("sem internet")
    }

    private fun geometria(w: JSONObject): List<Ponto> {
        val g = w.optJSONArray("geometry") ?: return emptyList()
        return (0 until g.length()).map { i ->
            val n = g.getJSONObject(i)
            Ponto(n.getDouble("lat"), n.getDouble("lon"))
        }
    }

    /** Nome da rua mais perto do toque. */
    suspend fun ruaMaisPerto(p: Ponto): String? {
        val j = overpass("[out:json][timeout:20];way(around:35,${p.lat},${p.lon})[highway][name];out tags geom;")
        val els = j.optJSONArray("elements") ?: return null
        var melhor: String? = null
        var bd = Double.MAX_VALUE
        for (i in 0 until els.length()) {
            val w = els.getJSONObject(i)
            val g = geometria(w)
            if (g.size < 2) continue
            val d = Geo.projetar(p, g).distancia
            val nome = w.optJSONObject("tags")?.optString("name").orEmpty()
            if (nome.isNotBlank() && d < bd) { bd = d; melhor = nome }
        }
        return melhor
    }

    /** Desenho da rua entre dois toques, seguindo as curvas. */
    suspend fun tracar(a: Ponto, b: Ponto, nome: String): List<Ponto>? {
        val raio = (Geo.dist(a, b) + 400).toInt()
        val nomeEsc = nome.replace("\\", "\\\\").replace("\"", "\\\"")
        val j = overpass("[out:json][timeout:25];way(around:$raio,${a.lat},${a.lon})[highway][\"name\"=\"$nomeEsc\"];out geom;")
        val els = j.optJSONArray("elements") ?: return null
        val ways = (0 until els.length()).map { geometria(els.getJSONObject(it)) }.filter { it.size > 1 }
        return RouteEngine.caminhoNasRuas(ways, a, b)
    }

    /** Todas as ruas com nome num raio do ponto (para procurar pelo nome digitado). */
    suspend fun ruasDaRegiao(centro: Ponto, raio: Int = 1600): List<com.example.model.RuaOsm> {
        val j = overpass("[out:json][timeout:90];way(around:$raio,${centro.lat},${centro.lon})[highway][name];out tags geom;")
        val els = j.optJSONArray("elements") ?: return emptyList()
        val grupos = LinkedHashMap<String, MutableList<List<Ponto>>>()
        for (i in 0 until els.length()) {
            val w = els.getJSONObject(i)
            val nome = w.optJSONObject("tags")?.optString("name").orEmpty().trim()
            val g = geometria(w)
            if (nome.isBlank() || g.size < 2) continue
            grupos.getOrPut(nome) { mutableListOf() }.add(g)
        }
        return grupos.map { (nome, ways) -> com.example.model.RuaOsm(nome, ways, RouteEngine.normalizar(nome)) }
            .sortedBy { it.busca }
    }

    /** Ruas de carro (com e sem nome) num raio do ponto, com o tipo: usadas para ler a folha pela foto. */
    suspend fun viasDaRegiao(centro: Ponto, raio: Int = 2500): List<LeitorDeFolha.Via> {
        val tipos = LeitorDeFolha.CARROS.joinToString("|")
        val j = overpass("[out:json][timeout:120];way(around:$raio,${centro.lat},${centro.lon})[highway~\"^($tipos)$\"];out tags geom;")
        val els = j.optJSONArray("elements") ?: return emptyList()
        val vias = ArrayList<LeitorDeFolha.Via>()
        for (i in 0 until els.length()) {
            val w = els.getJSONObject(i)
            val tags = w.optJSONObject("tags")
            val g = geometria(w)
            if (g.size < 2) continue
            vias.add(LeitorDeFolha.Via(tags?.optString("name")?.trim()?.ifBlank { null }, tags?.optString("highway").orEmpty(), g))
        }
        return vias
    }

    /** Altitude em metros de cada ponto (para achar as subidas). */
    suspend fun altitudes(pts: List<Ponto>): List<Double>? = withContext(Dispatchers.IO) {
        if (pts.isEmpty()) return@withContext null
        try {
            val lat = pts.joinToString(",") { "%.6f".format(java.util.Locale.US, it.lat) }
            val lon = pts.joinToString(",") { "%.6f".format(java.util.Locale.US, it.lon) }
            val j = JSONObject(get("https://api.open-meteo.com/v1/elevation?latitude=$lat&longitude=$lon"))
            val arr = j.optJSONArray("elevation") ?: return@withContext null
            if (arr.length() != pts.size) null else (0 until arr.length()).map { arr.getDouble(it) }
        } catch (e: Exception) {
            null
        }
    }

    /** Endereço → coordenada. */
    suspend fun geocodificar(endereco: String): Ponto? = withContext(Dispatchers.IO) {
        if (endereco.isBlank()) return@withContext null
        try {
            val q = URLEncoder.encode(endereco, "UTF-8")
            val arr = JSONArray(get("https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=br&q=$q"))
            if (arr.length() == 0) null else {
                val o = arr.getJSONObject(0)
                Ponto(o.getString("lat").toDouble(), o.getString("lon").toDouble())
            }
        } catch (e: Exception) {
            null
        }
    }
}
