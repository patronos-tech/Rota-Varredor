/* Rota Varredor — app (PWA). Dados ficam no próprio celular (localStorage). */
{
'use strict';
const $ = (s, el = document) => el.querySelector(s);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const DIAS = ['Dom','Seg','Ter','Qua','Qui','Sex','Sáb'];
const DIAS_PAPEL = ['Dom','2ª','3ª','4ª','5ª','6ª','Sáb'];
const KEY = 'rotaVarredor.v2';
const km = m => m >= 1000 ? (m/1000).toFixed(1).replace('.', ',') + ' km' : Math.round(m) + ' m';
const horas = min => min >= 60 ? Math.floor(min/60) + ' h ' + String(min%60).padStart(2,'0') : min + ' min';
const hojeStr = () => { const d = new Date(); return d.getFullYear()+'-'+String(d.getMonth()+1).padStart(2,'0')+'-'+String(d.getDate()).padStart(2,'0'); };
const uid = () => Math.random().toString(36).slice(2, 9);

/* ---------- Setores que vieram das folhas da Prefeitura ---------- */
const SEMENTE = [
  { id:'IQ20304VJ0091', cod:'IQ20304VJ0091', sub:'Itaquera', lote:'5', dias:[3,6], periodo:'Vespertino',
    validade:'01/12/2026 a 30/11/2027',
    carrinho:{ endereco:'Rua Tucuxi, Itaquera, São Paulo - SP', p:[-23.5425,-46.4720], e:null, conf:false },
    devolucao:null, trechos:[], imgs:['img/mapa-0091.jpg','img/ficha-0091.jpg'] },
  { id:'IQ20302VJ0033', cod:'IQ20302VJ0033', sub:'Itaquera', lote:'5', dias:[1,4], periodo:'Vespertino',
    validade:'01/12/2026 a 30/11/2027',
    carrinho:{ endereco:'Rua Charles Manguin, 1, Jardim Marília, São Paulo - SP, 03579-150', p:[-23.5605,-46.4905], e:null, conf:false, nome:'Ecoponto Cidade Líder' },
    devolucao:null, trechos:[], imgs:['img/mapa-0033.jpg','img/ficha-0033.jpg'] }
];

let S;
function carregar() {
  try { S = JSON.parse(localStorage.getItem(KEY)); } catch (e) { S = null; }
  if (!S || !Array.isArray(S.setores)) S = { setores: JSON.parse(JSON.stringify(SEMENTE)), atual: SEMENTE[0].id, hist: [], pref: { auto: true, vibrar: true }, exec: null };
  S.pref = Object.assign({ auto: true, vibrar: true }, S.pref || {});
  S.hist = S.hist || [];
  // Abre direto no setor do dia, se houver
  const d = new Date().getDay();
  const doDia = S.setores.find(s => s.dias.includes(d));
  if (!S.exec && doDia) S.atual = doDia.id;
}
function salvar() { try { localStorage.setItem(KEY, JSON.stringify(S)); } catch (e) { toast('Memória do celular cheia — exporte e apague fotos.'); } }
const setor = () => S.setores.find(s => s.id === S.atual) || S.setores[0];
const devol = st => st.devolucao || st.carrinho;
const trechoPorId = (st, id) => st.trechos.find(t => t.id === id);

/* ---------- Interface geral ---------- */
let toastT;
function toast(msg, ms = 2600) {
  const t = $('#toast'); t.textContent = msg; t.hidden = false;
  clearTimeout(toastT); toastT = setTimeout(() => t.hidden = true, ms);
}
function vibrar(p) { if (S.pref.vibrar && navigator.vibrate) try { navigator.vibrate(p); } catch (e) {} }
function dialogo(html, ligar) {
  const d = $('#dlg'); $('#dlgBox').innerHTML = html; d.hidden = false;
  const fechar = () => { d.hidden = true; $('#dlgBox').innerHTML = ''; };
  d.onclick = e => { if (e.target === d) fechar(); };
  $('#dlgBox').querySelectorAll('[data-fechar]').forEach(b => b.onclick = fechar);
  if (ligar) ligar($('#dlgBox'), fechar);
}

let viewAtual = 'hoje';
function irPara(v) {
  viewAtual = v;
  document.querySelectorAll('.view').forEach(el => el.classList.toggle('ativo', el.id === 'v-' + v));
  document.querySelectorAll('.abas button').forEach(b => b.classList.toggle('ativo', b.dataset.v === v));
  if (v === 'mapa') { iniciarMapa(); ligarGps(); setTimeout(() => { mapa && mapa.invalidateSize(); desenhar(); }, 30); }
  if (v === 'hoje') renderHoje();
  if (v === 'trechos') renderTrechos();
  if (v === 'papel') renderPapel();
  if (v === 'mais') renderMais();
}
document.querySelectorAll('.abas button').forEach(b => b.onclick = () => irPara(b.dataset.v));
$('#btnSetor').onclick = escolherSetor;
$('#btnIrMontar').onclick = () => { modo = 'montar'; mont = {}; irPara('mapa'); };

function topo() { $('#btnSetor').textContent = setor().cod + ' ▾'; }

function escolherSetor() {
  if (S.exec) return toast('Encerre a varrição antes de trocar de setor.');
  dialogo(`<h3>Escolher setor</h3>${S.setores.map(s => `<button class="btn grande ${s.id===S.atual?'esc':''}" data-id="${esc(s.id)}">${esc(s.cod)} · ${s.dias.map(d=>DIAS[d]).join(' e ')}</button>`).join('')}
    <button class="btn grande" data-novo>+ Novo setor</button><button class="btn grande" data-fechar>Fechar</button>`, (box, fechar) => {
    box.querySelectorAll('[data-id]').forEach(b => b.onclick = () => { S.atual = b.dataset.id; plano = null; salvar(); fechar(); topo(); irPara(viewAtual); centralizar(); });
    box.querySelector('[data-novo]').onclick = () => { fechar(); novoSetor(); };
  });
}

function novoSetor() {
  dialogo(`<h3>Novo setor</h3>
    <label class="campo"><span>Código do setor (está na folha)</span><input id="nCod" placeholder="IQ20300VJ0000" autocapitalize="characters"></label>
    <label class="campo"><span>Endereço onde pega o carrinho</span><input id="nEnd" placeholder="Rua, número, bairro"></label>
    <div class="campo"><span>Dias</span><div class="lista-dias">${DIAS.map((d,i)=>`<label><input type="checkbox" value="${i}">${d}</label>`).join('')}</div></div>
    <label class="campo"><span>Período</span><select id="nPer"><option>Matutino</option><option selected>Vespertino</option><option>Noturno</option></select></label>
    <div class="linha-btns"><button class="btn" data-fechar>Cancelar</button><button class="btn pri" id="nOk">Criar</button></div>`, (box, fechar) => {
    $('#nOk', box).onclick = () => {
      const cod = $('#nCod', box).value.trim().toUpperCase(); if (!cod) return toast('Digite o código do setor.');
      if (S.setores.some(s => s.id === cod)) return toast('Esse setor já existe.');
      const base = setor().carrinho.p;
      S.setores.push({ id: cod, cod, sub: 'Itaquera', lote: '', dias: [...box.querySelectorAll('.lista-dias input:checked')].map(i => +i.value),
        periodo: $('#nPer', box).value, validade: '', carrinho: { endereco: $('#nEnd', box).value.trim(), p: base.slice(), e: null, conf: false }, devolucao: null, trechos: [], imgs: [] });
      S.atual = cod; plano = null; salvar(); fechar(); topo(); geocodificar(setor(), true); irPara('mais');
    };
  });
}

/* ---------- HOJE ---------- */
let instalarEvt = null;
addEventListener('beforeinstallprompt', e => { e.preventDefault(); instalarEvt = e; if (viewAtual === 'hoje') renderHoje(); });

function estatSetor(st) {
  const ps = Rota.passadas(st.trechos.map(t => Object.assign({}, t, { feito: null })));
  const tot = ps.length, feitas = st.trechos.reduce((a, t) => a + (t.feito || []).filter(Boolean).length, 0);
  const metros = st.trechos.reduce((a, t) => a + Rota.comprimento(t.pts) * (t.lados || 2), 0);
  return { tot, feitas, metros, min: Math.round(metros / 1100 * 60) };
}

function renderHoje() {
  topo();
  const d = new Date().getDay();
  const standalone = matchMedia('(display-mode: standalone)').matches || navigator.standalone;
  let h = `<div class="pad"><h2>${new Date().toLocaleDateString('pt-BR', { weekday: 'long', day: 'numeric', month: 'long' })}</h2>`;
  const doDia = S.setores.filter(s => s.dias.includes(d));
  h += `<p class="sub">${doDia.length ? 'Hoje tem varrição em ' + doDia.map(s => esc(s.cod)).join(' e ') + '.' : 'Hoje não tem setor marcado. Bom descanso!'}</p>`;
  if (S.exec) {
    const st = setor();
    h += `<div class="card"><h3>Varrição em andamento</h3><p class="sub">${esc(st.cod)} · passada ${S.exec.i + 1} de ${S.exec.plano.length}</p><button class="btn grande pri" data-mapa>Voltar para a rota</button></div>`;
  }
  S.setores.slice().sort((a, b) => b.dias.includes(d) - a.dias.includes(d)).forEach(st => {
    const e = estatSetor(st), ehHoje = st.dias.includes(d);
    h += `<div class="card setor-card">
      <div class="cod">${esc(st.cod)}</div>
      <div>${ehHoje ? `<span class="tag hoje">Hoje · ${esc(st.periodo)}</span>` : `<span class="tag folga">Hoje não</span>`}
        <span class="tag">${st.dias.map(x => DIAS_PAPEL[x]).join(' e ')}</span><span class="tag">${esc(st.periodo)}</span></div>
      <p class="sub" style="margin:10px 0 0">Carrinho: ${esc(st.carrinho.nome || st.carrinho.endereco || 'ponto marcado no mapa')}${st.carrinho.conf ? '' : ' <b style="color:var(--laranja-esc)">(confirme o ponto)</b>'}</p>
      ${e.tot ? `<div class="num-linha"><div class="num"><b>${st.trechos.length}</b><span>trechos</span></div><div class="num"><b>${km(e.metros)}</b><span>de sarjeta</span></div><div class="num"><b>~${horas(e.min)}</b><span>varrendo</span></div></div>
        <div class="barra"><i style="width:${Math.round(e.feitas / e.tot * 100)}%"></i></div><div class="prog-txt"><span>${e.feitas} de ${e.tot} lados feitos</span></div>`
        : `<div class="aviso">Falta marcar as ruas deste setor. Abra o mapa, toque em <b>Montar trechos</b> e marque as ruas azuis da folha. Leva uns 10 minutos e só precisa fazer uma vez (depois dá para mandar para os colegas).</div>`}
      <div class="linha-btns" style="margin-top:12px"><button class="btn pri" data-abrir="${esc(st.id)}">${e.tot ? 'Ver rota' : 'Montar trechos'}</button><button class="btn" data-papel="${esc(st.id)}">Mapa de papel</button></div>
    </div>`;
  });
  if (!standalone) h += `<div class="card"><h3>Instalar no celular</h3><p class="sub">Para abrir como aplicativo, sem barra do navegador e funcionando com pouca internet.</p>
    ${instalarEvt ? '<button class="btn grande esc" data-instalar>Instalar aplicativo</button>' : '<p style="margin:0">No Chrome: toque nos <b>⋮</b> (três pontinhos) e em <b>Instalar app</b> ou <b>Adicionar à tela inicial</b>.</p>'}</div>`;
  h += '</div>';
  $('#hojeCards').innerHTML = h;
  $('#hojeCards').querySelectorAll('[data-abrir]').forEach(b => b.onclick = () => {
    if (S.exec && b.dataset.abrir !== S.atual) return toast('Encerre a varrição atual primeiro.');
    S.atual = b.dataset.abrir; plano = null; salvar();
    if (!setor().trechos.length) { modo = 'montar'; mont = {}; }
    irPara('mapa'); centralizar();
  });
  $('#hojeCards').querySelectorAll('[data-papel]').forEach(b => b.onclick = () => { if (!S.exec) S.atual = b.dataset.papel; salvar(); irPara('papel'); });
  const m = $('#hojeCards [data-mapa]'); if (m) m.onclick = () => irPara('mapa');
  const ins = $('#hojeCards [data-instalar]'); if (ins) ins.onclick = async () => { instalarEvt.prompt(); await instalarEvt.userChoice; instalarEvt = null; renderHoje(); };
}

/* ---------- MAPA ---------- */
let mapa = null, camadas = null, marcVoce = null, circPrec = null, modo = 'ver', mont = {}, plano = null, seguir = true;
function iniciarMapa() {
  if (mapa) return;
  if (!window.L) { $('#mapa').innerHTML = '<div class="vazio">O mapa precisa de internet na primeira vez. Conecte e abra de novo.</div>'; return; }
  mapa = L.map('mapa', { zoomControl: false, attributionControl: true }).setView(setor().carrinho.p, 16);
  L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: '© OpenStreetMap' }).addTo(mapa);
  L.control.zoom({ position: 'bottomright' }).addTo(mapa);
  camadas = L.layerGroup().addTo(mapa);
  mapa.on('click', cliqueMapa);
  mapa.on('dragstart', () => { if (S.exec) seguir = false; });
}
function centralizar() {
  if (!mapa) return;
  const st = setor(), pts = st.trechos.flatMap(t => t.pts).concat([st.carrinho.p]);
  if (pts.length > 1) mapa.fitBounds(L.latLngBounds(pts), { padding: [40, 40], maxZoom: 17 });
  else mapa.setView(st.carrinho.p, 17);
}
function pino(p, letra, cor, titulo) {
  return L.marker(p, { icon: L.divIcon({ className: 'pino', html: `<div style="background:${cor}"><span>${letra}</span></div>`, iconSize: [34, 34], iconAnchor: [4, 34] }), title: titulo });
}
function flecha(p, graus, cor) {
  return L.marker(p, { interactive: false, icon: L.divIcon({ className: '', iconSize: [22, 22], iconAnchor: [11, 11],
    html: `<svg class="flecha" viewBox="0 0 24 24" style="transform:rotate(${graus}deg)"><path d="M12 2 20 20 12 15 4 20z" fill="${cor}" stroke="#fff" stroke-width="1.5"/></svg>` }) });
}
function pontoMeio(pts) {
  const L0 = Rota.comprimento(pts) / 2; let a = 0;
  for (let i = 1; i < pts.length; i++) { const d = Rota.dist(pts[i - 1], pts[i]); if (a + d >= L0) { const t = (L0 - a) / d; return { p: [pts[i-1][0] + (pts[i][0] - pts[i-1][0]) * t, pts[i-1][1] + (pts[i][1] - pts[i-1][1]) * t], r: Rota.rumo(pts[i-1], pts[i]) }; } a += d; }
  return { p: pts[0], r: 0 };
}
const orientado = (t, dir) => dir ? t.pts.slice().reverse() : t.pts;

function calcularPlano() {
  const st = setor();
  const o = { p: st.carrinho.p, e: st.carrinho.e }, dv = devol(st), dd = { p: dv.p, e: dv.e };
  const seq = Rota.otimizar(st.trechos, o, dd);
  plano = { seq: seq.map(x => ({ tid: x.t.id, s: x.s, dir: x.dir })), res: Rota.resumo(seq, o, dd) };
  return plano;
}

function desenhar() {
  if (!mapa) return;
  const st = setor(); camadas.clearLayers();
  const ex = S.exec;
  if (!ex && modo === 'ver' && !plano && st.trechos.length) calcularPlano();
  const seq = ex ? ex.plano : (plano ? plano.seq : []);
  const ordem = {}; seq.forEach((x, i) => { if (!(x.tid in ordem)) ordem[x.tid] = i + 1; });
  const atual = ex && ex.i < ex.plano.length ? ex.plano[ex.i] : null;
  st.trechos.forEach(t => {
    const n = t.lados || 2, f = (t.feito || []).slice(0, n).filter(Boolean).length;
    const cor = f >= n ? '#14b8b0' : '#18213d';
    L.polyline(t.pts, { color: '#fff', weight: 11, opacity: .9 }).addTo(camadas);
    const pl = L.polyline(t.pts, { color: cor, weight: 6, opacity: atual ? .55 : .9, dashArray: f && f < n ? '10 8' : null }).addTo(camadas);
    pl.on('click', e => { L.DomEvent.stopPropagation(e); if (modo !== 'montar') editarTrecho(t.id); });
    if (!ex && ordem[t.id]) {
      const m = pontoMeio(t.pts);
      L.marker(m.p, { interactive: false, icon: L.divIcon({ className: 'num-mapa' + (f >= n ? ' f' : ''), html: ordem[t.id], iconSize: [24, 24] }) }).addTo(camadas);
    }
  });
  // Passada atual em destaque, com setas do sentido
  if (atual) {
    const t = trechoPorId(st, atual.tid);
    if (t) {
      const pts = orientado(t, atual.dir);
      L.polyline(pts, { color: '#f59e0b', weight: 10 }).addTo(camadas);
      const Ltot = Rota.comprimento(pts);
      [0.2, 0.5, 0.8].forEach(fr => { let a = 0; for (let i = 1; i < pts.length; i++) { const d = Rota.dist(pts[i-1], pts[i]); if (a + d >= Ltot * fr) { const k = (Ltot * fr - a) / d; flecha([pts[i-1][0] + (pts[i][0]-pts[i-1][0])*k, pts[i-1][1] + (pts[i][1]-pts[i-1][1])*k], Rota.rumo(pts[i-1], pts[i]), '#b45309').addTo(camadas); break; } a += d; } });
      if (ex.fase === 'indo' && gps) L.polyline([gps.p, pts[0]], { color: '#2563eb', weight: 4, dashArray: '6 8' }).addTo(camadas);
    }
  }
  if (ex && ex.fase === 'voltando' && gps) L.polyline([gps.p, devol(st).p], { color: '#2563eb', weight: 4, dashArray: '6 8' }).addTo(camadas);
  // Carrinho
  pino(st.carrinho.p, 'C', '#ea580c', 'Pega o carrinho').addTo(camadas);
  if (st.devolucao) pino(st.devolucao.p, 'D', '#7c3aed', 'Entrega o carrinho').addTo(camadas);
  // Montagem
  if (modo === 'montar') {
    if (mont.A) L.circleMarker(mont.A, { radius: 10, color: '#fff', weight: 3, fillColor: '#16a34a', fillOpacity: 1 }).addTo(camadas);
    if (mont.B) L.circleMarker(mont.B, { radius: 10, color: '#fff', weight: 3, fillColor: '#dc2626', fillOpacity: 1 }).addTo(camadas);
    if (mont.cam) L.polyline(mont.cam, { color: '#f59e0b', weight: 9 }).addTo(camadas);
  }
  if (gps && marcVoce) { marcVoce.addTo(camadas); circPrec.addTo(camadas); }
  renderBarra(); renderPainel();
}

function renderBarra() {
  const b = $('#modoBar');
  if (S.exec) { b.innerHTML = `<button class="pilula cl" id="mbSeguir">${seguir ? '◎ Seguindo você' : '◎ Centralizar em mim'}</button>`; $('#mbSeguir').onclick = () => { seguir = true; if (gps) mapa.setView(gps.p, 18); renderBarra(); }; return; }
  if (modo === 'montar') { b.innerHTML = `<span class="pilula">Montando trechos</span><button class="pilula cl" id="mbPapel">Ver folha</button>`; $('#mbPapel').onclick = verFolha; return; }
  if (modo === 'carrinho') { b.innerHTML = `<span class="pilula">Toque onde fica o carrinho</span>`; return; }
  b.innerHTML = `<button class="pilula cl" id="mbMontar">✎ Montar trechos</button><button class="pilula cl" id="mbCarr">Carrinho</button><button class="pilula cl" id="mbVer">Ver tudo</button>`;
  $('#mbMontar').onclick = () => { modo = 'montar'; mont = {}; desenhar(); };
  $('#mbCarr').onclick = editarCarrinho;
  $('#mbVer').onclick = centralizar;
}

function verFolha() {
  const st = setor(); if (!st.imgs.length) return toast('Este setor não tem foto da folha.');
  abrirZoom(st.imgs[0]);
}

function renderPainel() {
  const p = $('#painel');
  if (S.exec) return renderExec();
  if (modo === 'montar') return renderMontar();
  if (modo === 'carrinho') { p.innerHTML = `<p style="margin:4px 0 10px">Toque no mapa no lugar exato onde você <b>pega</b> o carrinho.</p><button class="btn grande" id="pCanc">Cancelar</button>`; $('#pCanc').onclick = () => { modo = 'ver'; desenhar(); }; return; }
  const st = setor();
  if (!st.trechos.length) {
    p.innerHTML = `<h3>${esc(st.cod)} ainda sem trechos</h3><p class="sub">Olhe a folha da Prefeitura e marque aqui cada rua que tem a linha azul com bolinhas.</p>
      <button class="btn grande pri" id="pMont">Montar trechos</button><button class="btn grande" id="pImp">Já tenho o arquivo de um colega</button>`;
    $('#pMont').onclick = () => { modo = 'montar'; mont = {}; desenhar(); };
    $('#pImp').onclick = () => irPara('mais');
    return;
  }
  const r = plano ? plano.res : null;
  p.innerHTML = `<h3>Rota do dia · ${esc(st.cod)}</h3>
    ${r ? `<div class="num-linha"><div class="num"><b>${km(r.varrer)}</b><span>varrendo</span></div><div class="num"><b>${km(r.vazio)}</b><span>andando sem varrer</span></div><div class="num"><b>~${horas(r.minutos)}</b><span>total</span></div></div>
    <p class="sub" style="margin:6px 0 0">Ordem pensada para empurrar menos o carrinho: sai do <b>C</b>, faz os números em ordem e volta para entregar.${st.carrinho.conf ? '' : ' <b>Confirme o ponto do carrinho</b> para a rota ficar certa.'}</p>` : ''}
    <button class="btn grande pri" id="pIni">▶ Começar varrição</button>`;
  $('#pIni').onclick = comecar;
}

/* ----- Montar trechos (toque no início e no fim de cada rua) ----- */
function renderMontar() {
  const p = $('#painel');
  let h;
  if (!mont.A) h = `<h3>Novo trecho</h3><p style="margin:0 0 8px">1. Toque no <b style="color:#16a34a">COMEÇO</b> do trecho, em cima da rua (onde começa a linha azul da folha).</p>`;
  else if (!mont.B) h = `<h3>${mont.nome ? esc(mont.nome) : 'Procurando a rua…'}</h3><p style="margin:0 0 8px">2. Agora toque no <b style="color:#dc2626">FIM</b> do trecho nesta mesma rua.</p>`;
  else if (mont.buscando) h = `<h3>Traçando pela rua…</h3><p class="sub">Um instante.</p>`;
  else h = `<label class="campo"><span>Nome da rua</span><input id="mNome" value="${esc(mont.nome || '')}" placeholder="Rua..."></label>
    <p class="sub" style="margin:0 0 8px">${km(Rota.comprimento(mont.cam))}${mont.reto ? ' · não achei a rua no mapa, ficou em linha reta' : ''}</p>
    <div class="linha-btns"><button class="btn pri" id="mS2">Salvar · 2 lados</button><button class="btn" id="mS1">1 lado só</button></div>`;
  h += `<div class="linha-btns" style="margin-top:10px"><button class="btn peq" id="mRef">Refazer</button><button class="btn peq esc" id="mFim">Concluir (${setor().trechos.length} trechos)</button></div>`;
  p.innerHTML = h;
  $('#mRef').onclick = () => { mont = {}; desenhar(); };
  $('#mFim').onclick = () => { modo = 'ver'; mont = {}; plano = null; desenhar(); centralizar(); };
  const s2 = $('#mS2'), s1 = $('#mS1');
  if (s2) s2.onclick = () => salvarTrecho(2);
  if (s1) s1.onclick = () => salvarTrecho(1);
}

function salvarTrecho(lados) {
  const st = setor();
  const t = { id: uid(), nome: ($('#mNome').value.trim() || mont.nome || 'Trecho ' + (st.trechos.length + 1)), pts: mont.cam.map(p => [+p[0].toFixed(6), +p[1].toFixed(6)]), lados, feito: [false, false], ele: null };
  st.trechos.push(t); plano = null; salvar();
  buscarAltitude(t);
  toast('Trecho salvo: ' + t.nome);
  mont = {}; desenhar();
}

async function overpass(q) {
  const urls = ['https://overpass-api.de/api/interpreter', 'https://overpass.kumi.systems/api/interpreter'];
  for (const u of urls) {
    try {
      const ctl = new AbortController(); const tm = setTimeout(() => ctl.abort(), 20000);
      const r = await fetch(u, { method: 'POST', body: 'data=' + encodeURIComponent(q), headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, signal: ctl.signal });
      clearTimeout(tm);
      if (r.ok) return await r.json();
    } catch (e) {}
  }
  throw new Error('sem internet');
}

async function ruaMaisPerto(p) {
  const j = await overpass(`[out:json][timeout:20];way(around:35,${p[0]},${p[1]})[highway][name];out tags geom;`);
  let best = null, bd = Infinity;
  (j.elements || []).forEach(w => { const g = (w.geometry || []).map(n => [n.lat, n.lon]); if (g.length < 2) return; const d = Rota.projetar(p, g).d; if (d < bd) { bd = d; best = w.tags.name; } });
  return best;
}

async function tracar(A, B, nome) {
  const r = Math.round(Rota.dist(A, B) + 400);
  const j = await overpass(`[out:json][timeout:25];way(around:${r},${A[0]},${A[1]})[highway]["name"="${nome.replace(/(["\\])/g, '\\$1')}"];out geom;`);
  const ways = (j.elements || []).map(w => (w.geometry || []).map(n => [n.lat, n.lon])).filter(g => g.length > 1);
  const cam = Rota.caminhoNasRuas(ways, A, B);
  if (!cam) return null;
  // Corta as pontas para começar/terminar onde a pessoa tocou
  const a = Rota.projetar(A, cam).ponto, b = Rota.projetar(B, cam).ponto;
  if (a) cam[0] = a; if (b) cam[cam.length - 1] = b;
  return cam;
}

async function cliqueMapa(e) {
  const p = [e.latlng.lat, e.latlng.lng];
  if (modo === 'carrinho') {
    const st = setor(); st.carrinho.p = p; st.carrinho.conf = true; st.carrinho.e = null; buscarAltitudeCarrinho(st);
    modo = 'ver'; plano = null; salvar(); toast('Ponto do carrinho salvo.'); desenhar(); return;
  }
  if (modo !== 'montar') return;
  if (!mont.A) {
    mont = { A: p }; desenhar();
    try { mont.nome = await ruaMaisPerto(p); } catch (err) { toast('Sem internet para achar o nome da rua — você pode digitar depois.'); }
    if (mont.A === p) renderPainel();
  } else if (!mont.B) {
    mont.B = p; mont.buscando = true; desenhar();
    let cam = null;
    if (mont.nome) { try { cam = await tracar(mont.A, p, mont.nome); } catch (err) {} }
    mont.buscando = false;
    mont.cam = cam || [mont.A, p]; mont.reto = !cam;
    desenhar();
  }
}

async function buscarAltitude(t) {
  try {
    const a = t.pts[0], b = t.pts[t.pts.length - 1];
    const r = await fetch(`https://api.open-meteo.com/v1/elevation?latitude=${a[0]},${b[0]}&longitude=${a[1]},${b[1]}`);
    const j = await r.json();
    if (j.elevation && j.elevation.length === 2) { t.ele = j.elevation; plano = null; salvar(); }
  } catch (e) {}
}
async function buscarAltitudeCarrinho(st) {
  try { const p = st.carrinho.p; const j = await (await fetch(`https://api.open-meteo.com/v1/elevation?latitude=${p[0]}&longitude=${p[1]}`)).json(); st.carrinho.e = j.elevation[0]; salvar(); } catch (e) {}
}
async function completarAltitudes() {
  for (const st of S.setores) {
    for (const t of st.trechos) if (!t.ele) await buscarAltitude(t);
    if (st.carrinho.e == null && st.carrinho.conf) await buscarAltitudeCarrinho(st);
  }
}

async function geocodificar(st, forcar) {
  if (st.carrinho.conf && !forcar) return;
  if (!st.carrinho.endereco || st.carrinho.geo) return;
  try {
    const q = encodeURIComponent(st.carrinho.endereco);
    const j = await (await fetch(`https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=br&q=${q}`)).json();
    if (j[0]) { st.carrinho.p = [+j[0].lat, +j[0].lon]; st.carrinho.geo = true; salvar(); if (st.id === S.atual && mapa && !st.trechos.length) mapa.setView(st.carrinho.p, 17); desenhar(); }
  } catch (e) {}
}

function editarCarrinho() {
  const st = setor();
  dialogo(`<h3>Carrinho</h3><p class="sub">A rota começa onde você pega o carrinho e termina onde entrega.</p>
    <button class="btn grande pri" id="cGps">Estou no carrinho agora (usar GPS)</button>
    <button class="btn grande" id="cMapa">Marcar no mapa</button>
    <label class="campo" style="margin-top:16px"><span>Entrega no mesmo lugar?</span><select id="cMesmo"><option value="1" ${st.devolucao ? '' : 'selected'}>Sim, mesmo lugar</option><option value="0" ${st.devolucao ? 'selected' : ''}>Não, entrego em outro ponto</option></select></label>
    <div id="cDev" ${st.devolucao ? '' : 'hidden'}><button class="btn grande" id="cDevGps">Entrega é aqui (usar GPS)</button></div>
    <button class="btn grande" data-fechar>Fechar</button>`, (box, fechar) => {
    $('#cGps', box).onclick = () => { if (!gps) return toast('Esperando o GPS… vá para um lugar aberto.'); st.carrinho.p = gps.p.slice(); st.carrinho.conf = true; st.carrinho.e = null; buscarAltitudeCarrinho(st); plano = null; salvar(); fechar(); toast('Carrinho marcado onde você está.'); desenhar(); };
    $('#cMapa', box).onclick = () => { fechar(); modo = 'carrinho'; desenhar(); };
    $('#cMesmo', box).onchange = ev => { const m = ev.target.value === '1'; $('#cDev', box).hidden = m; if (m) { st.devolucao = null; plano = null; salvar(); desenhar(); } };
    $('#cDevGps', box).onclick = () => { if (!gps) return toast('Esperando o GPS…'); st.devolucao = { p: gps.p.slice(), e: null, conf: true }; plano = null; salvar(); fechar(); toast('Ponto de entrega salvo.'); desenhar(); };
  });
}

function editarTrecho(id) {
  const st = setor(), t = trechoPorId(st, id); if (!t) return;
  dialogo(`<h3>Trecho</h3>
    <label class="campo"><span>Nome</span><input id="tNome" value="${esc(t.nome)}"></label>
    <label class="campo"><span>Sarjetas para varrer</span><select id="tLados"><option value="2" ${t.lados !== 1 ? 'selected' : ''}>Os 2 lados da rua</option><option value="1" ${t.lados === 1 ? 'selected' : ''}>Só 1 lado</option></select></label>
    <p class="sub">${km(Rota.comprimento(t.pts))}${t.ele ? ` · altitude ${Math.round(t.ele[0])} → ${Math.round(t.ele[1])} m` : ''}</p>
    <div class="linha-btns"><button class="btn perigo" id="tDel">Apagar</button><button class="btn pri" id="tOk">Salvar</button></div>`, (box, fechar) => {
    $('#tOk', box).onclick = () => { t.nome = $('#tNome', box).value.trim() || t.nome; t.lados = +$('#tLados', box).value; plano = null; salvar(); fechar(); desenhar(); if (viewAtual === 'trechos') renderTrechos(); };
    $('#tDel', box).onclick = () => {
      if (S.exec) return toast('Não dá para apagar durante a varrição.');
      $('#tDel', box).textContent = 'Toque de novo para apagar'; $('#tDel', box).onclick = () => { st.trechos = st.trechos.filter(x => x.id !== id); plano = null; salvar(); fechar(); desenhar(); if (viewAtual === 'trechos') renderTrechos(); };
    };
  });
}

/* ---------- GPS ---------- */
let gps = null, watchId = null;
function ligarGps() {
  if (watchId != null || !navigator.geolocation) return;
  watchId = navigator.geolocation.watchPosition(posicao, err => {
    const c = $('#gpsChip'); c.className = 'gps-chip off'; c.textContent = err.code === 1 ? 'GPS negado' : 'Sem GPS';
    if (err.code === 1) toast('Libere a localização para o app nas configurações do navegador.', 4000);
  }, { enableHighAccuracy: true, maximumAge: 2000, timeout: 20000 });
}
function posicao(pos) {
  const p = [pos.coords.latitude, pos.coords.longitude], acc = pos.coords.accuracy;
  const c = $('#gpsChip'); c.className = 'gps-chip ' + (acc <= 20 ? 'ok' : 'fraco'); c.textContent = 'GPS ' + Math.round(acc) + ' m';
  const ant = gps; gps = { p, acc, t: Date.now() };
  if (mapa) {
    if (!marcVoce) { marcVoce = L.marker(p, { interactive: false, zIndexOffset: 1000, icon: L.divIcon({ className: '', html: '<div class="voce"></div>', iconSize: [22, 22], iconAnchor: [11, 11] }) }); circPrec = L.circle(p, { radius: acc, color: '#2563eb', weight: 1, fillOpacity: .08, interactive: false }); marcVoce.addTo(camadas); circPrec.addTo(camadas); }
    marcVoce.setLatLng(p); circPrec.setLatLng(p).setRadius(acc);
  }
  if (S.exec) acompanhar(ant);
}

/* ---------- Execução da rota ---------- */
let wake = null;
async function pedirTelaLigada() { try { if ('wakeLock' in navigator) wake = await navigator.wakeLock.request('screen'); } catch (e) {} }
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible' && S.exec) pedirTelaLigada(); });

function comecar() {
  const st = setor();
  // Dia novo: zera o que foi feito em outro dia
  if (st.ultimoDia !== hojeStr()) st.trechos.forEach(t => t.feito = [false, false]);
  st.ultimoDia = hojeStr();
  plano = null;
  const pl = calcularPlano();
  if (!pl.seq.length) return toast('Tudo já foi varrido hoje. Use "Zerar progresso" em Trechos para recomeçar.');
  S.exec = { setor: st.id, plano: pl.seq, i: 0, fase: 'indo', inicio: Date.now(), pausa: null, pausaTotal: 0, metros: 0, alerta: '' };
  salvar(); ligarGps(); pedirTelaLigada(); seguir = true;
  if (gps && mapa) mapa.setView(gps.p, 18);
  vibrar(80); desenhar();
}

function infoPassada() {
  const ex = S.exec, st = setor();
  if (ex.i >= ex.plano.length) return null;
  const x = ex.plano[ex.i], t = trechoPorId(st, x.tid);
  if (!t) return null;
  return { x, t, pts: orientado(t, x.dir) };
}

function acompanhar(ant) {
  const ex = S.exec, st = setor();
  if (ex.pausa) return;
  if (ant && gps.acc < 25) { const d = Rota.dist(ant.p, gps.p); if (d > 3 && d < 100) ex.metros += d; }
  const ip = infoPassada();
  let alerta = '';
  if (ex.fase === 'voltando' || !ip) {
    ex.fase = 'voltando';
    if (Rota.dist(gps.p, devol(st).p) < 30) { vibrar([120, 80, 120]); return terminar(true); }
  } else if (ex.fase === 'indo') {
    const d0 = Rota.dist(gps.p, ip.pts[0]), pr = Rota.projetar(gps.p, ip.pts);
    if (d0 < 25 || (pr.d < 18 && pr.ao < pr.total * 0.3)) { ex.fase = 'varrendo'; vibrar(150); toast('Chegou! Pode começar a varrer.'); }
  } else if (ex.fase === 'varrendo') {
    const pr = Rota.projetar(gps.p, ip.pts);
    ex.prog = pr.ao / pr.total;
    if (pr.d > 40) alerta = 'fora';
    if (S.pref.auto && pr.d < 30 && pr.total - pr.ao < 12) { concluirPassada(true); return; }
  }
  if (alerta && ex.alerta !== alerta) vibrar([300, 150, 300]);
  ex.alerta = alerta;
  if (seguir && mapa) mapa.panTo(gps.p, { animate: true });
  salvar();
  if (viewAtual === 'mapa') desenhar();
}

function concluirPassada(auto) {
  const ex = S.exec, ip = infoPassada();
  if (ip) { ip.t.feito = ip.t.feito || [false, false]; ip.t.feito[ip.x.s] = true; }
  ex.i++; ex.prog = 0; ex.alerta = '';
  ex.fase = ex.i >= ex.plano.length ? 'voltando' : 'indo';
  // Se o fim desta passada já é o começo da próxima (outro lado da mesma rua), já começa varrendo
  const nx = infoPassada();
  if (nx && gps && Rota.dist(gps.p, nx.pts[0]) < 25) ex.fase = 'varrendo';
  vibrar(auto ? [100, 60, 100] : 60);
  toast(ex.fase === 'voltando' ? 'Último lado feito! Agora leve o carrinho de volta.' : (auto ? 'Lado concluído automaticamente ✓' : 'Lado concluído ✓'));
  salvar(); desenhar();
}

function recalcularDaqui() {
  const ex = S.exec, st = setor();
  const o = gps ? { p: gps.p, e: null } : { p: st.carrinho.p, e: st.carrinho.e };
  const dv = devol(st);
  const seq = Rota.otimizar(st.trechos, o, { p: dv.p, e: dv.e });
  ex.plano = ex.plano.slice(0, ex.i).concat(seq.map(x => ({ tid: x.t.id, s: x.s, dir: x.dir })));
  ex.fase = ex.i >= ex.plano.length ? 'voltando' : 'indo';
  salvar(); toast('Rota refeita a partir de onde você está.'); desenhar();
}

function terminar(chegou) {
  const ex = S.exec, st = setor();
  const fim = Date.now(), pausas = ex.pausaTotal + (ex.pausa ? fim - ex.pausa : 0);
  const feitas = ex.plano.filter(x => { const t = trechoPorId(st, x.tid); return t && t.feito && t.feito[x.s]; }).length;
  S.hist.unshift({ setor: st.cod, dia: hojeStr(), inicio: ex.inicio, min: Math.round((fim - ex.inicio - pausas) / 60000), metros: Math.round(ex.metros), feitas, total: ex.plano.length, completo: chegou, pulos: ex.pulos || [] });
  S.hist = S.hist.slice(0, 60);
  S.exec = null; salvar();
  try { wake && wake.release(); } catch (e) {}
  dialogo(`<h3>${chegou ? 'Setor concluído! 🎉' : 'Varrição encerrada'}</h3>
    <div class="num-linha"><div class="num"><b>${horas(S.hist[0].min)}</b><span>trabalhando</span></div><div class="num"><b>${km(S.hist[0].metros)}</b><span>andados</span></div><div class="num"><b>${feitas}/${S.hist[0].total}</b><span>lados</span></div></div>
    <button class="btn grande pri" data-fechar>OK</button>`);
  plano = null; desenhar();
}

function renderExec() {
  const ex = S.exec, st = setor(), p = $('#painel');
  const ip = infoPassada();
  const decorrido = Math.round((Date.now() - ex.inicio - ex.pausaTotal - (ex.pausa ? Date.now() - ex.pausa : 0)) / 60000);
  let rua, info, est, rumo = 0;
  if (ex.fase === 'voltando' || !ip) {
    const d = gps ? Rota.dist(gps.p, devol(st).p) : null;
    rua = 'Entregar o carrinho'; info = st.carrinho.nome || st.carrinho.endereco || 'Ponto C no mapa';
    est = ['cinza', d != null ? `Faltam ${km(d)} até a entrega` : 'Esperando GPS…'];
    if (gps) rumo = Rota.rumo(gps.p, devol(st).p);
  } else {
    const lado = Rota.ladoDaMao(ip.x.s, ip.x.dir);
    const mesmo = ex.plano.filter(y => y.tid === ip.x.tid).length > 1;
    rua = ip.t.nome;
    info = (ip.t.lados || 2) === 1 ? 'Só 1 lado (o marcado na folha)' : `Sarjeta à sua <b>${lado}</b> · ${ip.x.s === 0 ? '1º' : '2º'} lado da rua`;
    info += ` · ${km(Rota.comprimento(ip.pts))}`;
    if (ex.fase === 'indo') {
      const d = gps ? Rota.dist(gps.p, ip.pts[0]) : null;
      est = ['amarelo', d != null ? `Vá até o começo (laranja): ${km(d)}` : 'Esperando GPS…'];
      rumo = gps ? Rota.rumo(gps.p, ip.pts[0]) : Rota.rumo(ip.pts[0], ip.pts[1]);
    } else {
      est = ex.alerta === 'fora' ? ['vermelho', 'Você saiu da rua deste trecho'] : ['verde', `Varrendo · ${Math.round((ex.prog || 0) * 100)}% deste lado`];
      rumo = Rota.rumo(ip.pts[0], ip.pts[ip.pts.length - 1]);
      if (gps) { const pr = Rota.projetar(gps.p, ip.pts); let a = 0; for (let i = 1; i < ip.pts.length; i++) { const d = Rota.dist(ip.pts[i-1], ip.pts[i]); if (a + d >= pr.ao) { rumo = Rota.rumo(ip.pts[i-1], ip.pts[i]); break; } a += d; } }
    }
  }
  const prox = ex.plano[ex.i + 1] ? trechoPorId(st, ex.plano[ex.i + 1].tid) : null;
  p.innerHTML = `<div class="passo-topo"><div class="seta"><svg viewBox="0 0 24 24" style="transform:rotate(${Math.round(rumo)}deg)"><path d="M12 2 20 20 12 15 4 20z"/></svg></div>
      <div><div class="passo-rua">${esc(rua)}</div><div class="passo-info">${info}</div></div></div>
    <div class="estado ${est[0]}">${ex.pausa ? 'Pausado' : est[1]}</div>
    <div class="barra"><i style="width:${Math.round(ex.i / ex.plano.length * 100)}%"></i></div>
    <div class="prog-txt"><span>Lado ${Math.min(ex.i + 1, ex.plano.length)} de ${ex.plano.length}</span><span>${horas(Math.max(0, decorrido))} · ${km(ex.metros)}</span></div>
    ${prox && ex.fase !== 'voltando' ? `<p class="sub" style="margin:6px 0 0">Depois: ${esc(prox.nome)}</p>` : ''}
    ${ex.fase !== 'voltando' && ip ? `<button class="btn grande ok" id="eOk">✓ Terminei este lado</button>` : `<button class="btn grande ok" id="eFim">✓ Entreguei o carrinho</button>`}
    <div class="linha-btns" style="margin-top:8px"><button class="btn peq" id="ePausa">${ex.pausa ? '▶ Continuar' : 'Pausa'}</button>${ip ? '<button class="btn peq" id="ePular">Pular</button>' : ''}<button class="btn peq" id="eRecalc">Refazer rota</button><button class="btn peq perigo" id="eEnc">Encerrar</button></div>`;
  const ok = $('#eOk'); if (ok) ok.onclick = () => concluirPassada(false);
  const fm = $('#eFim'); if (fm) fm.onclick = () => terminar(true);
  $('#ePausa').onclick = () => { if (ex.pausa) { ex.pausaTotal += Date.now() - ex.pausa; ex.pausa = null; } else ex.pausa = Date.now(); salvar(); desenhar(); };
  const pl = $('#ePular'); if (pl) pl.onclick = () => dialogo(`<h3>Pular este lado?</h3><p class="sub">Por que não dá para varrer?</p>${['Rua bloqueada / obra', 'Carro estacionado em cima', 'Chuva forte', 'Risco à segurança', 'Outro motivo'].map(m => `<button class="btn grande" data-m="${m}">${m}</button>`).join('')}<button class="btn grande" data-fechar>Cancelar</button>`, (box, fechar) => {
    box.querySelectorAll('[data-m]').forEach(b => b.onclick = () => { ex.pulos = (ex.pulos || []).concat({ rua: ip.t.nome, motivo: b.dataset.m, hora: Date.now() }); ex.i++; ex.fase = ex.i >= ex.plano.length ? 'voltando' : 'indo'; salvar(); fechar(); desenhar(); });
  });
  $('#eRecalc').onclick = recalcularDaqui;
  $('#eEnc').onclick = () => dialogo(`<h3>Encerrar a varrição?</h3><p class="sub">O que você já fez fica salvo no histórico.</p><div class="linha-btns"><button class="btn" data-fechar>Voltar</button><button class="btn perigo" id="encOk">Encerrar</button></div>`, (box, fechar) => { $('#encOk', box).onclick = () => { fechar(); terminar(false); }; });
}
setInterval(() => { if (S.exec && viewAtual === 'mapa' && $('#dlg').hidden) renderPainel(); }, 30000);

/* ---------- TRECHOS ---------- */
function renderTrechos() {
  topo();
  const st = setor();
  if (!st.trechos.length) { $('#listaTrechos').innerHTML = '<div class="vazio">Nenhum trecho ainda.</div>'; return; }
  if (!plano && !S.exec) calcularPlano();
  const seq = S.exec ? S.exec.plano : plano.seq, ord = {};
  seq.forEach((x, i) => { if (!(x.tid in ord)) ord[x.tid] = i + 1; });
  const lista = st.trechos.slice().sort((a, b) => (ord[a.id] || 999) - (ord[b.id] || 999));
  $('#listaTrechos').innerHTML = lista.map(t => {
    const n = t.lados || 2, f = (t.feito || []).slice(0, n).filter(Boolean).length;
    return `<div class="trecho" data-id="${t.id}"><div class="ordem ${f >= n ? 'f' : ''}">${ord[t.id] || '✓'}</div>
      <div class="nm"><b>${esc(t.nome)}</b><small>${km(Rota.comprimento(t.pts))} · ${n === 2 ? '2 lados' : '1 lado'} · ${f}/${n} feito</small></div><button class="btn peq">Editar</button></div>`;
  }).join('') + `<button class="btn grande" id="tZerar">Zerar progresso de hoje</button>`;
  $('#listaTrechos').querySelectorAll('.trecho').forEach(el => el.querySelector('button').onclick = () => editarTrecho(el.dataset.id));
  $('#tZerar').onclick = () => { if (S.exec) return toast('Encerre a varrição antes.'); st.trechos.forEach(t => t.feito = [false, false]); plano = null; salvar(); renderTrechos(); toast('Progresso zerado.'); };
}

/* ---------- PAPEL ---------- */
function abrirZoom(src) { const z = $('#zoom'); z.querySelector('img').src = src; z.hidden = false; z.scrollTo(z.scrollWidth / 4, z.scrollHeight / 4); }
$('#zoom').onclick = () => $('#zoom').hidden = true;
function renderPapel() {
  topo();
  const st = setor();
  $('#papelImgs').innerHTML = (st.imgs.length ? st.imgs.map(s => `<img class="papel-img" src="${esc(s)}" alt="Folha do setor ${esc(st.cod)}">`).join('') : '<div class="vazio">Sem foto da folha deste setor.</div>') +
    `<label class="btn grande" style="cursor:pointer">Adicionar foto da folha<input type="file" accept="image/*" id="fotoIn" hidden></label>`;
  $('#papelImgs').querySelectorAll('img').forEach(i => i.onclick = () => abrirZoom(i.src));
  $('#fotoIn').onchange = async ev => {
    const f = ev.target.files[0]; if (!f) return;
    const img = new Image(); img.src = URL.createObjectURL(f); await img.decode();
    const k = Math.min(1, 1400 / Math.max(img.width, img.height)), c = document.createElement('canvas');
    c.width = img.width * k; c.height = img.height * k; c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
    st.imgs.push(c.toDataURL('image/jpeg', .6)); salvar(); renderPapel();
  };
}

/* ---------- MAIS ---------- */
function exportarTexto(st) {
  const limpo = Object.assign({}, st, { imgs: st.imgs.filter(s => !s.startsWith('data:')), trechos: st.trechos.map(t => ({ id: t.id, nome: t.nome, pts: t.pts, lados: t.lados, ele: t.ele })) });
  return JSON.stringify({ rotaVarredor: 1, setor: limpo });
}
function importarTexto(txt) {
  const j = JSON.parse(txt); const st = j.setor || j;
  if (!st || !st.cod || !Array.isArray(st.trechos)) throw new Error('arquivo inválido');
  st.id = st.id || st.cod; st.imgs = st.imgs || []; st.trechos.forEach(t => { t.feito = [false, false]; t.id = t.id || uid(); });
  const i = S.setores.findIndex(s => s.id === st.id);
  if (i >= 0) { st.imgs = S.setores[i].imgs.length ? S.setores[i].imgs : st.imgs; S.setores[i] = st; } else S.setores.push(st);
  S.atual = st.id; plano = null; salvar();
  return st;
}

function renderMais() {
  topo();
  const st = setor();
  const h = `<h2>Setor ${esc(st.cod)}</h2><p class="sub">${esc(st.sub)}${st.lote ? ' · Lote ' + esc(st.lote) : ''}${st.validade ? ' · Plano ' + esc(st.validade) : ''}</p>
  <div class="card"><h3>Dias e horário</h3>
    <div class="lista-dias" id="mDias">${DIAS.map((d, i) => `<label><input type="checkbox" value="${i}" ${st.dias.includes(i) ? 'checked' : ''}>${d}</label>`).join('')}</div>
    <label class="campo"><span>Período</span><select id="mPer">${['Matutino', 'Vespertino', 'Noturno'].map(x => `<option ${x === st.periodo ? 'selected' : ''}>${x}</option>`).join('')}</select></label></div>
  <div class="card"><h3>Carrinho</h3>
    <label class="campo"><span>Endereço onde pega</span><input id="mEnd" value="${esc(st.carrinho.endereco || '')}"></label>
    <div class="linha-btns"><button class="btn" id="mBusca">Achar endereço no mapa</button><button class="btn pri" id="mCarr">Marcar ponto exato</button></div>
    <p class="sub" style="margin:8px 0 0">${st.carrinho.conf ? '✓ Ponto confirmado.' : 'Ponto ainda aproximado. Quando estiver no carrinho, use "Marcar ponto exato" → GPS.'}</p></div>
  <div class="card"><h3>Passar o setor para os colegas</h3><p class="sub">Quem montou os trechos manda o arquivo; o colega importa e já tem a mesma rota.</p>
    <div class="linha-btns"><button class="btn esc" id="mComp">Compartilhar</button><button class="btn" id="mBaixar">Baixar arquivo</button></div>
    <div class="linha-btns" style="margin-top:8px"><label class="btn" style="flex:1">Importar arquivo<input type="file" accept=".json,application/json,text/plain" id="mImp" hidden></label><button class="btn" id="mColar">Colar texto</button></div></div>
  <div class="card"><h3>Preferências</h3>
    <label class="lista-dias" style="margin-bottom:8px"><label><input type="checkbox" id="pAuto" ${S.pref.auto ? 'checked' : ''}> Concluir lado sozinho pelo GPS</label></label>
    <label class="lista-dias"><label><input type="checkbox" id="pVib" ${S.pref.vibrar ? 'checked' : ''}> Vibrar nos avisos</label></label></div>
  <div class="card"><h3>Histórico</h3>${S.hist.length ? S.hist.slice(0, 15).map(x => `<div class="hist"><b>${new Date(x.inicio).toLocaleDateString('pt-BR', { weekday: 'short', day: '2-digit', month: '2-digit' })}</b> · ${esc(x.setor)} · ${horas(x.min)} · ${km(x.metros)} · ${x.feitas}/${x.total} lados${x.completo ? ' ✓' : ''}${(x.pulos || []).length ? '<br><small>Pulados: ' + x.pulos.map(q => esc(q.rua + ' (' + q.motivo + ')')).join(', ') + '</small>' : ''}</div>`).join('') : '<p class="sub">Ainda nenhuma varrição registrada.</p>'}</div>
  <div class="card"><h3>Outros setores</h3><div class="linha-btns"><button class="btn" id="mNovo">+ Novo setor</button><button class="btn perigo" id="mApagar">Apagar este setor</button></div></div>
  <p class="sub" style="text-align:center">Rota Varredor · projeto aberto para os trabalhadores da varrição<br>Mapa © colaboradores do OpenStreetMap</p>`;
  $('#maisConteudo').innerHTML = h;
  $('#mDias').onchange = () => { st.dias = [...document.querySelectorAll('#mDias input:checked')].map(i => +i.value); salvar(); };
  $('#mPer').onchange = e => { st.periodo = e.target.value; salvar(); };
  $('#mEnd').onchange = e => { st.carrinho.endereco = e.target.value.trim(); st.carrinho.geo = false; salvar(); };
  $('#mBusca').onclick = async () => { st.carrinho.geo = false; toast('Procurando endereço…'); await geocodificar(st, true); toast(st.carrinho.geo ? 'Endereço achado. Confira no mapa.' : 'Não achei. Marque no mapa.'); };
  $('#mCarr').onclick = () => { irPara('mapa'); editarCarrinho(); };
  const nomeArq = 'setor-' + st.cod + '.json';
  $('#mComp').onclick = async () => {
    const txt = exportarTexto(st);
    try {
      const file = new File([txt], nomeArq, { type: 'application/json' });
      if (navigator.canShare && navigator.canShare({ files: [file] })) return await navigator.share({ files: [file], title: 'Setor ' + st.cod, text: 'Rota do setor ' + st.cod + ' para o app Rota Varredor' });
      if (navigator.share) return await navigator.share({ title: 'Setor ' + st.cod, text: txt });
    } catch (e) { if (e.name === 'AbortError') return; }
    try { await navigator.clipboard.writeText(txt); toast('Copiado! Cole no WhatsApp para o colega.'); } catch (e) { toast('Não deu para compartilhar. Use "Baixar arquivo".'); }
  };
  $('#mBaixar').onclick = () => { const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([exportarTexto(st)], { type: 'application/json' })); a.download = nomeArq; document.body.appendChild(a); a.click(); a.remove(); };
  $('#mImp').onchange = async ev => { const f = ev.target.files[0]; if (!f) return; try { const n = importarTexto(await f.text()); toast('Setor ' + n.cod + ' importado com ' + n.trechos.length + ' trechos.'); renderMais(); } catch (e) { toast('Esse arquivo não é de um setor do Rota Varredor.'); } };
  $('#mColar').onclick = () => dialogo(`<h3>Colar setor</h3><label class="campo"><span>Cole aqui o texto que o colega mandou</span><textarea id="cTxt"></textarea></label><div class="linha-btns"><button class="btn" data-fechar>Cancelar</button><button class="btn pri" id="cOk">Importar</button></div>`, (box, fechar) => {
    $('#cOk', box).onclick = () => { try { const n = importarTexto($('#cTxt', box).value.trim()); fechar(); toast('Setor ' + n.cod + ' importado.'); renderMais(); } catch (e) { toast('Texto inválido.'); } };
  });
  $('#pAuto').onchange = e => { S.pref.auto = e.target.checked; salvar(); };
  $('#pVib').onchange = e => { S.pref.vibrar = e.target.checked; salvar(); };
  $('#mNovo').onclick = novoSetor;
  $('#mApagar').onclick = () => {
    if (S.exec) return toast('Encerre a varrição antes.');
    if (S.setores.length < 2) return toast('Precisa ter pelo menos um setor.');
    dialogo(`<h3>Apagar ${esc(st.cod)}?</h3><p class="sub">Os trechos marcados serão perdidos. Exporte antes se quiser guardar.</p><div class="linha-btns"><button class="btn" data-fechar>Cancelar</button><button class="btn perigo" id="aOk">Apagar</button></div>`, (box, fechar) => {
      $('#aOk', box).onclick = () => { S.setores = S.setores.filter(s => s.id !== st.id); S.atual = S.setores[0].id; plano = null; salvar(); fechar(); renderMais(); };
    });
  };
}

/* ---------- Início ---------- */
carregar();
topo();
renderHoje();
if (S.exec) { S.atual = S.exec.setor; irPara('mapa'); pedirTelaLigada(); }
S.setores.forEach(st => geocodificar(st));
setTimeout(completarAltitudes, 4000);
if ('serviceWorker' in navigator && location.protocol !== 'file:') navigator.serviceWorker.register('sw.js').catch(() => {});
// Abrir arquivo compartilhado pelo link (#importar não usado; arquivos entram por "Importar")
window.__rv = { S: () => S, importarTexto, calcularPlano, comecar, concluirPassada, posicao, irPara };
}
