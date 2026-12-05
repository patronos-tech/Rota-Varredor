/* Rota Varredor — cálculo de rota (sem dependências, roda no celular e no Node para testes).
   Ideia: cada trecho do setor tem 1 ou 2 sarjetas ("passadas"). A rota sai do carrinho, faz
   todas as passadas e volta para entregar o carrinho, gastando o menor esforço possível:
   - anda o mínimo possível "de vazio" (sem varrer) empurrando o carrinho;
   - evita varrer e empurrar o carrinho morro acima quando dá para fazer no sentido da descida. */
(function (root) {
  'use strict';
  var R = 6371000;
  var rad = Math.PI / 180;

  // Peso das subidas no esforço. Com carrinho de 9-10 kg + vassouras e pá,
  // 5% de subida conta como ~30-40% a mais de caminhada.
  var K_VARRER = 6;   // subida enquanto varre
  var K_ANDAR = 8;    // subida andando de vazio com o carrinho
  var DESVIO = 1.3;   // ruas não são linha reta: fator sobre a distância em linha reta

  function dist(a, b) {
    var dLat = (b[0] - a[0]) * rad, dLon = (b[1] - a[1]) * rad;
    var h = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
      Math.cos(a[0] * rad) * Math.cos(b[0] * rad) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
    return 2 * R * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
  }

  function comprimento(pts) {
    var s = 0;
    for (var i = 1; i < pts.length; i++) s += dist(pts[i - 1], pts[i]);
    return s;
  }

  // Projeta um ponto numa linha: distância até a linha e quanto já andou ao longo dela.
  function projetar(p, pts) {
    var melhor = { d: Infinity, ao: 0 }, acum = 0;
    var cosLat = Math.cos(p[0] * rad);
    for (var i = 1; i < pts.length; i++) {
      var a = pts[i - 1], b = pts[i];
      var ax = (a[1] - p[1]) * cosLat, ay = a[0] - p[0];
      var bx = (b[1] - p[1]) * cosLat, by = b[0] - p[0];
      var dx = bx - ax, dy = by - ay, L2 = dx * dx + dy * dy;
      var t = L2 ? -(ax * dx + ay * dy) / L2 : 0;
      t = Math.max(0, Math.min(1, t));
      var q = [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t];
      var d = dist(p, q), seg = dist(a, b);
      if (d < melhor.d) melhor = { d: d, ao: acum + seg * t, ponto: q };
      acum += seg;
    }
    melhor.total = acum;
    return melhor;
  }

  function subida(e0, e1) {
    if (e0 == null || e1 == null) return 0;
    return Math.max(0, e1 - e0);
  }

  // Esforço para varrer uma passada (dir 0 = sentido do desenho, 1 = contrário).
  function custoVarrer(t, dir) {
    var L = t.len || comprimento(t.pts);
    var e = t.ele || [null, null];
    var s = dir ? subida(e[1], e[0]) : subida(e[0], e[1]);
    return L * (1 + K_VARRER * (L > 0 ? s / L : 0));
  }

  // Esforço para andar de vazio de A até B (com altitude opcional).
  function custoAndar(a, ea, b, eb) {
    var d = dist(a, b) * DESVIO;
    if (d < 1) return d;
    return d * (1 + K_ANDAR * subida(ea, eb) / d);
  }

  function pontas(t, dir) {
    var p = t.pts, e = t.ele || [null, null];
    return dir ? { ini: p[p.length - 1], fim: p[0], eIni: e[1], eFim: e[0] }
               : { ini: p[0], fim: p[p.length - 1], eIni: e[0], eFim: e[1] };
  }

  // Lista de passadas que ainda faltam.
  function passadas(trechos) {
    var out = [];
    trechos.forEach(function (t) {
      if (!t.pts || t.pts.length < 2) return;
      t.len = comprimento(t.pts);
      var n = t.lados || 2;
      for (var s = 0; s < n; s++) {
        if (t.feito && t.feito[s]) continue;
        out.push({ t: t, s: s, dir: 0 });
      }
    });
    return out;
  }

  function custoTotal(seq, origem, destino) {
    var c = 0, pos = origem.p, ele = origem.e;
    for (var i = 0; i < seq.length; i++) {
      var k = pontas(seq[i].t, seq[i].dir);
      c += custoAndar(pos, ele, k.ini, k.eIni) + custoVarrer(seq[i].t, seq[i].dir);
      pos = k.fim; ele = k.eFim;
    }
    if (destino) c += custoAndar(pos, ele, destino.p, destino.e);
    return c;
  }

  /* origem/destino: {p:[lat,lng], e: altitude|null}
     Devolve a sequência de passadas {t, s, dir} na melhor ordem encontrada. */
  function otimizar(trechos, origem, destino) {
    var lista = passadas(trechos);
    if (!lista.length) return [];

    // 1) Vizinho mais próximo por esforço (não só por distância).
    var seq = [], pos = origem.p, ele = origem.e;
    while (lista.length) {
      var best = -1, bestDir = 0, bestC = Infinity;
      for (var i = 0; i < lista.length; i++) {
        for (var d = 0; d < 2; d++) {
          var k = pontas(lista[i].t, d);
          var c = custoAndar(pos, ele, k.ini, k.eIni) + custoVarrer(lista[i].t, d);
          if (c < bestC) { bestC = c; best = i; bestDir = d; }
        }
      }
      var it = lista.splice(best, 1)[0];
      it.dir = bestDir;
      seq.push(it);
      var kk = pontas(it.t, it.dir);
      pos = kk.fim; ele = kk.eFim;
    }

    // 2) Melhorias locais: virar sentido, inverter blocos (2-opt) e mover passadas (or-opt).
    var atual = custoTotal(seq, origem, destino);
    var n = seq.length, voltas = 0, melhorou = true;
    function tentar(nova) {
      var c = custoTotal(nova, origem, destino);
      if (c < atual - 0.5) { seq = nova; atual = c; melhorou = true; return true; }
      return false;
    }
    while (melhorou && voltas++ < 60) {
      melhorou = false;
      for (var a = 0; a < n; a++) {
        var v = seq.slice();
        v[a] = { t: v[a].t, s: v[a].s, dir: 1 - v[a].dir };
        tentar(v);
      }
      for (var i2 = 0; i2 < n - 1; i2++) {
        for (var j = i2 + 1; j < n; j++) {
          var meio = seq.slice(i2, j + 1).reverse().map(function (x) {
            return { t: x.t, s: x.s, dir: 1 - x.dir };
          });
          tentar(seq.slice(0, i2).concat(meio, seq.slice(j + 1)));
        }
      }
      for (var f = 0; f < n; f++) {
        for (var g = 0; g < n; g++) {
          if (g === f || g === f + 1) continue;
          var w = seq.slice(), x = w.splice(f, 1)[0];
          w.splice(g > f ? g - 1 : g, 0, x);
          tentar(w);
        }
      }
    }
    return seq;
  }

  function resumo(seq, origem, destino) {
    var varrer = 0, vazio = 0, pos = origem.p;
    seq.forEach(function (x) {
      var k = pontas(x.t, x.dir);
      vazio += dist(pos, k.ini) * DESVIO;
      varrer += x.t.len || comprimento(x.t.pts);
      pos = k.fim;
    });
    if (destino) vazio += dist(pos, destino.p) * DESVIO;
    // Varrição manual de sarjeta ~1,1 km/h; andando com carrinho ~3,5 km/h.
    var min = varrer / 1100 * 60 + vazio / 3500 * 60;
    return { varrer: varrer, vazio: vazio, minutos: Math.round(min), passadas: seq.length };
  }

  // Lado da sarjeta para quem anda no sentido da passada.
  function ladoDaMao(s, dir) {
    return (s === 0) === (dir === 0) ? 'direita' : 'esquerda';
  }

  function rumo(a, b) {
    var y = Math.sin((b[1] - a[1]) * rad) * Math.cos(b[0] * rad);
    var x = Math.cos(a[0] * rad) * Math.sin(b[0] * rad) -
      Math.sin(a[0] * rad) * Math.cos(b[0] * rad) * Math.cos((b[1] - a[1]) * rad);
    return (Math.atan2(y, x) / rad + 360) % 360;
  }

  // Menor caminho num grafo de ruas (ways do OpenStreetMap com o mesmo nome).
  function caminhoNasRuas(ways, A, B) {
    var nos = {}, key = function (p) { return p[0].toFixed(7) + ',' + p[1].toFixed(7); };
    ways.forEach(function (w) {
      for (var i = 0; i < w.length; i++) {
        var k = key(w[i]);
        if (!nos[k]) nos[k] = { p: w[i], viz: [] };
        if (i) {
          var k0 = key(w[i - 1]), d = dist(w[i - 1], w[i]);
          nos[k].viz.push([k0, d]); nos[k0].viz.push([k, d]);
        }
      }
    });
    var ks = Object.keys(nos);
    if (!ks.length) return null;
    function maisPerto(p) {
      var b = null, bd = Infinity;
      ks.forEach(function (k) { var d = dist(p, nos[k].p); if (d < bd) { bd = d; b = k; } });
      return { k: b, d: bd };
    }
    var s = maisPerto(A), t = maisPerto(B);
    if (s.d > 60 || t.d > 60) return null;
    var D = {}, prev = {}, feito = {};
    D[s.k] = 0;
    for (;;) {
      var u = null, ud = Infinity;
      for (var k in D) if (!feito[k] && D[k] < ud) { ud = D[k]; u = k; }
      if (u === null) break;
      if (u === t.k) break;
      feito[u] = true;
      nos[u].viz.forEach(function (e) {
        var nd = ud + e[1];
        if (D[e[0]] === undefined || nd < D[e[0]]) { D[e[0]] = nd; prev[e[0]] = u; }
      });
    }
    if (D[t.k] === undefined) return null;
    var cam = [], c = t.k;
    while (c) { cam.unshift(nos[c].p); c = prev[c]; }
    return cam.length >= 2 ? cam : null;
  }

  var api = {
    dist: dist, comprimento: comprimento, projetar: projetar, otimizar: otimizar,
    custoTotal: custoTotal, resumo: resumo, pontas: pontas, ladoDaMao: ladoDaMao,
    rumo: rumo, caminhoNasRuas: caminhoNasRuas, passadas: passadas
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else root.Rota = api;
})(this);
