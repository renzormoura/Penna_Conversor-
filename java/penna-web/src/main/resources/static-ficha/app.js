'use strict';
/* Penna Ficha: tela. Só conversa com window.pywebview.api; nada de rede. O que vem do Python entra na página sempre como texto. */

const S = { est: null, eu: null, tela: 'inicio', setores: [] };
const $ = (s, r = document) => r.querySelector(s);

/* ---------------------------------------------------------------- utilitários de DOM e formato */

function h(tag, attrs, ...filhos) {
  const el = document.createElement(tag);
  let valor;
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === null || v === undefined || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k === 'value') valor = v;
    else if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2), v);
    else el.setAttribute(k, v === true ? '' : v);
  }
  for (const f of filhos.flat(Infinity)) {
    if (f === null || f === undefined || f === false) continue;
    el.append(f.nodeType ? f : document.createTextNode(String(f)));
  }
  if (valor !== undefined) el.value = valor;
  return el;
}
function ico(id) {
  const s = document.importNode($('#t-ico').content.firstElementChild, true);
  s.firstElementChild.setAttribute('href', '#' + id);
  return s;
}
const LOGO = () => ($('#logo-src') ? $('#logo-src').src : '');
const limpar = (el) => { while (el.firstChild) el.removeChild(el.firstChild); return el; };
const apenasDigitos = (t) => String(t || '').replace(/\D/g, '');
const dataBr = (d) => (d && d.length === 8 ? `${d.slice(6)}/${d.slice(4, 6)}/${d.slice(0, 4)}` : '');
const compBr = (c) => (c && c.length === 6 ? `${c.slice(4)}/${c.slice(0, 4)}` : c || '');
function hojeBr() { const d = new Date(); return `${String(d.getDate()).padStart(2, '0')}/${String(d.getMonth() + 1).padStart(2, '0')}/${d.getFullYear()}`; }
function brParaIso(t) {
  const d = apenasDigitos(t);
  return d.length === 8 ? `${d.slice(4)}${d.slice(2, 4)}${d.slice(0, 2)}` : '';
}
function mascaraData(input) {
  input.addEventListener('input', () => {
    const d = apenasDigitos(input.value).slice(0, 8);
    input.value = d.length > 4 ? `${d.slice(0, 2)}/${d.slice(2, 4)}/${d.slice(4)}` : d.length > 2 ? `${d.slice(0, 2)}/${d.slice(2)}` : d;
  });
}
function formatarCpf(c) { const d = apenasDigitos(c); return d.length === 11 ? `${d.slice(0, 3)}.${d.slice(3, 6)}.${d.slice(6, 9)}-${d.slice(9)}` : c || ''; }
function mmss(s) { s = Math.max(0, Math.round(s || 0)); return s >= 60 ? `${Math.floor(s / 60)} min ${String(s % 60).padStart(2, '0')} s` : `${s} s`; }
function depois(fn, ms) { let t; return (...a) => { clearTimeout(t); t = setTimeout(() => fn(...a), ms); }; }

function aviso(texto, tipo) {
  const t = h('div', { class: 'toast ' + (tipo || '') }, texto);
  $('#avisos').append(t);
  setTimeout(() => t.remove(), tipo === 'err' ? 9000 : 4500);
}
/* No navegador (Penna Web) a página fala com o servidor por HTTP; na janela instalada, com a ponte do pywebview */
const WEB = /^https?:$/.test(location.protocol);
async function chamarWeb(nome, args) {
  const resp = await fetch('/api/' + encodeURIComponent(nome), { method: 'POST', credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', 'X-Penna': '1' }, body: JSON.stringify({ args }) });
  if (!resp.ok) throw new Error(resp.status === 413 ? 'Pedido grande demais.' : `O servidor não respondeu (${resp.status}).`);
  const r = await resp.json();
  if (!r.ok && S.eu && nome !== 'entrar' && /Entre com o seu login primeiro/.test(r.erro || '')) {
    S.eu = null; aviso('Sua sessão terminou. Entre de novo.', 'warn'); telaLogin(); throw new Error('Sessão terminada.');
  }
  return r;
}
async function enviarArquivos(arquivos) {
  const itens = [];
  for (const a of arquivos) {
    const f = new FormData(); f.append('arquivo', a, a.name);
    const resp = await fetch('/api/enviar', { method: 'POST', credentials: 'same-origin', headers: { 'X-Penna': '1' }, body: f });
    const j = await resp.json().catch(() => ({ ok: false, erro: 'O servidor não respondeu.' }));
    if (!j.ok) { aviso(j.erro || 'Não consegui enviar o arquivo.', 'err'); return null; }
    itens.push({ caminho: j.codigo });
  }
  return itens;
}
function escolherArquivos(aceita, varios) {
  return new Promise((resolver) => {
    const entrada = h('input', { type: 'file', accept: aceita, multiple: varios ? true : null, style: 'display:none' });
    entrada.addEventListener('change', () => { resolver([...entrada.files]); entrada.remove(); });
    entrada.addEventListener('cancel', () => { resolver([]); entrada.remove(); });
    document.body.append(entrada); entrada.click();
  });
}
function baixarLink(url) { const a = h('a', { href: url, download: '' }); document.body.append(a); a.click(); a.remove(); }
function nomeDoLink(url) { return decodeURIComponent(String(url).split('/').pop()); }
/* arquivo gerado: no navegador é um link de download; na janela instalada, o caminho no disco */
function arq(valor) { return typeof valor === 'string' && valor.startsWith('/api/arquivo/') ? h('a', { class: 'mono', href: valor, download: nomeDoLink(valor) }, nomeDoLink(valor)) : h('span', { class: 'mono' }, valor); }
async function chamar(nome, ...args) {
  if (WEB) return await chamarWeb(nome, args);
  const api = window.pywebview && window.pywebview.api;
  if (!api || !api[nome]) throw new Error('A ponte com o programa não está pronta.');
  return await api[nome](...args);
}
/* chama e, se der erro previsto, mostra a mensagem e devolve null */
async function ok(nome, ...args) {
  try {
    const r = await chamar(nome, ...args);
    if (!r.ok) { aviso(r.erro || 'Algo deu errado.', 'err'); return null; }
    return r;
  } catch (e) { aviso(String(e.message || e), 'err'); return null; }
}
function chip(texto, tom) { return h('span', { class: 'chip ' + (tom || '') }, texto); }
const TOM_ESTADO = { rascunho: '', pronta: 'acc', enviada: 'ok', em_conferencia: 'warn', fechada: 'ok', descartada: 'err' };
function caixaAviso(tipo, ...filhos) { return h('div', { class: 'aviso ' + tipo }, ico(tipo === 'ok' ? 'i-ok' : 'i-alerta'), h('div', {}, ...filhos)); }
function campo(rotulo, input, dica, larg) {
  return h('div', { class: 'campo' + (larg ? ' larg' : '') }, h('label', {}, rotulo), input, dica ? h('div', { class: 'dica' }, dica) : null);
}
function modal(titulo, corpo, botoes) {
  const fundo = h('div', { class: 'modal-fundo', onmousedown: (e) => { if (e.target === fundo) fundo.remove(); } },
    h('div', { class: 'modal', role: 'dialog' }, h('h2', {}, titulo), corpo, botoes ? h('div', { class: 'acoes' }, botoes) : null));
  document.body.append(fundo);
  return fundo;
}
function perfilRotulo(p) { return { digitador: 'Digitador', analista: 'Analista', administrador: 'Administrador', master: 'Master' }[p] || p; }

/* ---------------------------------------------------------------- início, entrada e estrutura */

async function iniciar() {
  const r = await ok('estado');
  if (!r) { limpar($('#app')).append(h('div', { class: 'carga' }, 'Não foi possível iniciar a ficha. Veja o arquivo penna_ficha.log.')); return; }
  S.est = r;
  document.documentElement.dataset.tema = r.tema || 'claro';
  if (!r.tem_usuarios) telaCriarAdministrador();
  else if (!r.usuario) telaLogin();
  else { S.eu = r.usuario; telaApp(); }
}

function cartaoEntrada(titulo, subtitulo, ...corpo) {
  return h('div', { class: 'entrada' }, h('div', { class: 'card' },
    h('img', { class: 'logo', alt: 'Penna', src: LOGO() }),
    h('h1', {}, titulo), h('p', { class: 'suave' }, subtitulo), ...corpo));
}

function telaLogin() {
  const login = h('input', { id: 'login', autocomplete: 'username', autofocus: true });
  const senha = h('input', { id: 'senha', type: 'password', autocomplete: 'current-password' });
  const erro = h('div', { class: 'erro-campo', role: 'alert' });
  const entrar = async () => {
    erro.textContent = '';
    const r = await chamar('entrar', login.value, senha.value);
    if (!r.ok) { erro.textContent = r.erro; senha.value = ''; senha.focus(); return; }
    S.eu = r.usuario; S.est = (await chamar('estado')); telaApp();
  };
  for (const i of [login, senha]) i.addEventListener('keydown', (e) => { if (e.key === 'Enter') entrar(); });
  limpar($('#app')).append(cartaoEntrada('Penna Ficha', 'Entre com o seu login.',
    campo('Login', login), campo('Senha', senha), erro, h('button', { class: 'btn pri', onclick: entrar }, 'Entrar')));
  setTimeout(() => login.focus(), 50);
}

function telaCriarAdministrador() {
  const nome = h('input', { autofocus: true });
  const login = h('input', { autocomplete: 'username' });
  const senha = h('input', { type: 'password', autocomplete: 'new-password' });
  const conf = h('input', { type: 'password', autocomplete: 'new-password' });
  const erro = h('div', { class: 'erro-campo', role: 'alert' });
  const criar = async () => {
    erro.textContent = '';
    const r = await chamar('criar_administrador', login.value, nome.value, senha.value, conf.value);
    if (!r.ok) { erro.textContent = r.erro; return; }
    S.eu = r.usuario; S.est = await chamar('estado'); telaApp();
  };
  conf.addEventListener('keydown', (e) => { if (e.key === 'Enter') criar(); });
  limpar($('#app')).append(cartaoEntrada('Primeiro acesso', 'Crie o administrador. Ele cadastra os outros usuários, as numerações de APAC e os profissionais.',
    campo('Nome', nome), campo('Login', login), campo('Senha', senha, 'Pelo menos 8 caracteres.'), campo('Repita a senha', conf), erro,
    h('button', { class: 'btn pri', onclick: criar }, 'Criar administrador')));
}

const MENU = [
  { rot: 'Dia a dia' },
  { id: 'inicio', nome: 'Início', icone: 'i-inicio' },
  { id: 'nova', nome: 'Nova ficha', icone: 'i-mais' },
  { id: 'fichas', nome: 'Fichas', icone: 'i-lista' },
  { id: 'gerar', nome: 'Gerar arquivos', icone: 'i-gerar' },
  { id: 'conversor', nome: 'Conversor Excel', icone: 'i-lista', web: true, so: 'reabre' },
  { rot: 'Cadastros' },
  { id: 'pacientes', nome: 'Pacientes', icone: 'i-pessoa' },
  { id: 'profissionais', nome: 'Profissionais', icone: 'i-medico', so: 'administra' },
  { id: 'numeros', nome: 'Numerações APAC', icone: 'i-faixa' },
  { rot: 'Administração', so: 'reabre' },
  { id: 'master', nome: 'Resumo ao Master', icone: 'i-inicio', so: 'reabre' },
  { id: 'usuarios', nome: 'Usuários', icone: 'i-usuarios', so: 'administra' },
  { id: 'auditoria', nome: 'Auditoria', icone: 'i-escudo', so: 'reabre' },
  { id: 'config', nome: 'Configurações', icone: 'i-eng', so: 'administra' },
];

const MENU_MASTER = [{ rot: 'Resumo' }, { id: 'master', nome: 'Resumo geral', icone: 'i-inicio' }];

function telaApp() {
  const eu = S.eu;
  const nav = h('nav', { class: 'nav' });
  for (const item of eu.master ? MENU_MASTER : MENU) {
    if (item.so && !eu[item.so]) continue;
    if (item.web && !WEB) continue;
    if (item.rot) { nav.append(h('div', { class: 'rot' }, item.rot)); continue; }
    nav.append(h('a', { id: 'nav-' + item.id, title: item.nome, tabindex: 0, onclick: () => ir(item.id), onkeydown: (e) => { if (e.key === 'Enter') ir(item.id); } }, ico(item.icone), item.nome));
  }
  const iniciais = eu.nome.split(' ').filter(Boolean).slice(0, 2).map((p) => p[0]).join('').toUpperCase();
  const comp = h('input', { type: 'month', id: 'comp-trabalho', value: `${S.est.competencia.slice(0, 4)}-${S.est.competencia.slice(4)}`, 'aria-label': 'Competência de trabalho',
    onchange: async (e) => {
      const v = apenasDigitos(e.target.value);
      if (v.length !== 6) return;
      const r = await ok('definir_competencia', v);
      if (r) { S.est.competencia = v; aviso(`Competência de trabalho: ${compBr(v)}`, 'ok'); if (S.tela !== 'nova') ir(S.tela); }
    } });
  const busca = h('input', { id: 'busca-topo', type: 'text', placeholder: 'Buscar ficha', autocomplete: 'off',
    onkeydown: (e) => { if (e.key === 'Enter' && e.target.value.trim()) { FL.busca = e.target.value.trim(); FL.estado = ''; e.target.value = ''; e.target.blur(); ir('fichas'); } if (e.key === 'Escape') e.target.blur(); } });
  limpar($('#app')).append(h('div', { class: 'app' },
    h('aside', { class: 'lat' },
      h('div', { class: 'inst' }, h('img', { class: 'logo', alt: 'Penna', src: LOGO() }), h('div', {}, h('b', {}, 'Secretaria Municipal de Saúde'), h('span', {}, 'Penna Ficha'))),
      nav,
      h('div', { class: 'base' },
        h('div', { class: 'eu' }, h('span', { class: 'av' }, iniciais), h('span', {}, h('b', {}, eu.nome), h('small', {}, perfilRotulo(eu.perfil) + (eu.setor ? ' · ' + eu.setor : '')))),
        h('button', { class: 'lk', id: 'minha-senha', title: 'Trocar minha senha', onclick: trocarMinhaSenha }, ico('i-escudo'), 'Trocar minha senha'),
        h('button', { class: 'lk', id: 'sair', title: 'Sair', onclick: async () => { await chamar('sair'); S.eu = null; S.est = await chamar('estado'); telaLogin(); } }, ico('i-sair'), 'Sair'),
        h('div', { class: 'ver' }, 'versão ' + S.est.versao))),
    h('div', { class: 'col' },
      h('header', { class: 'topo' },
        h('div', { class: 'salu' }, h('h1', { id: 'topo-titulo' }), h('p', { id: 'topo-sub' })),
        eu.master ? null : h('label', { class: 'buscatopo' }, ico('i-lupa'), busca, h('kbd', {}, '/')),
        eu.master ? null : h('div', { class: 'comp' }, h('span', { class: 'suave' }, 'Competência'), eu.administra ? comp : h('b', { id: 'comp-trabalho' }, compBr(S.est.competencia))),
        eu.master ? null : h('button', { class: 'btn pri', id: 'nova-topo', onclick: () => ir('nova') }, ico('i-mais'), 'Nova ficha'),
        !eu.administra ? null : h('button', { class: 'ib', id: 'tema', 'aria-label': 'Alternar tema', onclick: alternarTema }, h('span', { class: 'lua' }, ico('i-lua')), h('span', { class: 'sol' }, ico('i-sol')))),
      h('main', { class: 'pagina', id: 'conteudo' }))));
  document.addEventListener('keydown', (e) => { if (e.key === '/' && !/INPUT|TEXTAREA|SELECT/.test((document.activeElement || {}).tagName || '') && S.eu) { e.preventDefault(); const b = $('#busca-topo'); if (b) b.focus(); } });
  ir(eu.master ? 'master' : 'inicio');
}

function trocarMinhaSenha() {
  const atual = h('input', { type: 'password', autocomplete: 'current-password' }), nova = h('input', { type: 'password', autocomplete: 'new-password' }), conf = h('input', { type: 'password', autocomplete: 'new-password' });
  const m = modal('Trocar minha senha', h('div', { class: 'grade' }, campo('Senha atual', atual), campo('Nova senha (mín. 8)', nova), campo('Repita a nova senha', conf)),
    [h('button', { class: 'btn pri', onclick: async () => { if (await ok('trocar_minha_senha', atual.value, nova.value, conf.value)) { m.remove(); aviso('Senha trocada.', 'ok'); } } }, 'Salvar'), h('button', { class: 'btn', onclick: () => m.remove() }, 'Cancelar')]);
}

async function alternarTema() {
  const novo = document.documentElement.dataset.tema === 'escuro' ? 'claro' : 'escuro';
  document.documentElement.dataset.tema = novo;
  await chamar('definir_tema', novo);
}

async function ir(tela, arg) {
  S.tela = tela;
  for (const a of document.querySelectorAll('.nav a')) a.classList.toggle('on', a.id === 'nav-' + tela);
  const nova = $('#nova-topo'); if (nova) nova.hidden = tela === 'nova';
  const cont = limpar($('#conteudo'));
  cont.append(h('div', { class: 'carga' }, 'Carregando…'));
  const desenhar = TELAS[tela];
  try { limpar(cont); await desenhar(cont, arg); } catch (e) { limpar(cont).append(caixaAviso('err', 'Não foi possível abrir esta tela: ' + (e.message || e))); }
}

/* o título da tela fica na faixa de cima (como no Master); o que sobra aqui são só os botões da própria tela */
function definirTopo(titulo, sub) {
  const t = $('#topo-titulo'); if (!t) return;
  limpar(t).append(...titulo.split(' ').flatMap((p, k, todas) => [h('span', { class: 'pal', style: `animation-delay:${k * 55}ms` }, p), ...(k < todas.length - 1 ? [' '] : [])]));
  $('#topo-sub').textContent = sub || '';
}
function cabecalho(titulo, sub, ...acoes) {
  definirTopo(titulo, sub);
  return h('div', { class: 'barra-pg', hidden: acoes.length ? null : true }, ...acoes);
}

/* ---------------------------------------------------------------- gráficos (SVG montado pelo DOM; nada de HTML de texto) */

const NS_SVG = () => $('#t-ico').content.firstElementChild.namespaceURI;
function sv(tag, attrs, ...filhos) {
  const el = document.createElementNS(NS_SVG(), tag);
  for (const [k, v] of Object.entries(attrs || {})) if (v !== null && v !== undefined) el.setAttribute(k, v);
  for (const f of filhos.flat()) if (f) el.append(f.nodeType ? f : document.createTextNode(String(f)));
  return el;
}
function suave(p, yMin, yMax) {
  const preso = (y) => Math.max(yMin, Math.min(yMax, y));   // a curva nunca passa do gráfico (sem “mergulho” abaixo do zero)
  let d = `M${p[0][0]},${p[0][1]}`;
  for (let i = 0; i < p.length - 1; i++) {
    const a = p[i - 1] || p[i], b = p[i], c = p[i + 1], e = p[i + 2] || c;
    d += `C${b[0] + (c[0] - a[0]) / 6},${preso(b[1] + (c[1] - a[1]) / 6)} ${c[0] - (e[0] - b[0]) / 6},${preso(c[1] - (e[1] - b[1]) / 6)} ${c[0]},${c[1]}`;
  }
  return d;
}
function teto(max) {
  if (max <= 4) return 4;
  const base = 10 ** Math.floor(Math.log10(max));
  return [1, 1.2, 1.6, 2, 2.4, 3, 4, 5, 6, 8, 10].map((k) => k * base).find((v) => v >= max) || 10 * base;
}
function graficoArea(el, serie, unidade) {
  limpar(el);
  const W = el.clientWidth || 420, H = el.clientHeight || 230;
  if (!serie.length || !serie.some((s) => s.total)) { el.append(h('div', { class: 'sem-dados' }, 'Ainda não há fichas para mostrar.')); return; }
  const m = { l: 36, r: 12, t: 12, b: 26 }, ph = H - m.t - m.b, pw = W - m.l - m.r, n = serie.length, vals = serie.map((s) => s.total), max = teto(Math.max(...vals));
  const x = (i) => m.l + pw * (n > 1 ? i / (n - 1) : 0.5), y = (v) => m.t + ph - (v / max) * ph, pts = vals.map((v, i) => [x(i), y(v)]);
  const linhas = [];
  for (let i = 0; i <= 4; i++) { const yy = m.t + ph * (1 - i / 4); linhas.push(sv('line', { class: 'gh', x1: m.l, x2: W - m.r, y1: yy, y2: yy }), sv('text', { class: 'tx', x: m.l - 8, y: yy + 4, 'text-anchor': 'end' }, String(Math.round(max * i / 4)))); }
  const eixo = serie.map((s, i) => sv('text', { class: 'tx', x: x(i), y: H - 6, 'text-anchor': i === 0 ? 'start' : i === n - 1 ? 'end' : 'middle' }, s.rotulo));
  const traco = suave(pts, m.t, m.t + ph), area = `${traco}L${x(n - 1)},${m.t + ph}L${x(0)},${m.t + ph}Z`;
  const cruz = sv('line', { class: 'cruz', y1: m.t, y2: m.t + ph }), ponto = sv('circle', { class: 'pt', r: 5, fill: 'var(--acc)', stroke: 'var(--sf)', 'stroke-width': 2 });
  const alvo = sv('rect', { x: m.l, y: m.t, width: pw, height: ph, fill: 'transparent' });
  const svg = sv('svg', { viewBox: `0 0 ${W} ${H}` },
    sv('defs', {}, sv('linearGradient', { id: 'gA', x1: 0, y1: 0, x2: 0, y2: 1 }, sv('stop', { offset: 0, style: 'stop-color:var(--acc);stop-opacity:.30' }), sv('stop', { offset: 1, style: 'stop-color:var(--acc);stop-opacity:0' }))),
    ...linhas, n > 1 ? sv('path', { class: 'areaA', d: area, fill: 'url(#gA)' }) : null, n > 1 ? sv('path', { class: 'linha draw', pathLength: 1, d: traco, style: 'stroke:var(--acc)' }) : null,
    sv('circle', { cx: x(n - 1), cy: y(vals[n - 1]), r: 4, fill: 'var(--sf)', stroke: 'var(--acc)', 'stroke-width': 2 }), ...eixo, cruz, ponto, alvo);
  const dica = h('div', { class: 'dica' });
  alvo.addEventListener('pointermove', (e) => {
    const r = el.getBoundingClientRect(), i = n > 1 ? Math.max(0, Math.min(n - 1, Math.round(((e.clientX - r.left) - m.l) / pw * (n - 1)))) : 0, px = x(i);
    cruz.setAttribute('x1', px); cruz.setAttribute('x2', px); ponto.setAttribute('cx', px); ponto.setAttribute('cy', y(vals[i])); el.classList.add('on');
    limpar(dica).append(h('b', {}, serie[i].rotulo), h('br'), `${vals[i]} ${unidade}`); dica.classList.add('on');
    dica.style.left = Math.max(50, Math.min(W - 50, px)) + 'px'; dica.style.top = Math.max(30, y(vals[i]) - 12) + 'px';
  });
  alvo.addEventListener('pointerleave', () => { el.classList.remove('on'); dica.classList.remove('on'); });
  el.append(svg, dica);
}
function rosca(el, itens, rotuloCentro) {
  limpar(el);
  const total = itens.reduce((s, i) => s + i.valor, 0);
  if (!total) { el.append(h('div', { class: 'sem-dados' }, 'Ainda não há fichas para mostrar.')); return; }
  const R = 66, C = 2 * Math.PI * R; let acc = 0;
  const arcos = itens.map((it, i) => {
    const len = it.valor / total * C;
    const c = sv('circle', { class: 'seg-r', r: R, cx: 84, cy: 84, stroke: `var(--d${(i % 6) + 1})`, 'stroke-dasharray': `${Math.max(len - 2, 0)} ${C}`, 'stroke-dashoffset': -acc, transform: 'rotate(-90 84 84)' });
    acc += len; return c;
  });
  const c1 = sv('text', { class: 'c1', x: 84, y: 88 }, String(total)), c2 = sv('text', { class: 'c2', x: 84, y: 106 }, rotuloCentro);
  el.append(sv('svg', { viewBox: '0 0 168 168' }, ...arcos, c1, c2),
    h('ul', {}, itens.map((it, i) => h('li', {}, h('i', { style: `background:var(--d${(i % 6) + 1})` }), h('span', {}, it.rotulo), h('b', { class: 'n' }, it.valor)))));
}

/* ---------------------------------------------------------------- início */

function variacao(atual, anterior, rotuloAnterior) {
  if (!anterior) return h('div', { class: 'v' }, atual ? 'sem mês anterior para comparar' : 'nenhuma ficha ainda neste mês');
  const p = Math.round((atual - anterior) / anterior * 100);
  return h('div', { class: 'v ' + (p >= 0 ? 'up' : 'dn') }, `${p >= 0 ? '▲' : '▼'} ${Math.abs(p)}% sobre ${rotuloAnterior}`);
}
function bloco(classe, titulo, extra, ...corpo) { return h('section', { class: 'bloco ' + classe }, h('div', { class: 'bh' }, h('h2', {}, titulo), h('span', { class: 'esp' }), extra ? h('span', {}, extra) : null), ...corpo); }

async function telaInicio(cont) {
  const r = await ok('painel');
  if (!r) return;
  const c = r.contagem, enviadas = (c.enviada || 0) + (c.em_conferencia || 0) + (c.fechada || 0);
  const anteriorRotulo = r.serie.length > 1 ? r.serie[r.serie.length - 2].rotulo : 'mês anterior';
  definirTopo(`Olá, ${S.eu.nome.split(' ')[0]}`, `Competência ${compBr(r.competencia)} · ${r.total} ficha${r.total === 1 ? '' : 's'} no mês`);
  const kpi = (titulo, valor, ...extra) => h('section', { class: 'bloco kpi' }, h('small', {}, titulo), h('strong', { class: 'n' }, valor), ...extra);
  const usados = r.numeros_total ? Math.round((r.numeros_total - r.numeros_restantes) / r.numeros_total * 100) : 0;
  const mediaTxt = r.media_segundos ? mmss(r.media_segundos) : '—';
  const avisosNum = (r.avisos_numeracao || []).map((m) => caixaAviso('warn', m, ' ', h('a', { class: 'link', onclick: () => ir('numeros') }, 'Abrir numerações')));
  if (avisosNum.length) cont.append(...avisosNum);
  const tela = h('div', { class: 'tela' },
    kpi('Fichas no mês', r.total, variacao(r.total, r.anterior, anteriorRotulo)),
    kpi('Prontas para gerar', c.pronta || 0, h('div', { class: 'v' }, `${c.rascunho || 0} rascunho${(c.rascunho || 0) === 1 ? '' : 's'} · ${enviadas} enviada${enviadas === 1 ? '' : 's'}`)),
    kpi('Tempo médio por ficha', mediaTxt, h('div', { class: 'v' }, r.media_segundos ? 'hoje, no Excel: de 5 a 10 min' : 'a medida aparece com as primeiras fichas')),
    kpi('Números de APAC', r.numeros_restantes, h('div', { class: 'and' }, h('i', { class: 'c', style: `width:${usados}%` })), h('div', { class: 'v' }, r.numeros_total ? `${usados}% dos números do mês já usados (de ${r.numeros_total})` : 'nenhum número importado neste mês')),
    bloco('g-mes', 'Fichas por mês', null, h('div', { class: 'graf', id: 'g-serie' })),
    bloco('g-fx', 'Situação das fichas', rotuloMes(r), h('div', { class: 'rosca', id: 'g-estados' })),
    bloco('g-prc', 'Procedimentos mais realizados', rotuloMes(r), procedimentosMais(r.procedimentos)),
    bloco(r.para_fazer.length ? 'g-atv' : 'g-atv largo', 'Atividade recente', null, atividadeRecente(r.atividade)));
  if (r.para_fazer.length && r.para_fazer.some((p) => !p.feito)) tela.append(bloco('g-fz', 'Para começar', `${r.para_fazer.filter((p) => p.feito).length} de ${r.para_fazer.length}`, listaParaFazer(r.para_fazer)));
  else if (r.para_fazer.length) tela.append(bloco('g-fz', 'Para começar', 'tudo pronto', h('p', { class: 'suave' }, 'Numerações, profissionais, pacientes e usuários estão em dia.')));
  cont.append(tela);
  requestAnimationFrame(() => { graficoArea($('#g-serie'), r.serie, 'fichas'); rosca($('#g-estados'), r.estados, 'fichas'); });
}
function rotuloMes(r) { return r.rotulo; }
function procedimentosMais(lista) {
  if (!lista.length) return h('p', { class: 'suave' }, 'Nenhuma ficha neste mês ainda.');
  return h('table', { class: 'lt' }, h('tbody', {}, lista.map((p) => h('tr', {}, h('td', {}, h('span', { class: 'cod n' }, p.codigo), p.nome || 'Procedimento'), h('td', { class: 'v n' }, p.total)))));
}
function atividadeRecente(lista) {
  if (!lista.length) return h('p', { class: 'suave' }, 'Sem movimentos ainda.');
  return h('ul', { class: 'ativ' }, lista.map((e) => h('li', {}, h('time', {}, e.quando), h('span', {}, h('b', {}, e.quem), ' ' + e.texto))));
}
function listaParaFazer(itens) {
  return h('ul', { class: 'fazer' }, itens.map((p) => h('li', { class: p.feito ? 'feito' : '' }, h('span', { class: 'st' }, p.feito ? ico('i-ok') : null),
    h('span', {}, p.rotulo, h('small', {}, p.detalhe)), p.feito ? null : h('button', { class: 'btn peq', onclick: () => ir(p.tela) }, 'Abrir'))));
}

/* ---------------------------------------------------------------- nova ficha */

const CAMPOS_PACIENTE = [
  ['cpf', 'CPF', 'text'], ['cns', 'CNS (se tiver)', 'text'], ['nome', 'Nome', 'text', true], ['mae', 'Nome da mãe', 'text', true],
  ['nascimento', 'Nascimento', 'data'], ['sexo', 'Sexo', 'sexo'], ['raca', 'Raça/cor', 'raca'], ['nacionalidade', 'Nacionalidade (código)', 'text'],
  ['cep', 'CEP', 'cep'], ['logradouro', 'Rua / logradouro', 'text', true], ['cod_logradouro', 'Tipo de via (081 = rua)', 'text'], ['numero', 'Número', 'text'],
  ['complemento', 'Complemento', 'text'], ['bairro', 'Bairro', 'text'], ['municipio_nome', 'Município', 'text'], ['municipio_ibge', 'Código IBGE (6 dígitos)', 'text'],
  ['telefone', 'Telefone (com DDD)', 'text'], ['email', 'E-mail', 'text'], ['prontuario', 'Nº do prontuário', 'text'], ['responsavel', 'Responsável (se menor)', 'text'],
];

/* formulário do paciente, usado na ficha e no cadastro; devolve {raiz, ler, mostrarErros} */
function formPaciente(dados) {
  dados = dados || {};
  const entradas = {};
  const raiz = h('div', { class: 'grade' });
  for (const [chave, rotulo, tipo, larg] of CAMPOS_PACIENTE) {
    let el;
    if (tipo === 'sexo') el = h('select', {}, h('option', { value: '' }, 'Escolha'), h('option', { value: 'F' }, 'Feminino'), h('option', { value: 'M' }, 'Masculino'));
    else if (tipo === 'raca') el = h('select', {}, h('option', { value: '' }, 'Escolha'), (S.est.racas || []).map(([cod, nome]) => h('option', { value: cod }, `${cod} · ${nome}`)));
    else el = h('input', { type: 'text', autocomplete: 'off' });
    let valor = dados[chave] || '';
    if (chave === 'nascimento') { valor = dataBr(valor) || valor; mascaraData(el); }
    if (chave === 'cpf') valor = formatarCpf(valor);
    if (chave === 'municipio_ibge' && !valor) valor = S.est.municipio_padrao || '';
    if (chave === 'nacionalidade' && !valor) valor = '10';
    if (chave === 'cod_logradouro' && !valor) valor = '081';
    el.value = valor;
    entradas[chave] = el;
    raiz.append(campo(rotulo, el, null, larg));
  }
  entradas.cep.addEventListener('blur', async () => {
    const r = await chamar('endereco_do_cep', entradas.cep.value);
    if (!r.ok || !r.endereco) return;
    const e = r.endereco;
    for (const k of ['logradouro', 'cod_logradouro', 'bairro', 'municipio_ibge', 'municipio_nome']) if (!entradas[k].value || (k === 'cod_logradouro' && entradas[k].value === '081')) entradas[k].value = e[k] || entradas[k].value;
  });
  const erros = h('div');
  return {
    raiz: h('div', {}, raiz, erros),
    entradas,
    ler() { const d = {}; for (const [k, el] of Object.entries(entradas)) d[k] = el.value.trim(); d.nascimento = brParaIso(d.nascimento) || d.nascimento; d.situacao_rua = dados.situacao_rua || 'N'; return d; },
    mostrarErros(lista) { limpar(erros).append(...(lista && lista.length ? [caixaAviso('err', h('div', {}, lista.map((p) => h('div', {}, p))))] : [])); },
  };
}

const F = {};   // estado da ficha em edição
function zerarFicha(manterLote) {
  const lote = manterLote ? { proc: F.proc, pacote: F.pacote, profId: F.profId, data: F.data, sec: F.sec, serie: F.serie, fonte: F.fonte } : {};
  Object.assign(F, { paciente: null, modoPac: 'busca', proc: lote.proc || null, pacote: lote.pacote || null, sec: lote.pacote ? JSON.parse(JSON.stringify(lote.sec || lote.pacote.secundarios)) : [],
    profId: lote.profId || '', data: lote.data || hojeBr(), serie: lote.serie || '', fonte: lote.fonte || '', cid: '', fichaId: null, inicio: 0, resultados: [], profs: F.profs || [], ultimaConf: null, somenteLeitura: false });
}

async function telaNova(cont, ficha) {
  const rp = await ok('profissionais');
  if (!rp) return;
  F.profs = rp.profissionais;
  if (!F.profs.length) { cont.append(cabecalho('Nova ficha'), caixaAviso('warn', 'Não há profissionais cadastrados. ', S.eu.administra ? 'Cadastre em “Profissionais”.' : 'Peça ao administrador para cadastrar.')); return; }
  zerarFicha(!ficha);
  if (!F.profId) F.profId = String(F.profs[0].id);
  cont.append(cabecalho(ficha ? `Ficha ${ficha.numero_apac || '(rascunho)'}` : 'Nova ficha', ficha ? 'Edite e salve de novo.' : 'Busque o paciente, confira os dados e marque o que foi feito.'));
  cont.append(h('div', { class: 'duas' },
    h('div', {}, h('div', { class: 'card', id: 'c-pac' }), h('div', { class: 'card off', id: 'c-aten' })),
    h('div', { class: 'lado' }, h('div', { class: 'card conf', id: 'c-conf' }))));
  if (ficha) await carregarFicha(ficha);
  desenharPaciente(); desenharAtendimento(); desenharConferencia();
  focoInicial();
}

function focoInicial() { const b = $('#busca-pac'); if (b) b.focus(); }

async function carregarFicha(ficha) {
  const rp = await ok('obter_paciente', ficha.paciente_id);
  if (!rp) return;
  F.paciente = rp.paciente; F.modoPac = 'confirmado'; F.fichaId = ficha.id; F.inicio = Date.now();
  const e = ficha.entrada || {};
  F.data = dataBr(e.data) || hojeBr(); F.cid = e.cid || ''; F.profId = String(e.profissional_id || F.profId);
  F.serie = e.serie || ''; F.fonte = e.fonte_orcamentaria || '';
  const pk = await ok('pacote', e.procedimento);
  if (pk) {
    F.proc = pk.pacote.principal; F.pacote = pk.pacote;
    const salvos = new Map((e.secundarios || []).map((s) => [s.codigo, s]));
    F.sec = pk.pacote.secundarios.map((s) => { const v = salvos.get(s.codigo); return v ? { ...s, marcado: !!v.marcado, quantidade: v.quantidade || 1 } : { ...s, marcado: false }; });
  }
}

function desenharPaciente() {
  const c = limpar($('#c-pac'));
  c.append(h('h2', {}, h('span', { class: 'num' }, '1'), 'Paciente'));
  if (F.modoPac === 'busca') return desenharBusca(c);
  if (F.modoPac === 'novo' || F.modoPac === 'editar') return desenharFormPaciente(c);
  const p = F.paciente;
  if (F.modoPac === 'confirmado') {
    c.append(h('div', { class: 'acoes', style: 'margin:0' }, h('b', { class: 'mono' }, p.nome), chip(formatarCpf(p.cpf)), h('span', { class: 'suave peq' }, `nasc. ${dataBr(p.nascimento)} · mãe: ${p.mae}`), h('div', { class: 'esp' }),
      F.fichaId ? null : h('button', { class: 'btn peq', onclick: () => { F.modoPac = 'busca'; F.paciente = null; desenharPaciente(); desenharAtendimento(); focoInicial(); } }, 'Trocar paciente'),
      h('button', { class: 'btn peq', onclick: () => { F.modoPac = 'editar'; desenharPaciente(); } }, 'Corrigir dados')));
    return;
  }
  /* confirmar */
  const dl = h('dl', { class: 'dados' });
  const par = (r, v) => { dl.append(h('div', {}, h('dt', {}, r), h('dd', {}, v || '—'))); };
  par('Nome', p.nome); par('Nome da mãe', p.mae); par('Nascimento', dataBr(p.nascimento)); par('Sexo', p.sexo === 'F' ? 'Feminino' : p.sexo === 'M' ? 'Masculino' : '');
  par('CPF', formatarCpf(p.cpf)); par('CNS', p.cns); par('Endereço', [p.logradouro, p.numero, p.complemento].filter(Boolean).join(', ')); par('Bairro', p.bairro);
  par('CEP', p.cep); par('Município', p.municipio_nome); par('Telefone', p.telefone); par('Dados atualizados em', (p.atualizado_em || '').replace('T', ' ').slice(0, 16));
  c.append(dl, h('p', { class: 'suave peq' }, 'Confira com o paciente. Se estiver tudo certo, confirme; se mudou algo, corrija.'),
    h('div', { class: 'acoes' },
      h('button', { class: 'btn pri', id: 'confirmar-pac', onclick: confirmarPaciente }, 'Está tudo certo ', h('kbd', {}, 'Enter')),
      h('button', { class: 'btn', onclick: () => { F.modoPac = 'editar'; desenharPaciente(); } }, 'Corrigir'),
      h('button', { class: 'btn', onclick: () => { F.modoPac = 'busca'; F.paciente = null; desenharPaciente(); focoInicial(); } }, 'Trocar paciente')));
  const b = $('#confirmar-pac'); if (b) b.focus();
}

function desenharBusca(c) {
  const lista = h('div', { id: 'resultados' });
  const info = h('div', { class: 'suave peq', id: 'info-busca', style: 'margin-top:8px' });
  const entrada = h('input', { id: 'busca-pac', type: 'text', autocomplete: 'off', placeholder: 'CPF, CNS, nome do paciente ou da mãe', value: F.termo || '' });
  const buscar = depois(async () => {
    const termo = entrada.value.trim();
    F.termo = termo;
    if (!termo) { limpar(lista); limpar(info); return; }
    if (!F.inicio) F.inicio = Date.now();
    const r = await ok('buscar_paciente', termo);
    if (!r) return;
    F.resultados = r.pacientes;
    limpar(lista);
    if (!r.pacientes.length) {
      limpar(info).append(`Nenhum paciente encontrado${r.total_base ? '' : ' (o cadastro está vazio)'}. `, h('button', { class: 'btn peq', onclick: () => novoPaciente(termo) }, 'Cadastrar novo paciente'));
      return;
    }
    limpar(info).append(`${r.pacientes.length} encontrado(s). Enter escolhe o primeiro.`);
    lista.append(h('div', { class: 'lista' }, r.pacientes.map((p, i) => h('div', { class: 'item' + (i === 0 ? ' sel' : ''), tabindex: 0, onclick: () => escolherPaciente(p.id), onkeydown: (e) => { if (e.key === 'Enter') escolherPaciente(p.id); } },
      h('div', {}, h('b', {}, p.nome), h('small', {}, `mãe: ${p.mae || '—'}`)), h('div', { class: 'dir' }, h('div', {}, `nasc. ${p.nascimento_br || '—'}`), h('div', {}, p.cpf_final ? `CPF …${p.cpf_final}` : ''), p.achado_por === 'mae' ? chip('achado pela mãe', 'warn') : null)))));
  }, 250);
  entrada.addEventListener('input', buscar);
  entrada.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') { e.preventDefault(); if (F.resultados && F.resultados.length) escolherPaciente(F.resultados[0].id); else if (entrada.value.trim()) novoPaciente(entrada.value.trim()); }
    if (e.key === 'Escape') { entrada.value = ''; buscar(); }
  });
  c.append(h('div', { class: 'busca' }, ico('i-lupa'), entrada), info, lista);
  if (F.termo) buscar();
}

async function escolherPaciente(id) {
  const r = await ok('obter_paciente', id);
  if (!r) return;
  F.paciente = r.paciente; F.modoPac = 'confirmar'; F.termo = '';
  desenharPaciente();
}
function novoPaciente(termo) {
  const d = apenasDigitos(termo);
  F.paciente = d.length >= 9 && d.length <= 11 ? { cpf: d.padStart(11, '0') } : { nome: /\d/.test(termo) ? '' : termo };
  F.modoPac = 'novo'; desenharPaciente();
}
async function confirmarPaciente() {
  if (F.paciente && F.paciente.id) await chamar('confirmar_paciente', F.paciente.id);
  F.modoPac = 'confirmado'; desenharPaciente(); desenharAtendimento(); agendarConferencia();
  const p = $('#proc-busca'); if (p && !F.proc) p.focus(); else { const d = $('#data-at'); if (d) d.focus(); }
}

function desenharFormPaciente(c) {
  const novo = F.modoPac === 'novo';
  const f = formPaciente(F.paciente || {});
  c.append(h('p', { class: 'suave peq' }, novo ? 'Paciente novo. Preencha uma vez e ele ficará salvo.' : 'Corrija o que for preciso.'), f.raiz,
    h('div', { class: 'acoes' },
      h('button', { class: 'btn pri', id: 'salvar-pac', onclick: async () => {
        const r = await chamar('salvar_paciente', f.ler());
        if (!r.ok) { f.mostrarErros(r.problemas && r.problemas.length ? r.problemas : [r.erro]); return; }
        F.paciente = r.paciente; F.modoPac = 'confirmado'; if (!F.inicio) F.inicio = Date.now();
        desenharPaciente(); desenharAtendimento(); agendarConferencia(); aviso(r.criado ? 'Paciente cadastrado.' : 'Dados do paciente atualizados.', 'ok');
      } }, 'Salvar paciente'),
      h('button', { class: 'btn', onclick: () => { F.modoPac = F.paciente && F.paciente.id ? 'confirmar' : 'busca'; if (!(F.paciente && F.paciente.id)) F.paciente = null; desenharPaciente(); focoInicial(); } }, 'Cancelar')));
  const primeiro = Object.values(f.entradas).find((e) => !e.value) || f.entradas.cpf; if (primeiro) primeiro.focus();
}

function desenharAtendimento() {
  const c = limpar($('#c-aten'));
  c.classList.toggle('off', F.modoPac !== 'confirmado');
  c.append(h('h2', {}, h('span', { class: 'num' }, '2'), 'Atendimento'));
  /* procedimento */
  const wrap = h('div', { class: 'sugwrap' });
  const caixa = h('input', { id: 'proc-busca', type: 'text', autocomplete: 'off', placeholder: 'Procedimento: nome da OCI ou código', value: F.proc ? `${F.proc.codigo} · ${F.proc.nome}` : '' });
  const sug = h('div', { class: 'sug', style: 'display:none' });
  let marcado = 0, itens = [];
  const mostrar = depois(async () => {
    const termo = F.proc && caixa.value.startsWith(F.proc.codigo) ? '' : caixa.value.trim();
    const r = await ok('procedimentos', termo);
    if (!r) return;
    itens = r.procedimentos; marcado = 0; limpar(sug);
    if (!itens.length) { sug.append(h('div', { class: 'item' }, 'Nada encontrado.')); }
    for (const [i, p] of itens.entries()) sug.append(h('div', { class: 'item' + (i === 0 ? ' sel' : ''), onmousedown: (e) => { e.preventDefault(); escolherProc(p.codigo); } }, h('b', {}, p.nome), h('small', {}, p.codigo + (p.oci ? ' · OCI' : '') + (p.recente ? ' · usado com frequência' : ''))));
    sug.style.display = 'block';
  }, 200);
  caixa.addEventListener('focus', () => { caixa.select(); mostrar(); });
  caixa.addEventListener('input', mostrar);
  caixa.addEventListener('blur', () => setTimeout(() => { sug.style.display = 'none'; if (F.proc) caixa.value = `${F.proc.codigo} · ${F.proc.nome}`; }, 150));
  caixa.addEventListener('keydown', (e) => {
    if (sug.style.display === 'none') return;
    const els = [...sug.querySelectorAll('.item')];
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') { e.preventDefault(); marcado = Math.max(0, Math.min(els.length - 1, marcado + (e.key === 'ArrowDown' ? 1 : -1))); els.forEach((x, i) => x.classList.toggle('sel', i === marcado)); }
    if (e.key === 'Enter' && itens[marcado]) { e.preventDefault(); escolherProc(itens[marcado].codigo); }
  });
  wrap.append(caixa, sug);
  c.append(campo('Procedimento (OCI)', wrap));
  /* programa de pagamento: só para os procedimentos em que o SIGTAP não diz qual série usar */
  if (F.pacote && (F.pacote.programas || []).length) {
    const escolha = h('select', { id: 'f-serie', value: F.serie || '', onchange: (e) => { F.serie = e.target.value; if (F.serie !== '9') F.fonte = ''; desenharAtendimento(); agendarConferencia(); } },
      h('option', { value: '' }, 'Escolha o programa…'), ...F.pacote.programas.map((o) => h('option', { value: o.serie }, o.rotulo)));
    c.append(campo('Programa de pagamento', escolha, 'Define a série do número da APAC.'));
    if (F.serie === '9') {
      const fonte = h('select', { id: 'f-fonte', value: F.fonte || '', onchange: (e) => { F.fonte = e.target.value; agendarConferencia(); } },
        h('option', { value: '' }, 'Escolha a fonte…'), ...F.pacote.fontes.map((o) => h('option', { value: o.codigo }, `${o.codigo} · ${o.rotulo}`)));
      c.append(campo('Fonte orçamentária', fonte, 'A série 9 exige o CPF do paciente (só indígena pode usar o CNS).'));
    }
  }
  /* secundários */
  if (F.pacote) {
    const bloco = h('div', { style: 'margin:14px 0' }, h('label', { class: 'suave peq' }, 'Procedimentos realizados (desmarque o que não foi feito)'));
    if (!F.sec.length) bloco.append(h('p', { class: 'suave peq' }, 'Este procedimento não tem secundários compatíveis.'));
    for (const s of F.sec) {
      const marca = h('input', { type: 'checkbox', checked: s.marcado ? true : null, onchange: (e) => { s.marcado = e.target.checked; agendarConferencia(); } });
      const qtd = h('input', { type: 'number', min: 1, max: Math.min(s.qtd_max || 99, 99), value: s.quantidade || 1, 'aria-label': 'Quantidade', onchange: (e) => { s.quantidade = Math.max(1, parseInt(e.target.value, 10) || 1); agendarConferencia(); } });
      bloco.append(h('label', { class: 'sec' }, marca, h('span', { class: 'nome' }, s.nome, h('small', {}, s.codigo + (s.qtd_max < 99 ? ` · máx. ${s.qtd_max}` : ''))), qtd));
    }
    c.append(bloco);
  }
  /* data, profissional, CID */
  const data = h('input', { id: 'data-at', type: 'text', inputmode: 'numeric', placeholder: 'dd/mm/aaaa', value: F.data, onchange: (e) => { F.data = e.target.value; agendarConferencia(); } });
  mascaraData(data); data.addEventListener('input', () => { F.data = data.value; agendarConferencia(); });
  const prof = h('select', { id: 'prof-at', value: F.profId, onchange: (e) => { F.profId = e.target.value; agendarConferencia(); } }, F.profs.map((p) => h('option', { value: String(p.id) }, `${p.nome} · CBO ${p.cbo}`)));
  prof.value = F.profId;
  /* CID: lista dos que o SIGTAP aceita neste procedimento; dá para escolher ou digitar */
  const aceitos = (F.pacote && F.pacote.cids) || [];
  const dicaCid = h('div', { class: 'dica' });
  const cid = h('input', { id: 'cid-at', type: 'text', maxlength: 4, autocomplete: 'off', list: aceitos.length ? 'cids-aceitos' : null, placeholder: aceitos.length ? 'escolha ou digite' : 'ex.: H40', value: F.cid,
    oninput: (e) => { F.cid = e.target.value.toUpperCase(); avisarCid(); agendarConferencia(); } });
  const avisarCid = () => {
    const digitado = (F.cid || '').trim();
    const nome = (aceitos.find((a) => a.codigo === digitado) || {}).nome;
    const fora = aceitos.length && digitado.length >= 3 && !aceitos.some((a) => a.codigo.startsWith(digitado));
    dicaCid.className = 'dica' + (fora ? ' alerta' : '');
    dicaCid.textContent = fora ? `${digitado} não está entre os ${aceitos.length} CIDs aceitos para este procedimento.`
      : nome ? nome : aceitos.length ? `${aceitos.length} CIDs aceitos neste procedimento. Escolha na lista ou digite.` : 'Preencha só se a regra exigir.';
  };
  avisarCid();
  const listaCid = aceitos.length ? h('datalist', { id: 'cids-aceitos' }, aceitos.map((a) => h('option', { value: a.codigo, label: a.nome }))) : null;
  c.append(h('div', { class: 'grade' }, campo('Data do atendimento', data), campo('Profissional', prof, null, true),
    h('div', { class: 'campo' }, h('label', {}, 'CID principal'), cid, listaCid, dicaCid)));
  c.append(h('div', { class: 'acoes' },
    h('button', { class: 'btn pri', id: 'salvar-ficha', onclick: () => salvarFicha(true) }, 'Salvar e próxima ', h('kbd', {}, 'Ctrl+Enter')),
    h('button', { class: 'btn', onclick: () => salvarFicha(false) }, 'Salvar como rascunho'),
    h('div', { class: 'esp' }),
    h('button', { class: 'btn', onclick: () => ir('nova') }, 'Cancelar')));
}

async function escolherProc(codigo) {
  const r = await ok('pacote', codigo);
  if (!r) return;
  F.proc = r.pacote.principal; F.pacote = r.pacote; F.sec = JSON.parse(JSON.stringify(r.pacote.secundarios)); F.serie = ''; F.fonte = '';
  desenharAtendimento(); agendarConferencia();
  const d = $('#data-at'); if (d) d.focus();
}

function entradaAtual() {
  return {
    paciente_id: F.paciente ? F.paciente.id : null, procedimento: F.proc ? F.proc.codigo : '', profissional_id: parseInt(F.profId, 10) || null,
    data: brParaIso(F.data), cid: F.cid, serie: F.serie || '', fonte_orcamentaria: F.fonte || '', competencia: S.est.competencia, secundarios: F.sec.map((s) => ({ codigo: s.codigo, quantidade: s.quantidade || 1, marcado: !!s.marcado })),
    segundos: F.inicio ? Math.round((Date.now() - F.inicio) / 1000) : 0,
  };
}

function agendarConferencia() { if (S.tela === 'nova' && F.modoPac === 'confirmado' && F.proc) { F.conferindo = true; desenharConferencia(); } conferirDepois(); }
const conferirDepois = depois(async () => {
  F.conferindo = false;
  if (S.tela !== 'nova' || F.modoPac !== 'confirmado' || !F.proc) { F.ultimaConf = null; desenharConferencia(); return; }
  const r = await chamar('conferir_ficha', entradaAtual(), F.fichaId);
  F.ultimaConf = r.ok ? r : { incompleta: true, faltam: [r.erro], ocorrencias: [], contagem: { erros: 0, avisos: 0 } };
  F.conferindo = false;
  desenharConferencia();
}, 500);

function desenharConferencia() {
  const c = $('#c-conf'); if (!c) return;
  limpar(c).append(h('h2', {}, 'Conferência'));
  const r = F.ultimaConf;
  if (F.conferindo) { c.append(h('p', { class: 'esp-conf' }, 'Conferindo as regras…')); if (!r) return; }
  if (!r) { c.append(h('p', { class: 'suave' }, 'Escolha o paciente e o procedimento. As regras do Conversor são conferidas aqui, enquanto você digita.')); return; }
  if (r.incompleta) { c.append(h('p', { class: 'suave peq' }, 'Falta preencher:'), ...r.faltam.map((t) => h('div', { class: 'item AVS' }, ico('i-alerta'), t))); return; }
  for (const t of r.avisos_numeracao || []) c.append(h('div', { class: 'item AVS' }, ico('i-alerta'), t));
  if (!r.contagem.erros) c.append(h('div', { class: 'ok' }, ico('i-ok'), r.contagem.avisos ? `Pronta para salvar (${r.contagem.avisos} aviso${r.contagem.avisos > 1 ? 's' : ''})` : 'Pronta para salvar'));
  else c.append(h('div', { class: 'aviso err' }, ico('i-alerta'), h('div', {}, `${r.contagem.erros} erro${r.contagem.erros > 1 ? 's' : ''} impedem de gerar o arquivo. Corrija para salvar como pronta.`)));
  for (const o of r.ocorrencias) c.append(h('div', { class: 'item ' + o.tipo }, ico('i-alerta'), h('div', {}, o.descricao, h('div', {}, h('code', {}, `${o.tipo === 'ERR' ? 'erro' : 'aviso'} ${o.codigo}`)))));
}

async function salvarFicha(pronta) {
  if (F.modoPac !== 'confirmado' || !F.proc) { aviso('Escolha o paciente e o procedimento antes de salvar.', 'err'); return; }
  const r = await chamar('salvar_ficha', entradaAtual(), F.fichaId, pronta);
  if (!r.ok) { aviso(r.erro, 'err'); if (r.problemas && r.problemas.length) { F.ultimaConf = { incompleta: true, faltam: r.problemas, ocorrencias: [], contagem: { erros: 0, avisos: 0 } }; desenharConferencia(); } return; }
  const ficha = r.ficha;
  if (ficha.estado === 'pronta') {
    aviso(`Ficha salva${ficha.numero_apac ? ' · Nº ' + ficha.numero_apac : ''}.`, 'ok');
    const editando = !!F.fichaId;
    if (editando) { ir('fichas'); return; }
    zerarFicha(true); desenharPaciente(); desenharAtendimento(); F.ultimaConf = null; desenharConferencia(); focoInicial();
  } else {
    F.fichaId = ficha.id; F.ultimaConf = { incompleta: false, faltam: [], ocorrencias: r.ocorrencias, contagem: r.contagem };
    aviso(r.aviso_numeracao || (pronta ? 'Há erros: a ficha ficou como rascunho. Corrija e salve de novo.' : 'Rascunho salvo.'), pronta ? 'err' : 'ok');
    desenharConferencia();
  }
}

document.addEventListener('keydown', (e) => {
  if (S.tela === 'nova' && (e.ctrlKey || e.metaKey) && e.key === 'Enter') { e.preventDefault(); salvarFicha(true); }
  if (S.tela === 'nova' && e.key === 'Enter' && F.modoPac === 'confirmar' && document.activeElement && document.activeElement.tagName !== 'BUTTON') { e.preventDefault(); confirmarPaciente(); }
});

/* ---------------------------------------------------------------- lista de fichas */

const ESTADOS = [['', 'Todas'], ['rascunho', 'Rascunhos'], ['pronta', 'Prontas'], ['enviada', 'Enviadas'], ['em_conferencia', 'Em conferência'], ['fechada', 'Fechadas']];
const FL = { estado: '', busca: '', setor: '' };

async function telaFichas(cont) {
  const dados = await ok('listar_fichas', FL.estado, S.est.competencia, FL.setor, FL.busca);
  if (!dados) return;
  const busca = h('input', { type: 'text', placeholder: 'Buscar por nome ou número da APAC', value: FL.busca, onkeydown: (e) => { if (e.key === 'Enter') { FL.busca = e.target.value.trim(); ir('fichas'); } } });
  cont.append(cabecalho('Fichas', `Competência ${compBr(S.est.competencia)}`));
  cont.append(h('div', { class: 'filtros' }, ESTADOS.map(([v, rot]) => h('button', { class: 'chip' + (FL.estado === v ? ' on' : ''), onclick: () => { FL.estado = v; ir('fichas'); } },
    rot + (v ? ` · ${dados.contagem[v] || 0}` : ''))), h('div', { style: 'flex:1;min-width:220px;max-width:360px;margin-left:auto' }, h('div', { class: 'campo' }, busca))));
  if (!dados.fichas.length) { cont.append(h('div', { class: 'card vazio' }, 'Nenhuma ficha encontrada.')); return; }
  const corpo = h('tbody');
  for (const f of dados.fichas) {
    const editavel = f.estado === 'rascunho' || f.estado === 'pronta';
    corpo.append(h('tr', {}, h('td', { class: 'mono' }, f.numero_apac || '—'), h('td', {}, f.paciente_nome), h('td', { class: 'n' }, f.procedimento), h('td', { class: 'n' }, dataBr(f.data)),
      S.eu.ve_todos ? h('td', {}, f.setor) : null, h('td', {}, chip(f.estado_rotulo, TOM_ESTADO[f.estado])), h('td', { class: 'n suave' }, f.segundos ? mmss(f.segundos) : ''),
      h('td', { class: 'r' }, h('div', { class: 'acoes', style: 'margin:0;justify-content:flex-end' },
        editavel ? h('button', { class: 'btn peq', onclick: async () => { const r = await ok('obter_ficha', f.id); if (r) { S.tela = 'nova'; await abrirNova(r.ficha); } } }, 'Editar') : h('button', { class: 'btn peq', onclick: () => verFicha(f.id) }, 'Ver'),
        editavel ? h('button', { class: 'btn peq perigo', onclick: () => descartar(f) }, 'Descartar') : null,
        !editavel && S.eu.reabre ? h('button', { class: 'btn peq', onclick: async () => { if (await ok('reabrir_ficha', f.id)) { aviso('Ficha reaberta para edição.', 'ok'); ir('fichas'); } } }, 'Reabrir') : null,
        S.eu.reabre && f.estado === 'enviada' ? h('button', { class: 'btn peq', onclick: async () => { if (await ok('mudar_estado_ficha', f.id, 'em_conferencia')) ir('fichas'); } }, 'Conferir') : null,
        S.eu.reabre && f.estado === 'em_conferencia' ? h('button', { class: 'btn peq pri', onclick: async () => { if (await ok('mudar_estado_ficha', f.id, 'fechada')) ir('fichas'); } }, 'Fechar') : null,
        h('button', { class: 'btn peq', onclick: () => historico(f.id) }, 'Histórico')))));
  }
  cont.append(h('div', { class: 'tabwrap' }, h('table', { class: 'tab' },
    h('thead', {}, h('tr', {}, h('th', {}, 'Nº APAC'), h('th', {}, 'Paciente'), h('th', {}, 'Procedimento'), h('th', {}, 'Data'), S.eu.ve_todos ? h('th', {}, 'Setor') : null, h('th', {}, 'Estado'), h('th', {}, 'Digitação'), h('th', {}, ''))), corpo)));
}
async function abrirNova(ficha) { const cont = limpar($('#conteudo')); for (const a of document.querySelectorAll('.nav a')) a.classList.toggle('on', a.id === 'nav-nova'); await telaNova(cont, ficha); }
async function descartar(f) {
  if (!window.confirm(`Descartar a ficha de ${f.paciente_nome}? O número ${f.numero_apac || ''} volta para o estoque.`)) return;
  if (await ok('descartar_ficha', f.id)) { aviso('Ficha descartada.', 'ok'); ir('fichas'); }
}
async function verFicha(id) {
  const r = await ok('obter_ficha', id); if (!r) return;
  const f = r.ficha, l = f.linha || {};
  const dl = h('dl', { class: 'dados' });
  for (const [rot, val] of [['Nº APAC', f.numero_apac], ['Estado', f.estado_rotulo], ['Paciente', l.Nome_Paciente], ['Procedimento', l.Cod_Procedimento], ['Data', dataBr((f.entrada || {}).data)], ['Competência', compBr(f.competencia)], ['Setor', f.setor], ['Criada por', f.criado_por], ['Atualizada em', (f.atualizado_em || '').replace('T', ' ')]]) dl.append(h('div', {}, h('dt', {}, rot), h('dd', {}, val || '—')));
  const m = modal('Ficha enviada', h('div', {}, dl, h('p', { class: 'suave peq' }, 'Esta ficha já foi enviada e não pode ser editada. O analista pode reabri-la.')), h('button', { class: 'btn', onclick: () => m.remove() }, 'Fechar'));
}
async function historico(id) {
  const r = await ok('historico_ficha', id); if (!r) return;
  const corpo = h('div', {}, r.historico.length ? h('div', { class: 'tabwrap' }, h('table', { class: 'tab' }, h('thead', {}, h('tr', {}, h('th', {}, 'Quando'), h('th', {}, 'Quem'), h('th', {}, 'O quê'))),
    h('tbody', {}, r.historico.map((e) => h('tr', {}, h('td', { class: 'n' }, e.quando.replace('T', ' ')), h('td', {}, e.usuario), h('td', {}, e.acao)))))) : h('p', { class: 'suave' }, 'Sem registros.'));
  const m = modal('Histórico da ficha', corpo, h('button', { class: 'btn', onclick: () => m.remove() }, 'Fechar'));
}

/* ---------------------------------------------------------------- gerar arquivos */

/* a mesma mensagem em várias APACs aparece uma vez só, com a lista dos números */
function listaOcorrencias(lista) {
  const grupos = new Map();
  for (const o of lista) {
    const g = grupos.get(o.tipo + o.descricao) || { tipo: o.tipo, descricao: o.descricao, apacs: [] };
    if (o.apac && !g.apacs.includes(o.apac)) g.apacs.push(o.apac);
    grupos.set(o.tipo + o.descricao, g);
  }
  const ordenados = [...grupos.values()].sort((a, b) => (a.tipo !== 'ERR') - (b.tipo !== 'ERR'));
  return h('div', { class: 'conf' }, ordenados.map((g) => h('div', { class: 'item ' + g.tipo }, ico('i-alerta'), h('div', {}, g.descricao,
    h('div', {}, h('code', {}, g.apacs.length ? `${g.tipo === 'ERR' ? 'erro' : 'aviso'} em ${g.apacs.length} APAC${g.apacs.length > 1 ? 's' : ''}: ${g.apacs.slice(0, 3).join(', ')}${g.apacs.length > 3 ? '…' : ''}` : (g.tipo === 'ERR' ? 'erro' : 'aviso')))))));
}

async function telaGerar(cont) {
  const rs = await ok('setores'); if (!rs) return;
  const setor = h('select', { id: 'g-setor' }, rs.setores.map((s) => h('option', { value: s }, s)));
  if (S.eu.setor) setor.value = S.eu.setor;
  const txt = h('input', { type: 'checkbox', checked: true, id: 'g-txt' }), pdf = h('input', { type: 'checkbox', checked: true, id: 'g-pdf' });
  const area = h('div', { id: 'g-area' });
  const conferir = async () => {
    limpar(area).append(h('p', { class: 'suave' }, 'Conferindo…'));
    const r = await ok('conferir_lote', setor.value, S.est.competencia); if (!r) { limpar(area); return; }
    limpar(area);
    if (!r.fichas) { area.append(caixaAviso('info', 'Não há fichas prontas neste setor e competência.')); return; }
    area.append(h('p', {}, h('b', {}, `${r.fichas} ficha(s) pronta(s)`), ` · ${r.contagem.erros} erro(s) · ${r.contagem.avisos} aviso(s)`));
    if (r.contagem.erros) area.append(caixaAviso('err', 'Há erros bloqueantes. Abra as fichas com erro e corrija antes de gerar.'));
    area.append(listaOcorrencias(r.ocorrencias));
    area.append(h('div', { class: 'acoes' }, h('button', { class: 'btn pri', id: 'g-gerar', disabled: r.contagem.erros ? true : null, onclick: gerar }, ico('i-gerar'), 'Gerar arquivos')));
  };
  const gerar = async () => {
    const b = $('#g-gerar'); b.disabled = true; b.textContent = 'Gerando…';
    const r = await chamar('gerar_arquivos', setor.value, S.est.competencia, txt.checked, pdf.checked);
    if (!r.ok) { aviso(r.erro, 'err'); if (r.ocorrencias) limpar(area).append(listaOcorrencias(r.ocorrencias)); else conferir(); return; }
    if (r.cancelado) { conferir(); return; }
    limpar(area).append(caixaAviso('ok', h('div', {}, h('b', {}, `${r.total} ficha(s) enviada(s)`), r.txt ? h('div', {}, 'TXT: ', arq(r.txt)) : null, h('div', {}, 'Excel: ', arq(r.excel)),
      r.fichas_pdf ? h('div', {}, 'Fichas (PDF): ', arq(r.fichas_pdf)) : null, r.aviso_remessa ? h('div', { class: 'suave' }, 'Aviso: histórico de remessa não registrado (' + r.aviso_remessa + ').') : null)));
    aviso('Arquivos gerados.', 'ok');
  };
  setor.addEventListener('change', conferir);
  cont.append(cabecalho('Gerar arquivos', `Competência ${compBr(S.est.competencia)}. O TXT, o Excel atualizado e as fichas em PDF saem das fichas prontas.`));
  cont.append(h('div', { class: 'card' }, h('div', { class: 'grade' }, S.eu.ve_todos ? campo('Setor', setor) : h('div', { style: 'display:none' }, setor),
    h('div', { class: 'campo' }, h('label', {}, 'O que gerar'), h('div', { class: 'opcoes' }, h('label', {}, txt, 'TXT fiscal'), h('label', {}, pdf, 'Fichas em PDF (um arquivo)')))), area));
  const lotes = await ok('lotes');
  if (lotes && lotes.lotes.length) cont.append(h('div', { class: 'card' }, h('h2', {}, 'Lotes já gerados'), h('div', { class: 'tabwrap' }, h('table', { class: 'tab' },
    h('thead', {}, h('tr', {}, h('th', {}, '#'), h('th', {}, 'Setor'), h('th', {}, 'Competência'), h('th', {}, 'Fichas'), h('th', {}, 'Quando'))),
    h('tbody', {}, lotes.lotes.map((l) => h('tr', {}, h('td', {}, l.id), h('td', {}, l.setor), h('td', {}, compBr(l.competencia)), h('td', {}, l.total), h('td', { class: 'n' }, l.criado_em.replace('T', ' ')))))))));
  await conferir();
}

/* ---------------------------------------------------------------- Conversor Excel (planilha para TXT), só no navegador */

const CV = { est: null, resultado: null, ocupado: false };
const EXT_EXCEL = /\.(xlsx|xlsm|xls)$/i;

async function telaConversor(cont) {
  CV.resultado = null;
  const r = await ok('conversor_estado'); if (!r) return;
  CV.est = r;
  desenharConversor(cont);
}

function redesenharConversor() { const c = $('#conteudo'); if (c && S.tela === 'conversor') desenharConversor(c); }
async function conversorChamar(nome, ...args) {
  if (CV.ocupado) return null;
  CV.ocupado = true;
  try {
    const r = await ok(nome, ...args);
    if (r && r.arquivo !== undefined && r.configuracao) CV.est = r;
    return r;
  } finally { CV.ocupado = false; }
}
async function conversorEnviarPlanilha(arquivo) {
  const itens = await enviarArquivos([arquivo]); if (!itens) return;
  CV.resultado = null;
  aviso('Conferindo a planilha…');
  const r = await conversorChamar('conversor_planilha', itens[0].caminho);
  if (r) redesenharConversor();
}
async function conversorEnviarNumeros(arquivos) {
  const itens = await enviarArquivos(arquivos); if (!itens) return;
  CV.resultado = null;
  const r = await conversorChamar('conversor_numeros_adicionar', itens.map((i) => i.caminho));
  if (r) { aviso(`Lista de numerações: ${r.numeracao.total} número(s).`, r.numeracao.total ? 'ok' : 'err'); redesenharConversor(); }
}
/* o que foi solto (ou escolhido): planilha Excel e/ou TXT de numerações; as numerações entram antes, para a planilha já ser conferida com elas */
async function conversorReceber(arquivos) {
  const txt = arquivos.filter((a) => /\.txt$/i.test(a.name)), excel = arquivos.filter((a) => EXT_EXCEL.test(a.name));
  const outros = arquivos.length - txt.length - excel.length;
  if (outros) aviso(`${outros} arquivo(s) que não são Excel nem TXT foram ignorados.`, 'warn');
  if (txt.length) await conversorEnviarNumeros(txt);
  if (excel.length) await conversorEnviarPlanilha(excel[0]);
  if (!txt.length && !excel.length) aviso('Solte a planilha Excel (.xlsx, .xlsm ou .xls) e, se quiser, os TXT das numerações.', 'warn');
}

function desenharConversor(cont) {
  const e = CV.est;
  limpar(cont);
  cont.append(cabecalho('Conversor Excel', 'Envie a planilha Excel e o programa confere, gera o TXT fiscal, o comprovante e as fichas em PDF, como o Penna Conversor.'));
  if (!e.configuracao.ok) cont.append(caixaAviso('err', h('div', {}, h('b', {}, 'A configuração do estabelecimento do servidor não está pronta. Nada será gerado.'),
    ...e.configuracao.problemas.map((p) => h('div', {}, '• ' + p)), h('div', { class: 'suave' }, 'O administrador do servidor corrige o arquivo config/penna_config.json e reinicia o site.'))));
  cont.append(h('div', { class: 'solte', id: 'conv-solte', tabindex: 0, role: 'button', style: 'cursor:pointer',
    onclick: async () => { const a = await escolherArquivos('.xlsx,.xlsm,.xls,.txt', true); if (a.length) await conversorReceber(a); },
    onkeydown: (ev) => { if (ev.key === 'Enter') ev.currentTarget.click(); } }, ico('i-mais'),
  h('span', {}, e.arquivo ? `Planilha: ${e.arquivo}. Solte outra para trocar.` : 'Arraste aqui a planilha Excel (ou clique para escolher)'),
  h('small', {}, 'Também aceita os TXT das numerações de APAC, juntos ou depois.')));
  if (e.arquivo && e.prontuario) { conversorProntuario(cont, e); return; }
  if (e.arquivo && e.conferencia) conversorConferencia(cont, e);
  conversorNumeracao(cont, e);
  if (e.arquivo && e.conferencia) conversorGerar(cont, e);
  if (CV.resultado) conversorResultado(cont, CV.resultado);
}

function conversorProntuario(cont, e) {
  const p = e.prontuarios || { pacientes: 0, total: 0, ocultos: 0, limite: 200 };
  cont.append(h('div', { class: 'card' }, h('h2', {}, 'Planilha de prontuário'),
    h('p', {}, h('b', {}, `${p.pacientes} paciente(s) visíveis`), ` na aba LISTAGEM, de ${p.total}. O filtro do Excel esconde ${p.ocultos}.`),
    p.pacientes ? null : caixaAviso('err', 'Nenhum paciente visível. Aplique o filtro no Excel, salve e envie de novo.'),
    h('div', { class: 'acoes' }, h('button', { class: 'btn pri', id: 'conv-prontuarios', disabled: p.pacientes ? null : true, onclick: async () => {
      let r = await conversorChamar('conversor_prontuarios', false); if (!r) return;
      if (r.confirmar) {
        if (!window.confirm(`A LISTAGEM tem ${r.pacientes} pacientes visíveis, o que parece a lista inteira.\n\nSe você queria só alguns, aplique o filtro no Excel, salve e envie de novo.\n\nGerar ${r.pacientes} prontuários mesmo assim?`)) return;
        r = await conversorChamar('conversor_prontuarios', true); if (!r) return;
      }
      CV.resultado = { prontuarios: r }; aviso('Prontuários gerados.', 'ok'); redesenharConversor();
    } }, ico('i-gerar'), 'Gerar prontuários'))));
  if (CV.resultado) conversorResultado(cont, CV.resultado);
}

function conversorConferencia(cont, e) {
  const c = e.conferencia, s = e.sigtap;
  const escolha = h('select', { id: 'conv-sigtap', 'aria-label': 'Base SIGTAP' }, h('option', { value: '' }, 'Automático (o mês da planilha)'),
    ...s.em_cache.map((m) => h('option', { value: m }, compBr(m))));
  escolha.value = s.escolha || '';
  escolha.addEventListener('change', async () => { const r = await conversorChamar('conversor_sigtap', escolha.value); if (r) redesenharConversor(); });
  cont.append(h('div', { class: 'card' }, h('h2', {}, 'Conferência'),
    h('div', { class: 'filtros' }, chip(`Competência ${compBr(c.competencia)}${c.extensao ? ' · ' + c.extensao.slice(1) : ''}`, 'acc'), chip(`${c.linhas} linha(s)`),
      chip(`${c.erros} erro(s)`, c.erros ? 'err' : 'ok'), chip(`${c.avisos} aviso(s)`, c.avisos ? 'warn' : '')),
    c.erros ? caixaAviso('err', 'Consistência reprovada. Corrija a planilha no Excel e envie de novo: nenhum arquivo é gerado enquanto houver erro.')
      : caixaAviso('ok', c.avisos ? 'Planilha pronta: sem erros bloqueantes; os avisos não impedem a geração.' : 'Planilha pronta: consistência sem erros.'),
    c.regras_desativadas ? caixaAviso('warn', c.regras_desativadas.split('\n').map((l) => h('div', {}, l))) : null,
    c.ocorrencias.length ? listaOcorrencias(c.ocorrencias) : null,
    h('div', { class: 'grade' }, campo('Base SIGTAP', escolha, 'Automático usa a base do mês da planilha, se já foi baixada.')),
    s.faltando ? caixaAviso('info', h('div', {}, `A base SIGTAP de ${compBr(s.faltando)} ainda não foi baixada neste servidor; sem ela algumas regras ficam desativadas.`,
      h('div', { class: 'acoes' }, h('button', { class: 'btn', id: 'conv-baixar-sigtap', onclick: async (ev) => {
        ev.currentTarget.textContent = 'Baixando do DATASUS… pode levar alguns minutos'; ev.currentTarget.disabled = true;
        const r = await conversorChamar('conversor_sigtap_baixar', s.faltando); if (r) aviso('Base SIGTAP baixada. Planilha conferida de novo.', 'ok');
        redesenharConversor(); } }, `Baixar a base de ${compBr(s.faltando)}`)))) : null));
}

function conversorNumeracao(cont, e) {
  const n = e.numeracao;
  const botoes = [h('button', { class: 'btn', id: 'conv-numeros', onclick: async () => { const a = await escolherArquivos('.txt', true); if (a.length) await conversorEnviarNumeros(a); } }, n.total ? 'Adicionar mais TXT' : 'Carregar TXT de numerações')];
  if (n.total) botoes.push(h('button', { class: 'btn', id: 'conv-numeros-remover', onclick: async () => { const r = await conversorChamar('conversor_numeros_remover'); if (r) redesenharConversor(); } }, 'Remover a lista'));
  const baixar = (quais, rotulo) => h('button', { class: 'btn', onclick: async () => { const r = await conversorChamar('conversor_numeros_baixar', quais); if (r) { baixarLink(r.url); aviso(`${rotulo}: arquivo salvo.`, 'ok'); } } }, rotulo);
  if (n.pode_baixar) botoes.push(baixar('excel', 'Baixar Excel numerado'));
  if (n.total) botoes.push(baixar('sobras', 'Baixar números que sobraram'), baixar('usados', 'Baixar números usados'));
  cont.append(h('div', { class: 'card' }, h('h2', {}, 'Numerações de APAC'),
    n.total ? h('div', {}, h('div', { class: 'filtros' }, ...n.por_tipo.map((t) => chip(`${t.livres} de ${t.rotulo}`, 'acc'))),
      n.resumo ? h('p', {}, n.resumo) : null, ...n.avisos.map((a) => caixaAviso('warn', a)), ...n.avisos_da_distribuicao.map((a) => caixaAviso('warn', a)),
      ...n.faltam.map((f) => caixaAviso('err', `Faltam números de ${f.rotulo} para ${f.linhas} linha(s). Carregue um TXT com mais números.`)))
      : h('p', { class: 'suave' }, 'Só é preciso quando a planilha vem sem o Numero_Apac: o programa distribui os números da lista pelas linhas.'),
    h('div', { class: 'acoes' }, ...botoes)));
}

function conversorGerar(cont, e) {
  const c = e.conferencia;
  const txt = h('input', { type: 'checkbox', checked: true, id: 'conv-txt' }), pdf = h('input', { type: 'checkbox', id: 'conv-pdf' });
  cont.append(h('div', { class: 'card' }, h('h2', {}, 'O que gerar'),
    h('div', { class: 'opcoes' }, h('label', {}, txt, 'TXT fiscal'), h('label', {}, pdf, 'Fichas em PDF (um arquivo)')),
    h('div', { class: 'acoes' }, h('button', { class: 'btn pri', id: 'conv-gerar', disabled: c.erros || !e.configuracao.ok ? true : null, onclick: async (ev) => {
      const b = ev.currentTarget; b.disabled = true; b.textContent = 'Gerando…';
      const r = await conversorChamar('conversor_gerar', txt.checked, pdf.checked);
      if (!r) { redesenharConversor(); return; }
      CV.est = { ...CV.est, conferencia: r.conferencia, numeracao: r.numeracao };
      if (r.reprovada) aviso('Consistência reprovada: nenhum arquivo foi gerado.', 'err');
      else { CV.resultado = { gerado: r }; aviso('Arquivos gerados.', 'ok'); }
      redesenharConversor(); } }, ico('i-gerar'), 'Gerar arquivos'))));
}

function conversorResultado(cont, res) {
  if (res.prontuarios) {
    cont.append(caixaAviso('ok', h('div', {}, h('b', {}, `${res.prontuarios.quantidade} prontuário(s), duas páginas cada`), h('div', {}, 'PDF: ', arq(res.prontuarios.url)))));
    return;
  }
  const r = res.gerado;
  cont.append(caixaAviso('ok', h('div', {}, h('b', {}, 'Exportação concluída'),
    r.txt ? h('div', {}, 'TXT: ', arq(r.txt)) : null, r.comprovante ? h('div', {}, 'Comprovante: ', arq(r.comprovante)) : null,
    r.demonstrativo ? h('div', {}, 'Demonstrativo: ', arq(r.demonstrativo)) : null,
    r.fichas ? h('div', {}, `Fichas (PDF, ${r.total_fichas}): `, arq(r.fichas)) : null,
    r.aviso_remessa ? h('div', { class: 'suave' }, 'Aviso: histórico de remessa não registrado (' + r.aviso_remessa + ').') : null,
    r.aviso_controle ? h('div', { class: 'suave' }, r.aviso_controle) : null,
    r.conferencia.avisos ? h('div', { class: 'suave' }, `${r.conferencia.avisos} aviso(s) da conferência seguiram junto.`) : null)));
}

/* ---------------------------------------------------------------- numerações de APAC (estoque por mês) */

const NUM = { mes: '' };

async function telaNumeros(cont) {
  const r = await ok('numeros_resumo', NUM.mes || ''); if (!r) return;
  NUM.mes = r.competencia;
  const sit = r.situacao;
  cont.append(cabecalho('Numerações APAC', 'Os números ficam separados por mês. A ficha usa só os números do mês dela.',
    r.pode_importar ? h('button', { class: 'btn pri', id: 'num-importar', onclick: importarNumeros }, ico('i-mais'), 'Importar TXT') : null));
  if (r.pode_importar) cont.append(h('div', { class: 'solte', id: 'num-solte' }, ico('i-mais'),
    h('span', {}, 'Arraste aqui os TXT das numerações (pode soltar vários de uma vez)'), h('small', {}, 'Antes de importar, você confere a prévia de cada arquivo.')));
  const meses = r.meses.slice();
  if (!meses.some((m) => m.competencia === r.competencia)) meses.unshift({ competencia: r.competencia, livres: 0 });
  cont.append(h('div', { class: 'filtros', id: 'num-meses' }, ...meses.map((m) => h('button', { class: 'chip' + (m.competencia === r.competencia ? ' on' : ''),
    onclick: () => { NUM.mes = m.competencia; ir('numeros'); } }, `${compBr(m.competencia)} · ${m.livres} livres`))));
  for (const m of sit.mensagens) cont.append(caixaAviso('warn', m));
  if (!sit.tipos.length) cont.append(h('div', { class: 'card vazio' }, `Nenhum número importado para ${compBr(r.competencia)}.`));
  else cont.append(h('div', { class: 'card' }, h('h2', {}, `Números de ${compBr(r.competencia)}`), h('div', { class: 'tabwrap' }, h('table', { class: 'tab' },
    h('thead', {}, h('tr', {}, ['Tipo', 'Livres', 'Reservados', 'Enviados', 'Já usados', 'Situação'].map((t, i) => h('th', { class: i && i < 5 ? 'r' : '' }, t)))),
    h('tbody', {}, sit.tipos.map((t) => h('tr', {}, h('td', {}, t.rotulo),
      h('td', { class: 'r n' }, `${t.livres}/${t.importados}`, h('div', { class: 'barra' }, h('i', { class: t.alerta ? 'alerta' : '', style: `width:${t.importados ? Math.round(100 * t.livres / t.importados) : 0}%` }))),
      h('td', { class: 'r n' }, t.reservados), h('td', { class: 'r n' }, t.enviados), h('td', { class: 'r n' }, t.usados_fora),
      h('td', {}, !t.entregue ? chip('só guardado') : t.alerta ? chip('estoque baixo', 'warn') : chip('em uso', 'ok')))))))));
  if (sit.setores.length) cont.append(h('div', { class: 'card' }, h('h2', {}, 'Consumo por setor'), h('div', { class: 'tabwrap' }, h('table', { class: 'tab' },
    h('thead', {}, h('tr', {}, h('th', {}, 'Setor'), h('th', { class: 'r' }, 'Reservados'), h('th', { class: 'r' }, 'Enviados'), h('th', { class: 'r' }, 'Total'))),
    h('tbody', {}, sit.setores.map((x) => h('tr', {}, h('td', {}, x.setor), h('td', { class: 'r n' }, x.reservados), h('td', { class: 'r n' }, x.enviados), h('td', { class: 'r n' }, x.total))))))));
  if (r.pode_importar && sit.tipos.length) cont.append(h('div', { class: 'acoes' },
    h('button', { class: 'btn', id: 'num-sobras', onclick: () => baixarNumeros(r.competencia, 'sobras') }, 'Baixar números que sobraram'),
    h('button', { class: 'btn', id: 'num-usados', onclick: () => baixarNumeros(r.competencia, 'usados') }, 'Baixar números usados')));
}

async function baixarNumeros(mes, quais) {
  const x = await ok('numeros_baixar', mes, quais);
  if (x && !x.cancelado) { if (x.url) baixarLink(x.url); aviso(`${x.total} número(s) salvo(s) em ${x.arquivo}.`, 'ok'); }
}

async function previaDosEnviados(arquivos) {
  const itens = await enviarArquivos(arquivos); if (!itens) return;
  const n = await ok('numeros_previa', itens); if (n) mostrarPreviaNumeros(itens, n.previa);
}
async function importarNumeros() {
  if (WEB) { const arquivos = await escolherArquivos('.txt', true); if (arquivos.length) await previaDosEnviados(arquivos); return; }
  const r = await ok('numeros_escolher'); if (!r || r.cancelado) return;
  mostrarPreviaNumeros(r.itens, r.previa);
}

/* arraste: o Python entrega os caminhos dos arquivos soltos na janela (a página sozinha não os enxerga) */
window.soltouArquivos = async (caminhos) => {
  const alvo = $('#num-solte'); if (alvo) alvo.classList.remove('sobre');
  if (!S.eu) return;
  if (S.tela !== 'numeros' || !alvo) { aviso('Para importar numerações, abra a tela Numerações (analista ou administrador).', 'warn'); return; }
  if (!caminhos.length) { aviso('Não consegui ler o arquivo solto. Use o botão Importar TXT.', 'warn'); return; }
  const txt = caminhos.filter((c) => /\.txt$/i.test(c));
  if (!txt.length) { aviso('Solte arquivos .txt com as numerações.', 'warn'); return; }
  if (txt.length < caminhos.length) aviso(`${caminhos.length - txt.length} arquivo(s) que não são .txt foram ignorados.`, 'warn');
  const itens = txt.map((caminho) => ({ caminho }));
  const n = await ok('numeros_previa', itens); if (n) mostrarPreviaNumeros(itens, n.previa);
};
async function soltouNoNavegador(arquivos) {
  if (!S.eu) return;
  if (S.tela === 'conversor' && $('#conv-solte')) { await conversorReceber(arquivos); return; }
  if (S.tela !== 'numeros' || !$('#num-solte')) { aviso('Para importar numerações, abra a tela Numerações (analista ou administrador).', 'warn'); return; }
  const txt = arquivos.filter((a) => /\.txt$/i.test(a.name));
  if (!txt.length) { aviso('Solte arquivos .txt com as numerações.', 'warn'); return; }
  if (txt.length < arquivos.length) aviso(`${arquivos.length - txt.length} arquivo(s) que não são .txt foram ignorados.`, 'warn');
  await previaDosEnviados(txt);
}
(() => {
  let dentro = 0;
  const marcar = (ligado) => { const a = $('#num-solte') || $('#conv-solte'); if (a) a.classList.toggle('sobre', ligado); };
  const temArquivo = (e) => e.dataTransfer && Array.from(e.dataTransfer.types || []).includes('Files');
  document.addEventListener('dragenter', (e) => { if (temArquivo(e)) { dentro++; marcar(true); } });
  document.addEventListener('dragleave', (e) => { if (temArquivo(e)) { dentro = Math.max(0, dentro - 1); if (!dentro) marcar(false); } });
  document.addEventListener('dragover', (e) => { if (temArquivo(e)) e.preventDefault(); });
  document.addEventListener('drop', (e) => { dentro = 0; marcar(false); if (WEB && temArquivo(e)) { e.preventDefault(); soltouNoNavegador([...e.dataTransfer.files]); } });
})();

function mostrarPreviaNumeros(itens, previa) {
  const corpo = h('div', {});
  const fundo = modal('Importar numerações', corpo, null);
  previa.forEach((p, i) => {
    const caixa = h('div', { class: 'card', style: 'margin-bottom:12px' },
      h('h2', {}, p.arquivo), h('p', { class: 'suave peq' }, `${p.titulo || 'Arquivo sem cabeçalho'}${p.mes ? ' · ' + compBr(p.mes) : ''} · ${p.lidos} número(s) · ${p.novos} novo(s)${p.existentes ? ' · ' + p.existentes + ' já existiam' : ''}`),
      p.ja_utilizado ? caixaAviso('info', 'O nome diz que esta lista já foi utilizada: os números ficam guardados como usados, sem serem entregues.') : null,
      p.por_tipo.length ? h('div', { class: 'filtros' }, ...p.por_tipo.map((t) => chip(`${t.total} de ${t.rotulo}`, 'acc'))) : null,
      ...p.avisos.map((a) => caixaAviso('warn', a)),
      p.motivo ? caixaAviso('err', p.motivo) : null);
    if (!p.mes) {
      const entrada = h('input', { type: 'month', 'aria-label': 'Mês dos números', onchange: async (e) => {
        itens[i].mes = apenasDigitos(e.target.value); fundo.remove(); const n = await ok('numeros_previa', itens); if (n) mostrarPreviaNumeros(itens, n.previa); } });
      caixa.append(campo('Mês dos números', entrada, 'O arquivo não traz o mês no cabeçalho.'));
    }
    corpo.append(caixa);
  });
  const podeImportar = previa.length && previa.every((p) => !p.motivo) && previa.some((p) => p.importavel);
  corpo.append(h('div', { class: 'acoes' }, h('span', { class: 'esp' }),
    h('button', { class: 'btn', onclick: () => fundo.remove() }, 'Cancelar'),
    h('button', { class: 'btn pri', id: 'num-confirmar', disabled: podeImportar ? null : true, onclick: async () => {
      const x = await ok('numeros_importar', itens); if (!x) return;
      fundo.remove(); aviso(`${x.total} número(s) importado(s).`, 'ok');
      const primeiro = x.importacoes.find((g) => g.inseridos); if (primeiro) NUM.mes = primeiro.mes; ir('numeros'); } }, 'Importar')));
}

/* ---------------------------------------------------------------- profissionais */

async function telaProfissionais(cont) {
  const r = await ok('profissionais', true); if (!r) return;
  cont.append(cabecalho('Profissionais', 'Quem executa e solicita os procedimentos. O CBO vai em cada linha do TXT.',
    WEB ? h('button', { class: 'btn', id: 'imp-prof', onclick: importarProfissionais }, 'Importar do Excel') : null,
    h('button', { class: 'btn pri', onclick: () => formProfissional() }, ico('i-mais'), 'Novo profissional')));
  if (!r.profissionais.length) { cont.append(h('div', { class: 'card vazio' }, 'Nenhum profissional cadastrado.')); return; }
  cont.append(h('div', { class: 'tabwrap' }, h('table', { class: 'tab' }, h('thead', {}, h('tr', {}, ['Nome', 'CBO', 'CNS', 'CNES', 'Situação', ''].map((t) => h('th', {}, t)))),
    h('tbody', {}, r.profissionais.map((p) => h('tr', {}, h('td', {}, p.nome), h('td', { class: 'n' }, p.cbo), h('td', { class: 'n' }, p.cns), h('td', { class: 'n' }, p.cnes), h('td', {}, chip(p.ativo ? 'ativo' : 'inativo', p.ativo ? 'ok' : '')),
      h('td', { class: 'r' }, h('div', { class: 'acoes', style: 'margin:0;justify-content:flex-end' }, h('button', { class: 'btn peq', onclick: () => formProfissional(p) }, 'Editar'),
        h('button', { class: 'btn peq', onclick: async () => { if (await ok('ativar_profissional', p.id, !p.ativo)) ir('profissionais'); } }, p.ativo ? 'Desativar' : 'Ativar')))))))));
}
async function importarProfissionais() {
  const arquivos = await escolherArquivos('.xlsx,.xlsm,.xls', false); if (!arquivos.length) return;
  const itens = await enviarArquivos(arquivos); if (!itens) return;
  const codigo = itens[0].caminho, r = await chamar('importar_profissionais', codigo, true);
  if (!r.ok) { aviso(r.erro, 'err'); return; }
  const mostrar = (x, rotuloNovos) => { const dl = h('dl', { class: 'dados' });
    for (const [rot, v] of [['Linhas lidas', x.linhas], [rotuloNovos, x.novos], ['Já cadastrados (atualizados)', x.atualizados], ['Mesmo profissional em várias linhas', x.repetidos_unidos], ['Sem CBO (não entram)', x.sem_cbo],
      ['Sem nome (não entram)', x.sem_nome], ['CNS inválido (removido)', x.cns_invalido_removido], ['CPF inválido (removido)', x.cpf_invalido_removido], ['Médico solicitante diferente (sem CBO, não entra)', x.solicitantes_diferentes]]) dl.append(h('div', {}, h('dt', {}, rot), h('dd', { class: 'n' }, v)));
    return dl; };
  const m = modal(`Prévia da importação de ${r.arquivo}`, h('div', {}, h('p', { class: 'suave peq', style: 'margin-bottom:10px' }, 'Nada foi gravado ainda. Confira os números e, se estiverem certos, grave.'), mostrar(r.relatorio, 'Profissionais novos')),
    [h('button', { class: 'btn pri', id: 'imp-prof-gravar', onclick: async () => {
      m.remove(); const g = await chamar('importar_profissionais', codigo, false);
      if (!g.ok) { aviso(g.erro, 'err'); return; }
      const f = modal(`Importação de ${g.arquivo}`, h('div', {}, mostrar(g.relatorio, 'Profissionais novos')), h('button', { class: 'btn pri', onclick: () => { f.remove(); ir('profissionais'); } }, 'Fechar')); } }, 'Gravar no banco'),
     h('button', { class: 'btn', onclick: () => m.remove() }, 'Cancelar')]);
}
function formProfissional(p) {
  p = p || {};
  const e = {}; const g = h('div', { class: 'grade' });
  for (const [k, rot, larg] of [['nome', 'Nome', true], ['cbo', 'CBO (6 dígitos)'], ['cns', 'CNS'], ['cpf', 'CPF'], ['cnes', 'CNES (7 dígitos)'], ['equipe', 'Equipe (INE)'], ['area', 'Área da equipe']]) { e[k] = h('input', { type: 'text', value: p[k] || '' }); g.append(campo(rot, e[k], null, larg)); }
  const m = modal(p.id ? 'Editar profissional' : 'Novo profissional', g, [h('button', { class: 'btn pri', onclick: async () => {
    const d = {}; for (const k of Object.keys(e)) d[k] = e[k].value;
    if (await ok('salvar_profissional', d, p.id || null)) { m.remove(); aviso('Profissional salvo.', 'ok'); ir('profissionais'); } } }, 'Salvar'), h('button', { class: 'btn', onclick: () => m.remove() }, 'Cancelar')]);
}

/* ---------------------------------------------------------------- pacientes */

async function telaPacientes(cont) {
  const lista = h('div'); const info = h('p', { class: 'suave peq' });
  const termo = h('input', { type: 'text', id: 'p-busca', placeholder: 'CPF, CNS, nome do paciente ou da mãe', autofocus: true });
  const buscar = depois(async () => {
    const r = await ok('buscar_paciente', termo.value.trim()); if (!r) return; limpar(lista);
    limpar(info).append(termo.value.trim() ? `${r.pacientes.length} encontrado(s).` : `${r.total_base} paciente(s) no cadastro.`);
    if (r.pacientes.length) lista.append(h('div', { class: 'lista' }, r.pacientes.map((p) => h('div', { class: 'item', onclick: () => editarPaciente(p.id) }, h('div', {}, h('b', {}, p.nome), h('small', {}, `mãe: ${p.mae || '—'}`)), h('div', { class: 'dir' }, `nasc. ${p.nascimento_br || '—'}`)))));
  }, 250);
  termo.addEventListener('input', buscar);
  const acoes = [h('button', { class: 'btn pri', onclick: () => editarPaciente(null) }, ico('i-mais'), 'Novo paciente')];
  cont.append(cabecalho('Pacientes', 'O cadastro é compartilhado: quem já foi digitado uma vez não precisa ser digitado de novo.', ...acoes));
  cont.append(h('div', { class: 'card' }, h('div', { class: 'busca' }, ico('i-lupa'), termo), info, lista));
  if (S.eu.administra) cont.append(h('div', { class: 'card' }, h('h2', {}, 'Importar, exportar e cópia de segurança'),
    h('p', { class: 'suave peq', style: 'margin-bottom:10px' }, 'O Excel do histórico é lido nesta máquina e não é alterado. O relatório mostra só números, nunca dados de pessoas.'),
    h('div', { class: 'acoes', style: 'margin:0' },
      h('button', { class: 'btn', id: 'imp-excel', onclick: importarExcel }, 'Importar Excel do histórico'),
      h('button', { class: 'btn', onclick: async () => { const r = await ok('exportar_pacientes_excel'); if (r && !r.cancelado) { if (r.url) baixarLink(r.url); aviso(`Excel gravado (${r.total} pacientes).`, 'ok'); } } }, 'Exportar pacientes para Excel'),
      WEB ? null : h('button', { class: 'btn', onclick: async () => { const r = await ok('backup'); if (r && !r.cancelado) aviso('Cópia de segurança gravada.', 'ok'); } }, 'Cópia de segurança do banco'))));
  buscar();
}
async function editarPaciente(id) {
  let dados = {};
  if (id) { const r = await ok('obter_paciente', id); if (!r) return; dados = r.paciente; }
  const f = formPaciente(dados);
  const m = modal(id ? 'Dados do paciente' : 'Novo paciente', f.raiz, [h('button', { class: 'btn pri', onclick: async () => {
    const r = await chamar('salvar_paciente', f.ler());
    if (!r.ok) { f.mostrarErros(r.problemas && r.problemas.length ? r.problemas : [r.erro]); return; }
    m.remove(); aviso(r.criado ? 'Paciente cadastrado.' : 'Dados atualizados.', 'ok'); if (S.tela === 'pacientes') ir('pacientes'); } }, 'Salvar'), h('button', { class: 'btn', onclick: () => m.remove() }, 'Cancelar')]);
}
async function importarExcel() {
  const b = $('#imp-excel'); b.disabled = true; b.textContent = 'Importando…';
  let r;
  if (WEB) {
    const arquivos = await escolherArquivos('.xlsx,.xlsm,.xls', false);
    const itens = arquivos.length ? await enviarArquivos(arquivos) : null;
    r = itens ? await chamar('importar_excel', itens[0].caminho, true) : { ok: true, cancelado: true };
    if (r.ok && !r.cancelado && r.relatorio.banco && r.relatorio.previa) {       // cadastro antigo: mostra os números e só grava se confirmar
      b.disabled = false; b.textContent = 'Importar Excel do histórico';
      previaBanco(r, itens[0].caminho); return;
    }
  } else r = await chamar('importar_excel');
  b.disabled = false; b.textContent = 'Importar Excel do histórico';
  if (!r.ok) { aviso(r.erro, 'err'); return; }
  if (r.cancelado) return;
  mostrarRelatorioImportacao(r);
}
function previaBanco(r, caminho) {
  const x = r.relatorio, dl = h('dl', { class: 'dados' });
  for (const [rot, v] of [['Linhas lidas', x.linhas], ['Pacientes novos', x.pacientes_novos], ['Já cadastrados (seriam atualizados)', x.pacientes_atualizados], ['Mesma pessoa em várias linhas', x.repetidos_unidos],
    ['Com CPF', x.com_cpf], ['Sem CPF (entram)', x.sem_cpf], ['Sem CPF e sem CNS', x.sem_cpf_nem_cns], ['CPF inválido (entra sem CPF)', x.cpf_invalido], ['CNS inválido (removido)', x.cns_invalido_removido],
    ['Data de nascimento inválida', x.data_invalida], ['CEP inválido (removido)', x.cep_invalido_removido], ['Sem nome da mãe', x.sem_mae], ['Sem código IBGE do município', x.sem_municipio_ibge]]) dl.append(h('div', {}, h('dt', {}, rot), h('dd', { class: 'n' }, v)));
  const m = modal(`Prévia da importação de ${r.arquivo}`, h('div', {}, h('p', { class: 'suave peq', style: 'margin-bottom:10px' }, 'Nada foi gravado ainda. Confira os números e, se estiverem certos, grave.'), dl),
    [h('button', { class: 'btn pri', id: 'imp-gravar', onclick: async () => {
      m.remove(); const g = await chamar('importar_excel', caminho, false);
      if (!g.ok) { aviso(g.erro, 'err'); return; } mostrarRelatorioImportacao(g); } }, 'Gravar no banco'), h('button', { class: 'btn', onclick: () => m.remove() }, 'Cancelar')]);
}
function mostrarRelatorioImportacao(r) {
  const x = r.relatorio;
  const dl = h('dl', { class: 'dados' });
  if (x.banco) {
    for (const [rot, v] of [['Linhas lidas', x.linhas], ['Pacientes novos', x.pacientes_novos], ['Pacientes atualizados', x.pacientes_atualizados], ['Mesma pessoa em várias linhas', x.repetidos_unidos], ['Sem CPF (entraram)', x.sem_cpf],
      ['Sem CPF e sem CNS', x.sem_cpf_nem_cns], ['Sem código IBGE do município', x.sem_municipio_ibge]]) dl.append(h('div', {}, h('dt', {}, rot), h('dd', { class: 'n' }, v)));
    const m = modal(`Importação de ${r.arquivo}`, h('div', {}, dl), h('button', { class: 'btn pri', onclick: () => { m.remove(); ir('pacientes'); } }, 'Fechar'));
    return;
  }
  for (const [rot, v] of [['Linhas lidas', x.linhas], ['Pacientes novos', x.pacientes_novos], ['Pacientes atualizados', x.pacientes_atualizados], ['Mesma pessoa em várias linhas', x.repetidos_unidos], ['Linhas sem CPF (puladas)', x.sem_cpf], ['CPF inválido (pulados)', x.cpf_invalido],
    ['CNS inválido (removido)', x.cns_invalido_removido], ['Data de nascimento inválida', x.data_invalida], ['CEP inválido (removido)', x.cep_invalido_removido], ['Sem nome da mãe', x.sem_mae]]) dl.append(h('div', {}, h('dt', {}, rot), h('dd', { class: 'n' }, v)));
  const puladas = x.total_puladas ? h('p', { class: 'suave peq' }, `Linhas do Excel que precisam de correção (${x.total_puladas}): ${x.linhas_puladas.slice(0, 60).join(', ')}${x.total_puladas > 60 ? '…' : ''}`) : null;
  const m = modal(`Importação de ${r.arquivo}`, h('div', {}, dl, puladas), h('button', { class: 'btn pri', onclick: () => { m.remove(); ir('pacientes'); } }, 'Fechar'));
}

/* ---------------------------------------------------------------- usuários, auditoria, configurações */

async function telaUsuarios(cont) {
  const r = await ok('usuarios'); if (!r) return;
  cont.append(cabecalho('Usuários', 'Quem pode entrar. Revogar bloqueia o acesso na hora.', h('button', { class: 'btn pri', onclick: formUsuario }, ico('i-mais'), 'Novo usuário')));
  cont.append(h('div', { class: 'tabwrap' }, h('table', { class: 'tab' }, h('thead', {}, h('tr', {}, ['Nome', 'Login', 'Perfil', 'Setor', 'Acesso', ''].map((t) => h('th', {}, t)))),
    h('tbody', {}, r.usuarios.map((u) => h('tr', {}, h('td', {}, u.nome), h('td', {}, u.login), h('td', {}, perfilRotulo(u.perfil)), h('td', {}, u.setor || '—'), h('td', {}, chip(u.ativo ? 'ativo' : 'revogado', u.ativo ? 'ok' : 'err')),
      h('td', { class: 'r' }, h('div', { class: 'acoes', style: 'margin:0;justify-content:flex-end' },
        h('button', { class: 'btn peq', onclick: () => novaSenha(u.login) }, 'Nova senha'),
        h('button', { class: 'btn peq', onclick: async () => { if (await ok('ativar_usuario', u.login, !u.ativo)) ir('usuarios'); } }, u.ativo ? 'Revogar' : 'Reativar')))))))));
}
function formUsuario() {
  const nome = h('input', { type: 'text' }), login = h('input', { type: 'text' }), senha = h('input', { type: 'password', autocomplete: 'new-password' });
  const perfil = h('select', {}, ['digitador', 'analista', 'administrador', 'master'].map((p) => h('option', { value: p }, perfilRotulo(p)))), setor = h('input', { type: 'text', placeholder: 'só para digitador' });
  const m = modal('Novo usuário', h('div', { class: 'grade' }, campo('Nome', nome), campo('Login', login), campo('Senha (mín. 8)', senha), campo('Perfil', perfil), campo('Setor', setor)),
    [h('button', { class: 'btn pri', onclick: async () => { if (await ok('criar_usuario', login.value, nome.value, senha.value, perfil.value, setor.value)) { m.remove(); aviso('Usuário criado.', 'ok'); ir('usuarios'); } } }, 'Criar'), h('button', { class: 'btn', onclick: () => m.remove() }, 'Cancelar')]);
}
function novaSenha(login) {
  const senha = h('input', { type: 'password', autocomplete: 'new-password' });
  const m = modal(`Nova senha de ${login}`, campo('Nova senha (mín. 8)', senha), [h('button', { class: 'btn pri', onclick: async () => { if (await ok('redefinir_senha', login, senha.value)) { m.remove(); aviso('Senha redefinida.', 'ok'); } } }, 'Salvar'), h('button', { class: 'btn', onclick: () => m.remove() }, 'Cancelar')]);
}

async function telaAuditoria(cont) {
  const r = await ok('auditoria', 300); if (!r) return;
  cont.append(cabecalho('Auditoria', 'Quem fez o quê e quando. Este registro só recebe acréscimos.'));
  cont.append(h('div', { class: 'tabwrap' }, h('table', { class: 'tab' }, h('thead', {}, h('tr', {}, ['Quando', 'Quem', 'Onde', 'Ação', 'Detalhe'].map((t) => h('th', {}, t)))),
    h('tbody', {}, r.eventos.map((e) => h('tr', {}, h('td', { class: 'n' }, e.quando.replace('T', ' ')), h('td', {}, e.usuario), h('td', {}, `${e.entidade} ${e.entidade_id}`), h('td', {}, e.acao), h('td', { class: 'suave peq' }, (e.depois || e.antes || '').slice(0, 90))))))));
}

async function telaConfig(cont) {
  const r = await ok('configuracao'); if (!r) return;
  const v = r.valores;
  const e = { validade_meses: h('input', { type: 'number', min: 1, max: 12, value: v.validade_meses }), tipo_apac: h('input', { type: 'text', value: v.tipo_apac, placeholder: 'vazio = padrão do penna_config.json' }),
    autorizador_nome: h('input', { type: 'text', value: v.autorizador_nome }), autorizador_cns: h('input', { type: 'text', value: v.autorizador_cns }), autorizador_cpf: h('input', { type: 'text', value: v.autorizador_cpf }) };
  cont.append(cabecalho('Configurações', 'O CNES, o órgão e o município continuam vindo do arquivo de configuração do Conversor.'));
  cont.append(h('div', { class: 'card' }, h('div', { class: 'grade' }, campo('Validade da APAC (competências)', e.validade_meses, 'Desde 04/2026 a validade normal é de 3 competências.'), campo('Tipo de APAC', e.tipo_apac),
    campo('Autorizador: nome', e.autorizador_nome, null, true), campo('Autorizador: CNS', e.autorizador_cns), campo('Autorizador: CPF', e.autorizador_cpf)),
    h('div', { class: 'acoes' }, h('button', { class: 'btn pri', onclick: async () => { const d = {}; for (const [k, el] of Object.entries(e)) d[k] = el.value; if (await ok('salvar_configuracao', d)) aviso('Configurações salvas.', 'ok'); } }, 'Salvar'))));
}

/* ---------------------------------------------------------------- resumo ao master (só totais) */

const RM = { competencia: '' };
const quandoBr = (s) => { const [d, hh] = String(s).split('T'); return `${d.slice(8, 10)}/${d.slice(5, 7)} ${(hh || '').slice(0, 5)}`; };

function tabelaSetores(lista) {
  if (!lista.length) return h('p', { class: 'suave' }, 'Nenhuma ficha neste mês ainda.');
  return h('table', { class: 'lt' }, h('tbody', {}, lista.map((s) => h('tr', {}, h('td', {}, s.setor || '—'), h('td', { class: 'v n' }, s.total)))));
}
function resumoEmBlocos(d) {
  const kpi = (titulo, valor, sub) => h('section', { class: 'bloco kpi' }, h('small', {}, titulo), h('strong', { class: 'n' }, valor), h('div', { class: 'v' }, sub));
  const caixa = h('div', { class: 'tela' },
    kpi('Fichas no mês', d.total_fichas, d.rotulo),
    kpi('Procedimentos', d.total_procedimentos, 'principais e secundários'),
    kpi('Setores com fichas', d.setores.length, d.rotulo),
    kpi('Números de APAC', d.numeros_restantes, d.numeros_total ? `restam de ${d.numeros_total}` : 'nenhum número importado neste mês'),
    bloco('g-mes', 'Fichas por mês', null, h('div', { class: 'graf', id: 'g-serie' })),
    bloco('g-fx', 'Situação das fichas', d.rotulo, h('div', { class: 'rosca', id: 'g-estados' })),
    bloco('g-prc', 'Procedimentos realizados', d.rotulo, procedimentosMais(d.procedimentos)),
    bloco('g-atv largo', 'Fichas por setor', d.rotulo, tabelaSetores(d.setores)));
  requestAnimationFrame(() => { graficoArea($('#g-serie'), d.serie, 'fichas'); rosca($('#g-estados'), d.estados, 'fichas'); });
  return caixa;
}
async function telaResumoMaster(cont) {
  const r = await ok('resumo_master', RM.competencia);
  if (!r) return;
  const master = S.eu.master;
  RM.competencia = r.competencia;
  if (master) {
    definirTopo('Resumo geral', 'Totais enviados pelo analista. Aqui não aparece nenhum dado de paciente.');
    if (!r.enviado) { cont.append(caixaAviso('info', 'Ainda não há resumo enviado. Quando o analista enviar, ele aparece aqui.')); return; }
    const seletor = h('select', { id: 'resumo-comp', 'aria-label': 'Competência do resumo', onchange: (e) => { RM.competencia = e.target.value; ir('master'); } },
      r.competencias.map((c) => h('option', { value: c.competencia, selected: c.competencia === r.competencia ? true : null }, c.rotulo)));
    cont.append(h('div', { class: 'acoes' }, h('span', { class: 'suave' }, 'Competência'), seletor,
      h('span', { class: 'suave' }, `Enviado em ${quandoBr(r.enviado.enviado_em)} por ${r.enviado.enviado_por}`)), resumoEmBlocos(r.enviado));
    return;
  }
  const enviar = h('button', { class: 'btn pri', id: 'enviar-master', onclick: async () => {
    const x = await ok('enviar_resumo_master', r.competencia);
    if (x) { aviso(`Resumo de ${compBr(r.competencia)} enviado ao Master.`, 'ok'); ir('master'); }
  } }, 'Enviar ao Master');
  cont.append(cabecalho('Resumo ao Master', `Prévia dos totais de ${compBr(r.competencia)}. O Master só vê o que você enviar; nenhum dado de paciente vai junto.`, enviar));
  cont.append(caixaAviso('info', r.enviado ? `Último envio desta competência: ${quandoBr(r.enviado.enviado_em)}, por ${r.enviado.enviado_por}. Enviar de novo substitui o que o Master vê.`
    : 'Esta competência ainda não foi enviada ao Master.'));
  cont.append(resumoEmBlocos(r.previa));
  if (r.envios.length) cont.append(h('section', { class: 'bloco', style: 'margin-top:16px' }, h('div', { class: 'bh' }, h('h2', {}, 'Envios anteriores')),
    h('table', { class: 'lt' }, h('tbody', {}, r.envios.map((e) => h('tr', {}, h('td', {}, e.rotulo), h('td', { class: 'n' }, quandoBr(e.enviado_em)), h('td', {}, e.enviado_por)))))));
}

const TELAS = { master: telaResumoMaster, inicio: telaInicio, nova: telaNova, fichas: telaFichas, gerar: telaGerar, numeros: telaNumeros, conversor: telaConversor, profissionais: telaProfissionais, pacientes: telaPacientes, usuarios: telaUsuarios, auditoria: telaAuditoria, config: telaConfig };

if (WEB) iniciar(); else window.addEventListener('pywebviewready', iniciar);
