/* Penna Master: tela em HTML. Toda informação vem da ponte Python (window.pywebview.api); aqui só se desenha.
   Tudo o que vem de fora entra na página por esc() ou por textContent, nunca como HTML cru. */
(() => {
'use strict';
const $ = (s, r = document) => r.querySelector(s), $$ = (s, r = document) => [...r.querySelectorAll(s)];
const raiz = document.documentElement, hash = location.hash;
const reduz = matchMedia('(prefers-reduced-motion: reduce)').matches || hash.includes('estatico');
if (reduz) raiz.classList.add('estatico');
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const fmt = n => Math.round(n).toLocaleString('pt-BR'), ease = t => 1 - Math.pow(1 - t, 3);
const pct = (a, b) => b ? (a - b) / b * 100 : null;
const fpct = v => v === null || v === undefined ? '—' : `${v > 0 ? '+' : v < 0 ? '−' : ''}${Math.abs(v).toFixed(1).replace('.', ',')}%`;
const iniciais = nome => (nome.match(/\p{L}+/gu) || ['?']).slice(0, 2).map(p => p[0].toUpperCase()).join('');

/* ---------------- ponte ---------------- */
async function chamar(nome, ...args) {
  try {
    const r = await window.pywebview.api[nome](...args);
    return r && typeof r === 'object' ? r : { ok: false, erro: 'O programa não respondeu.' };
  } catch (_) {
    return { ok: false, erro: 'Falha na comunicação com o programa.' };
  }
}

/* ---------------- estado ---------------- */
const S = {
  usuario: null, painel: null, filtro: 'todos', busca: '', abertos: new Set(), confirmando: null, conferencias: {},
  serieN: 12, ocupado: 0, releAvisado: false, online: true,
};
const GRUPOS = {
  todos: () => true, conferir: s => ['enviada', 'retificada'].includes(s.estado), conf: s => s.estado === 'em_conferencia',
  fechada: s => s.estado === 'fechada', pendente: s => ['pendente', 'reaberta'].includes(s.estado),
};
const ETAPAS = { pendente: 0, reaberta: 0, enviada: 1, retificada: 1, em_conferencia: 2, fechada: 3 };
const CLASSE = { enviada: 'recebida', retificada: 'retif', em_conferencia: 'conf', fechada: 'fechada', pendente: 'pendente', reaberta: 'reaberta' };

/* ---------------- avisos e carga ---------------- */
function toast(txt, erro = false) {
  const t = document.createElement('div');
  t.className = 'toast' + (erro ? ' erro' : '');
  t.innerHTML = `<svg><use href="#i-${erro ? 'alerta' : 'ok'}"/></svg><span></span>`;
  t.lastChild.textContent = txt;
  $('#toasts').appendChild(t);
  setTimeout(() => { t.classList.add('sai'); setTimeout(() => t.remove(), 280); }, erro ? 6500 : 3300);
}
function ocupado(ligado) {
  S.ocupado = Math.max(0, S.ocupado + (ligado ? 1 : -1));
  $('#carga').classList.toggle('on', S.ocupado > 0);
  document.body.setAttribute('aria-busy', S.ocupado > 0 ? 'true' : 'false');
}
async function comCarga(promessa) { ocupado(true); try { return await promessa; } finally { ocupado(false); } }
function animaNumero(el, alvo, dur = 700) {
  const de = +(el.dataset.v || 0); el.dataset.v = alvo;
  if (reduz || de === alvo) { el.textContent = fmt(alvo); return; }
  const t0 = performance.now();
  (function p(t) { const k = Math.max(0, Math.min(1, (t - t0) / dur)); el.textContent = fmt(de + (alvo - de) * ease(k)); if (k < 1) requestAnimationFrame(p); })(t0);
}

/* ---------------- janelas (modais) ---------------- */
function modal({ titulo, sub = '', corpo = '', botoes = [], largura = 460, aoAbrir }) {
  const fundo = document.createElement('div');
  fundo.className = 'veu';
  fundo.innerHTML = `<div class="janela" role="dialog" aria-modal="true" style="max-width:${largura}px"><h2></h2><p class="sub-j"></p><div class="corpo-j"></div><div class="erro-j" role="alert"></div><div class="botoes-j"></div></div>`;
  const j = $('.janela', fundo);
  $('h2', j).textContent = titulo; $('.sub-j', j).textContent = sub; $('.sub-j', j).hidden = !sub;
  $('.corpo-j', j).innerHTML = corpo;
  const m = {
    el: j,
    fechar: () => { fundo.classList.add('sai'); setTimeout(() => fundo.remove(), reduz ? 0 : 160); document.removeEventListener('keydown', tecla); },
    erro: txt => { $('.erro-j', j).textContent = txt || ''; },
    ocupado: ligado => $$('button', $('.botoes-j', j)).forEach(b => { b.disabled = ligado; }),
  };
  const tecla = e => { if (e.key === 'Escape') m.fechar(); };
  document.addEventListener('keydown', tecla);
  botoes.forEach(b => {
    const el = document.createElement('button');
    el.className = 'btn ' + (b.estilo || ''); el.textContent = b.rotulo; el.type = 'button';
    el.addEventListener('click', async () => { m.erro(''); await b.aoClicar?.(m); });
    $('.botoes-j', j).appendChild(el);
  });
  fundo.addEventListener('mousedown', e => { if (e.target === fundo) m.fechar(); });
  document.body.appendChild(fundo);
  requestAnimationFrame(() => fundo.classList.add('on'));
  aoAbrir?.(m);
  setTimeout(() => $('input:not([type=checkbox]), button.pri', j)?.focus(), 60);
  return m;
}
function formulario({ titulo, sub, campos, acao, aoEnviar, largura = 460, extra = [] }) {
  const corpo = campos.map(c => c.tipo === 'caixa'
    ? `<label class="caixa"><input type="checkbox" id="c_${c.id}" ${c.valor ? 'checked' : ''}><span>${esc(c.rotulo)}</span></label>`
    : `<label class="campo"><span>${esc(c.rotulo)}</span><input id="c_${c.id}" type="${c.tipo || 'text'}" value="${esc(c.valor || '')}" autocomplete="off" spellcheck="false">${c.dica ? `<small>${esc(c.dica)}</small>` : ''}</label>`).join('');
  const ler = () => Object.fromEntries(campos.map(c => [c.id, c.tipo === 'caixa' ? $('#c_' + c.id).checked : $('#c_' + c.id).value]));
  const enviar = async m => {
    m.ocupado(true);
    const r = await comCarga(aoEnviar(ler(), m));
    m.ocupado(false);
    if (r && r.ok === false) m.erro(r.erro);
    else if (r?.fechar !== false) m.fechar();
  };
  const m = modal({
    titulo, sub, corpo, largura,
    botoes: [...extra, { rotulo: 'Cancelar', aoClicar: x => x.fechar() }, { rotulo: acao, estilo: 'pri', aoClicar: enviar }],
    aoAbrir: x => $$('input', x.el).forEach(i => i.addEventListener('keydown', e => { if (e.key === 'Enter') enviar(x); })),
  });
  return m;
}
function confirmar({ titulo, texto, acao = 'Confirmar' }) {
  return new Promise(res => {
    let feito = false;
    const m = modal({ titulo, corpo: `<p class="texto-j">${esc(texto)}</p>`, botoes: [
      { rotulo: 'Cancelar', aoClicar: x => { feito = true; x.fechar(); res(false); } },
      { rotulo: acao, estilo: 'pri', aoClicar: x => { feito = true; x.fechar(); res(true); } }] });
    new MutationObserver((_, o) => { if (!document.body.contains(m.el) && !feito) { o.disconnect(); res(false); } }).observe(document.body, { childList: true });
  });
}

/* ---------------- entrada: primeiro acesso, cofre recebido e senha ---------------- */
const SENHA_DICA = 'Pelo menos 8 caracteres; quanto mais longa, melhor (uma frase que você lembre).';
function mostrarTela(nome) { document.body.dataset.tela = nome; }
function cartaoEntrada(titulo, sub, corpo, botoes) {
  $('#entrada').innerHTML = `<div class="cartao-entrada"><img class="logo" alt="Penna" src="${esc($('.inst img.logo').src)}"><h1></h1><p class="sub-j"></p><div class="corpo-j">${corpo}</div><div class="erro-j" role="alert"></div><div class="botoes-j"></div></div>`;
  const c = $('.cartao-entrada');
  $('h1', c).textContent = titulo; $('.sub-j', c).textContent = sub;
  botoes.forEach(b => { const el = document.createElement('button'); el.className = 'btn ' + (b.estilo || ''); el.textContent = b.rotulo; el.type = 'button'; el.addEventListener('click', b.aoClicar); $('.botoes-j', c).appendChild(el); });
  setTimeout(() => $('input', c)?.focus(), 60);
  return { erro: t => { $('.erro-j', c).textContent = t || ''; } };
}
function campos(lista) {
  return lista.map(c => `<label class="campo"><span>${esc(c.rotulo)}</span><input id="e_${c.id}" type="${c.tipo || 'text'}" autocomplete="off" spellcheck="false">${c.dica ? `<small>${esc(c.dica)}</small>` : ''}</label>`).join('');
}
const valor = id => $('#e_' + id).value;

function telaLogin() {
  mostrarTela('entrada');
  const c = cartaoEntrada('Penna Master', 'Digite a sua senha de master para abrir o cofre.', campos([{ id: 'senha', rotulo: 'Senha', tipo: 'password' }]), [
    { rotulo: 'Entrar', estilo: 'pri', aoClicar: entrar }]);
  $('#e_senha').addEventListener('keydown', e => { if (e.key === 'Enter') entrar(); });
  async function entrar() {
    const r = await comCarga(chamar('entrar', valor('senha')));
    if (!r.ok) { c.erro(r.erro); $('#e_senha').select(); return; }
    entrouComo(r.usuario);
  }
}
function telaPrimeiroAcesso() {
  mostrarTela('entrada');
  const c = cartaoEntrada('Primeiro acesso', 'Crie o cofre deste computador. Ele guarda as chaves dos setores e é aberto pela sua senha.', campos([
    { id: 'nome', rotulo: 'Seu nome' }, { id: 'senha', rotulo: 'Senha', tipo: 'password', dica: SENHA_DICA },
    { id: 'conf', rotulo: 'Repita a senha', tipo: 'password' },
    { id: 'url', rotulo: 'URL do relé', dica: 'Pode deixar em branco agora e configurar depois, em Relé.' }]), [
    { rotulo: 'Abrir cofre recebido…', aoClicar: cofreRecebido },
    { rotulo: 'Criar cofre', estilo: 'pri', aoClicar: criar }]);
  async function criar() {
    const r = await comCarga(chamar('criar_cofre', valor('nome'), valor('senha'), valor('conf'), valor('url')));
    if (!r.ok) { c.erro(r.erro); return; }
    mostrarHash(r.hash, true, () => entrouComo(r.usuario));
  }
}
async function cofreRecebido() {
  const r = await chamar('escolher_cofre_recebido');
  if (!r.ok) { toast(r.erro, true); return; }
  if (!r.caminho) return;
  formulario({
    titulo: 'Abrir o cofre recebido', sub: 'Digite a senha de um dos masters deste cofre (backup ou arquivo entregue pelo analista).',
    campos: [{ id: 'senha', rotulo: 'Senha', tipo: 'password' }], acao: 'Abrir',
    aoEnviar: async v => { const x = await chamar('restaurar_cofre', r.caminho, v.senha); if (x.ok) { entrouComo(x.usuario); } return x; },
  });
}
function mostrarHash(hashToken, inicial, depois) {
  const m = modal({
    titulo: 'Cadastre este hash no relé',
    sub: inicial ? 'No Apps Script, cole-o em HASH_MASTER_INICIAL e execute iniciar() uma vez.' : 'É o que identifica este master no relé. Não é a senha nem o token.',
    corpo: `<input class="mono" id="hash_txt" readonly value="${esc(hashToken)}">`,
    botoes: [{ rotulo: 'Copiar hash', aoClicar: async x => { try { await navigator.clipboard.writeText(hashToken); x.erro(''); toast('Hash copiado.'); } catch (_) { $('#hash_txt').select(); x.erro('Não foi possível copiar; use Ctrl+C.'); } } },
      { rotulo: 'Fechar', estilo: 'pri', aoClicar: x => { x.fechar(); depois?.(); } }],
    largura: 540,
  });
}

/* ---------------- sessão ---------------- */
function entrouComo(usuario) {
  S.usuario = usuario; S.painel = null; S.abertos.clear(); S.confirmando = null; S.conferencias = {}; S.filtro = 'todos'; S.busca = '';
  mostrarTela('app');
  $('#av').textContent = iniciais(usuario.nome); $('#nome').textContent = usuario.nome;
  $('#papel').textContent = usuario.analista ? 'Master analista' : 'Master final';
  $('#subtitulo-inst').textContent = usuario.analista ? 'Penna Master' : 'Penna Master · consolidado';
  $$('[data-so="analista"]').forEach(e => { e.hidden = !usuario.analista; });
  $('#nav-masters-r').textContent = usuario.analista ? 'Masters' : 'Minha senha';
  $('#filtros').hidden = !usuario.analista;
  saudar();
  carregarPainel(true);
}
async function sair() {
  await chamar('sair');
  S.usuario = null; S.painel = null; S.online = true; mostrarConexao();
  const e = await chamar('estado');
  e.ok && e.tem_cofre ? telaLogin() : telaPrimeiroAcesso();
}
async function saudar() {
  const r = await chamar('saudacao');
  if (!r.ok) return;
  $('#saudacao').innerHTML = r.texto.split(' ').map((p, k) => `<span class="pal" style="animation-delay:${reduz ? 0 : k * 60}ms">${esc(p)}</span>`).join(' ') +
    '<button class="outra" id="outra" title="Outra saudação" aria-label="Outra saudação"><svg><use href="#i-reload"/></svg></button>';
  $('#outra').addEventListener('click', saudar);
}

/* ---------------- painel ---------------- */
async function carregarPainel(atualizar = true, cmpt = null) {
  const r = await comCarga(chamar('painel', cmpt ?? S.painel?.cmpt ?? null, atualizar));
  if (!r.ok) { toast(r.erro, true); return; }
  S.painel = r.painel; S.conferencias = atualizar ? {} : S.conferencias;
  if (atualizar) { S.abertos.clear(); S.confirmando = null; }
  desenhar();
  if (!S.usuario.tem_url && !S.releAvisado) { S.releAvisado = true; toast('Configure a URL do relé (menu Relé) para receber os dados.'); }
}
function desenhar() {
  const p = S.painel; if (!p) return;
  const f = p.fechamento;
  $('#sub').textContent = p.cmpt
    ? `Competência ${p.rotulo} · ${p.analista ? (f.fechados === f.total && f.total ? 'fechamento concluído' : 'fechamento em andamento') : 'consolidado publicado'}`
    : 'Nenhuma competência recebida ainda';
  $('#comp-rotulo').textContent = p.cmpt ? `${p.cmpt.slice(4)}/${p.cmpt.slice(0, 4)}` : '—';
  const kp = [p.kpis[0], p.kpis[1], p.kpis[3]], parcial = f.aguardando > 0;
  [['tApacs', 'vApacs'], ['tProc', 'vProc'], ['tAno', 'vAno']].forEach(([a, b], i) => {
    const k = kp[i]; $('#' + a).dataset.alvo = k.valor.replace(/\./g, '');
    animaNumero($('#' + a), +k.valor.replace(/\./g, '') || 0);
    const v = $('#' + b); v.textContent = i === 2 ? k.detalhe : (k.variacao_texto ? `${k.variacao_texto} ${k.detalhe}` : (k.detalhe || ''));
    v.className = 'v var ' + (i === 2 || k.variacao === null ? 'nd' : k.variacao >= 0 ? 'up' : 'dn');
  });
  $('#tAno').closest('.kpi').querySelector('small span').textContent = kp[2].rotulo;
  $$('.kpi small .parc').forEach(e => { e.hidden = !parcial; });
  andamento(p);
  grafico(); porSetor(); faixaGrafico();
  tabela(); procedimentos(); atividade();
  const n = p.avisos.length; $('#cont').textContent = n; $('#cont').classList.toggle('on', n > 0);
  $('#qtPend').textContent = p.analista ? (f.total - f.fechados || '') : ''; $('#qtPend').classList.toggle('alerta', f.total - f.fechados > 0);
}
function andamento(p) {
  const f = p.fechamento, n = f.total || 1;
  const partes = [['f', f.fechados, 'var(--ok)', 'fechados'], ['c', f.em_conferencia, 'var(--acc)', 'em conferência'], ['p', f.para_conferir, '#9DBFE6', 'para conferir'], ['x', f.aguardando, 'var(--ln2)', 'aguardando']];
  $('#and').innerHTML = partes.map(x => `<i class="${x[0]}" data-w="${(x[1] / n * 100).toFixed(2)}"></i>`).join('');
  requestAnimationFrame(() => setTimeout(() => $$('#and i').forEach(i => { i.style.width = i.dataset.w + '%'; }), reduz ? 0 : 60));
  $('#frasePct').textContent = f.total ? `${f.fechados} de ${f.total} setores` : '—';
  $('#faltam').textContent = !f.total ? 'nenhum setor cadastrado' : !p.analista ? 'com publicação do analista'
    : f.faltam.length ? `${f.faltam.join(', ')} ainda não enviou` : 'todos os setores enviaram';
}

/* ---------------- gráficos ---------------- */
const dicaDe = el => el.querySelector('.dica') || el.appendChild(Object.assign(document.createElement('div'), { className: 'dica' }));
function mostraDica(el, html, x, y) {
  const d = dicaDe(el); d.innerHTML = html; const w = el.clientWidth; d.style.left = '0px'; const meio = d.offsetWidth / 2;
  d.style.left = Math.max(meio, Math.min(w - meio, x)) + 'px'; d.style.top = Math.max(d.offsetHeight + 4, y) + 'px'; d.classList.add('on');
}
function suave(p) {
  let d = `M${p[0][0]},${p[0][1]}`;
  for (let i = 0; i < p.length - 1; i++) {
    const a = p[i - 1] || p[i], b = p[i], c = p[i + 1], e = p[i + 2] || c;
    d += `C${b[0] + (c[0] - a[0]) / 6},${b[1] + (c[1] - a[1]) / 6} ${c[0] - (e[0] - b[0]) / 6},${c[1] - (e[1] - b[1]) / 6} ${c[0]},${c[1]}`;
  }
  return d;
}
function teto(max) {
  if (max <= 0) return 4;
  const base = 10 ** Math.floor(Math.log10(max));
  return [1, 1.2, 1.6, 2, 2.4, 3, 4, 5, 6, 8, 10].map(k => k * base).find(v => v >= max) || 10 * base;   // divide em 4 faixas redondas
}
function grelha(m, H, max, passos, x2) {
  let g = '';
  for (let i = 0; i <= passos; i++) { const y = m.t + (H - m.t - m.b) * (1 - i / passos); g += `<line class="gh" x1="${m.l}" x2="${x2}" y1="${y}" y2="${y}"/><text class="tx" x="${m.l - 8}" y="${y + 4}" text-anchor="end">${fmt(max * i / passos)}</text>`; }
  return g;
}
function vazioGrafico(el, texto) { el.querySelector('svg')?.remove(); el.querySelector('.sem-dados')?.remove(); el.insertAdjacentHTML('afterbegin', `<div class="sem-dados">${esc(texto)}</div>`); }
function limpaVazio(el) { el.querySelector('.sem-dados')?.remove(); }

function grafico() {
  const p = S.painel, el = $('#graf'), W = el.clientWidth, H = el.clientHeight; if (!p || W < 50 || H < 40) return;
  const dados = p.serie.slice(-S.serieN);
  if (!dados.length) { vazioGrafico(el, 'Sem meses para mostrar'); return; }
  limpaVazio(el);
  const n = dados.length, vals = dados.map(d => d.apacs), m = { l: 42, r: 12, t: 12, b: 26 }, ph = H - m.t - m.b, pw = W - m.l - m.r, max = teto(Math.max(...vals));
  const x = i => m.l + pw * (n > 1 ? i / (n - 1) : 0.5), y = v => m.t + ph - v / max * ph, pa = vals.map((v, i) => [x(i), y(v)]);
  const la = n > 1 ? suave(pa) : '', area = n > 1 ? `${la}L${x(n - 1)},${m.t + ph}L${x(0)},${m.t + ph}Z` : '', passo = n > 8 ? 3 : 1;
  const eixo = dados.map((d, i) => (n - 1 - i) % passo === 0 ? `<text class="tx" x="${x(i)}" y="${H - 6}" text-anchor="${n === 1 ? 'middle' : i === 0 ? 'start' : i === n - 1 ? 'end' : 'middle'}">${esc(d.rotulo)}</text>` : '').join('');
  el.querySelector('svg')?.remove();
  el.insertAdjacentHTML('afterbegin', `<svg viewBox="0 0 ${W} ${H}"><defs><linearGradient id="gA" x1="0" y1="0" x2="0" y2="1"><stop offset="0" style="stop-color:var(--acc);stop-opacity:.30"/><stop offset="1" style="stop-color:var(--acc);stop-opacity:0"/></linearGradient></defs>
    ${grelha(m, H, max, 4, W - m.r)}${n > 1 ? `<path class="areaA" d="${area}" fill="url(#gA)"/><path class="linha draw" pathLength="1" d="${la}" style="stroke:var(--acc)"/>` : ''}
    <circle cx="${x(n - 1)}" cy="${y(vals[n - 1])}" r="4" fill="var(--sf)" stroke="var(--acc)" stroke-width="2"/>${eixo}
    <line class="cruz" id="cruz" y1="${m.t}" y2="${m.t + ph}"/><circle class="pt" id="ptA" r="5" fill="var(--acc)" stroke="var(--sf)" stroke-width="2"/>
    <rect id="alvo" x="${m.l}" y="${m.t}" width="${pw}" height="${ph}" fill="transparent"/></svg>`);
  const svg = el.querySelector('svg'), dica = dicaDe(el);
  svg.querySelector('#alvo').addEventListener('pointermove', e => {
    const r = el.getBoundingClientRect(), i = n > 1 ? Math.max(0, Math.min(n - 1, Math.round((e.clientX - r.left - m.l) / pw * (n - 1)))) : 0, px = x(i);
    $('#cruz', svg).setAttribute('x1', px); $('#cruz', svg).setAttribute('x2', px); $('#ptA', svg).setAttribute('cx', px); $('#ptA', svg).setAttribute('cy', y(vals[i]));
    el.classList.add('on');
    const v = i > 0 ? pct(vals[i], vals[i - 1]) : null;
    mostraDica(el, `<b>${esc(dados[i].rotulo)}</b><br><i style="background:var(--acc)"></i>${fmt(vals[i])} APACs${v === null ? '' : `<br>${fpct(v)} sobre o mês anterior`}`, px, y(vals[i]) - 12);
  });
  svg.querySelector('#alvo').addEventListener('pointerleave', () => { el.classList.remove('on'); dica.classList.remove('on'); });
}
function porSetor() {
  const p = S.painel, el = $('#grafSetor'), W = el.clientWidth, H = el.clientHeight; if (!p || W < 50 || H < 40) return;
  const L = p.setores;
  $('#lgd-ant').textContent = p.anterior || 'mês anterior'; $('#lgd-atual').textContent = p.cmpt ? `${p.rotulo.split(' ')[0]}` : 'atual';
  if (!L.length || !L.some(s => s.apacs || s.anterior)) { vazioGrafico(el, 'Sem dados para mostrar'); return; }
  limpaVazio(el);
  const m = { l: 42, r: 6, t: 12, b: 26 }, ph = H - m.t - m.b, pw = W - m.l - m.r, max = teto(Math.max(...L.map(s => Math.max(s.apacs, s.anterior || 0)))), slot = pw / L.length, bw = Math.min(16, slot * .32);
  const curto = s => { const t = s.charAt(0) + s.slice(1).toLowerCase(); return slot < 56 && t.length > 4 ? t.slice(0, 4) + '.' : t.length > 9 ? t.slice(0, 8) + '.' : t; };
  const barra = (v, cx, cor, i, k) => { const h = v / max * ph; return h > 0 ? `<rect class="gbar" data-i="${i}" x="${cx}" y="${m.t + ph - h}" width="${bw}" height="${h}" rx="3" style="fill:${cor};animation-delay:${reduz ? 0 : i * 60 + k * 40}ms"/>` : ''; };
  const b = L.map((s, i) => { const c = m.l + slot * i + slot / 2; return barra(s.anterior || 0, c - bw - 1.5, 'var(--b-ant)', i, 0) + barra(s.apacs, c + 1.5, 'var(--acc)', i, 1) + `<text class="tx" x="${c}" y="${H - 6}" text-anchor="middle">${esc(curto(s.setor))}</text>`; }).join('');
  el.querySelector('svg')?.remove();
  el.insertAdjacentHTML('afterbegin', `<svg viewBox="0 0 ${W} ${H}">${grelha(m, H, max, 4, W - m.r)}${b}</svg>`);
  $$('#grafSetor .gbar').forEach(r => {
    r.addEventListener('pointermove', () => {
      const s = L[+r.dataset.i], rr = r.getBoundingClientRect(), er = el.getBoundingClientRect();
      mostraDica(el, `<b>${esc(s.setor)}</b><br><i style="background:var(--b-ant)"></i>${esc(p.anterior || 'anterior')}: ${s.anterior ? fmt(s.anterior) : '—'}<br><i style="background:var(--acc)"></i>${esc(p.rotulo.split(' ')[0])}: ${s.apacs ? fmt(s.apacs) : 'sem envio'}`, rr.left - er.left + rr.width / 2, rr.top - er.top - 8);
    });
    r.addEventListener('pointerleave', () => dicaDe(el).classList.remove('on'));
  });
}
function faixaGrafico() {
  const p = S.painel, el = $('#grafFaixa'); if (!p || !el) return;
  const F = p.faixas, tot = F.reduce((s, f) => s + f.valor, 0), R = 66, C = 2 * Math.PI * R;
  $('#sub-faixa').textContent = p.cmpt ? p.rotulo.split(' ')[0] : '';
  if (!tot) { el.innerHTML = '<div class="sem-dados">Sem dados para mostrar</div>'; return; }
  let acc = 0;
  const arcos = F.map((f, i) => { const len = f.valor / tot * C, seg = `<circle class="seg-r" data-i="${i}" r="${R}" cx="84" cy="84" stroke="var(--d${(i % 6) + 1})" stroke-dasharray="${Math.max(len - 2, 0)} ${C}" stroke-dashoffset="${-acc}" transform="rotate(-90 84 84)"/>`; acc += len; return seg; }).join('');
  el.innerHTML = `<svg viewBox="0 0 168 168">${arcos}<text class="c1" id="rc1" x="84" y="86">${fmt(tot)}</text><text class="c2" id="rc2" x="84" y="104">APACs</text></svg>
    <ul>${F.map((f, i) => `<li data-i="${i}"><i style="background:var(--d${(i % 6) + 1})"></i><span>${esc(f.rotulo)}</span><b class="n">${fmt(f.valor)}</b><em class="n">${(f.valor / tot * 100).toFixed(0)}%</em></li>`).join('')}</ul>`;
  const foco = i => { $$('#grafFaixa [data-i]').forEach(x => x.classList.toggle('hl', +x.dataset.i === i)); $('#rc1').textContent = i < 0 ? fmt(tot) : fmt(F[i].valor); $('#rc2').textContent = i < 0 ? 'APACs' : F[i].rotulo; };
  $$('#grafFaixa [data-i]').forEach(x => { x.addEventListener('pointerenter', () => foco(+x.dataset.i)); x.addEventListener('pointerleave', () => foco(-1)); });
  if (!reduz) $$('#grafFaixa .seg-r').forEach((c, i) => c.animate([{ opacity: 0 }, { opacity: 1 }], { duration: 500, delay: 120 + i * 80, fill: 'backwards' }));
}
function procedimentos() {
  const L = S.painel.procedimentos.slice(0, 5);
  $('#procs').innerHTML = L.length ? L.map(x => { const [cod, ...resto] = x.rotulo.split(' · '), nome = resto.join(' · ');
    return `<tr><td><span class="cod n">${esc(cod)}</span>${esc(nome || '')}</td><td class="v n">${fmt(x.valor)}</td></tr>`; }).join('')
    : '<tr><td class="sem-linha">Nenhum procedimento nesta competência</td></tr>';
}
function atividade() {
  const L = S.painel.atividade;
  $('#ativ').innerHTML = L.length ? L.map(e => `<li><time>${esc(e.quando)}</time><span><b>${esc(e.setor.charAt(0) + e.setor.slice(1).toLowerCase())}</b> ${esc(e.texto)}</span></li>`).join('')
    : '<li class="sem-linha">Sem movimentos ainda.</li>';
}

/* ---------------- tabela de setores ---------------- */
function acaoPrincipal(s) {
  if (!S.usuario.analista) return null;
  if (s.estado === 'fechada') return { texto: 'Reabrir', pri: false };
  if (s.acoes.conferir) return { texto: 'Conferir', pri: s.estado === 'em_conferencia' };
  return null;
}
function tabelaFechados() {
  const p = S.painel, q = S.busca.toLowerCase(), por = new Map();
  p.fechados.filter(x => !q || x.setor.toLowerCase().includes(q)).forEach(x => { if (!por.has(x.cmpt)) por.set(x.cmpt, []); por.get(x.cmpt).push(x); });
  $('#th-sit').textContent = 'Mês';
  $('#corpo').innerHTML = [...por].map(([cmpt, L]) => `<tr class="grupo-mes"><td colspan="7"><b>${esc(L[0].mes)}</b><span>${L.length} ${L.length === 1 ? 'setor fechado' : 'setores fechados'}</span></td></tr>` +
    L.map(x => `<tr class="lin sem-detalhe" data-mes="${esc(cmpt)}"><td><div class="setor">${esc(x.setor.charAt(0) + x.setor.slice(1).toLowerCase())}</div></td>
      <td><span class="sit fechada">${esc(x.mes_curto)}</span></td><td class="oc"><div class="etapas fechada"><i class="on"></i><i class="on"></i><i class="on"></i></div></td>
      <td class="dir n">${esc(x.apacs_texto)}</td><td class="dir oc"><span class="var nd">v${esc(x.ver)}</span></td><td class="oc" style="color:var(--t3)">${esc(x.recebido_em || '—')}</td><td></td></tr>`).join('')).join('')
    || `<tr><td colspan="7"><div class="vazio">${q ? 'Nenhum setor encontrado.' : 'Nenhum setor foi fechado ainda.'}</div></td></tr>`;
  contagens();
}
function tabela() {
  $('#th-sit').textContent = 'Situação';
  if (S.filtro === 'fechada') return tabelaFechados();
  const p = S.painel, q = S.busca.toLowerCase(), f = GRUPOS[S.filtro] || GRUPOS.todos, analista = p.analista;
  const lista = p.setores.filter(s => f(s) && (!q || s.setor.toLowerCase().includes(q)));
  $('#corpo').innerHTML = lista.map(s => {
    const aberta = S.abertos.has(s.setor), a = acaoPrincipal(s), e = ETAPAS[s.estado] ?? 0, cl = !analista && s.estado === 'pendente' ? 'recebida' : (CLASSE[s.estado] || 'recebida');
    const nome = s.setor.charAt(0) + s.setor.slice(1).toLowerCase();
    return `<tr class="lin ${aberta ? 'aberta' : ''} ${analista && s.acoes.conferir ? '' : 'sem-detalhe'}" data-id="${esc(s.setor)}"><td><div class="setor"><svg class="cv"><use href="#i-cv"/></svg>${esc(nome)}</div></td>
      <td><span class="sit ${cl}">${esc(s.situacao)}</span></td><td class="oc"><div class="etapas ${cl}">${[1, 2, 3].map(k => `<i class="${e >= k ? 'on' : ''}"></i>`).join('')}</div></td>
      <td class="dir n">${esc(s.apacs_texto)}</td><td class="dir oc"><span class="var ${s.variacao === null ? 'nd' : s.variacao >= 0 ? 'up' : 'dn'}">${s.variacao === null ? '—' : fpct(s.variacao)}</span></td><td class="oc" style="color:var(--t3)">${esc(s.recebido_em || '—')}</td>
      <td class="dir">${a ? `<button class="btn ${a.pri ? 'pri' : ''} peq" data-acao="${esc(s.setor)}">${a.texto}</button>` : ''}</td></tr>
      <tr class="det ${aberta ? 'aberta' : ''}" data-det="${esc(s.setor)}"><td colspan="7"><div class="envol"><div class="dentro">${aberta ? detalhe(s) : ''}</div></div></td></tr>`;
  }).join('') || `<tr><td colspan="7"><div class="vazio">${p.vazio ? (analista ? 'Nenhum setor enviou resumo ainda.' : 'O analista ainda não publicou nenhuma competência.') : 'Nenhum setor encontrado.'}</div></td></tr>`;
  contagens();
}
function contagens() {
  const L = S.painel.setores, n = f => L.filter(GRUPOS[f]).length;
  $('#nTodos').textContent = L.length; $('#nConferir').textContent = n('conferir'); $('#nConf').textContent = n('conf'); $('#nFech').textContent = S.painel.fechados.length; $('#nPend').textContent = n('pendente');
  indFiltro();
}
function indFiltro() { const a = $('#filtros button.on'), i = $('#ind'); if (!a || !a.offsetWidth) return; i.style.width = a.offsetWidth + 'px'; i.style.transform = `translateX(${a.offsetLeft}px)`; }

function resumoDoSetor(c) {
  const por = new Map();
  c.linhas.forEach(l => { const k = l.proc, v = por.get(k) || { qtde: 0, apacs: 0 }; v.qtde += +l.qtde || 0; v.apacs += +l.apacs || 0; por.set(k, v); });
  return [...por].sort((a, b) => b[1].qtde - a[1].qtde).slice(0, 6);
}
function detalhe(s) {
  const c = S.conferencias[s.setor + S.painel.cmpt];
  if (!c) return '<div class="conteudo"><div class="vazio" style="padding:10px 0;text-align:left"><span class="gira escuro"></span> Abrindo o resumo…</div></div>';
  if (c.erro) return `<div class="conteudo"><div class="alerta-v" style="grid-column:1/-1">${esc(c.erro)}</div></div>`;
  const linhas = resumoDoSetor(c).map(([proc, v]) => `<tr><td class="n">${esc(proc)}</td><td class="dir n">${fmt(v.apacs)}</td><td class="dir n">${fmt(v.qtde)}</td></tr>`).join('');
  const problemas = c.problemas.map(t => `<div class="alerta-v">${esc(t)}</div>`).join('');
  const confirma = S.confirmando === s.setor ? `<div class="confirma">Fechar <b>${esc(s.setor)}</b> em ${esc(S.painel.rotulo)} e publicar? O painel vai para o setor e o consolidado para o master final. Depois de fechada, o setor não consegue reenviar (você pode reabrir).<div class="acoes"><button class="btn pri peq" data-ok="${esc(s.setor)}">Confirmar fechamento</button><button class="btn peq" data-cancela="1">Cancelar</button></div></div>` : '';
  const podeFechar = s.acoes.fechar && s.estado !== 'fechada';
  return `<div class="conteudo"><div><div class="sub">Procedimentos mais frequentes (${fmt(c.total_linhas)} linhas no resumo)</div>
      <table class="mini"><thead><tr><th>Procedimento</th><th class="dir">APACs</th><th class="dir">Quantidade</th></tr></thead><tbody>${linhas}</tbody></table>${problemas}
      <p class="nota-peq">Combinações com menos de 5 APACs chegam agrupadas (*) para não identificar pessoas.</p></div>
    <div><div class="ficha"><div>Versão do envio<b>v${esc(c.ver)}</b></div><div>Enviado em<b>${esc(c.gerado_em || '—')}</b></div><div>Responsável<b>${esc(c.responsavel || '—')}</b></div><div>APACs<b>${esc(c.apacs)}</b></div><div>Procedimentos<b>${esc(c.qtde)}</b></div></div>
    ${podeFechar ? `<div class="acoes"><button class="btn pri peq" data-fechar="${esc(s.setor)}">Fechar e publicar</button></div>` : ''}${confirma}</div></div>`;
}
async function abrirDetalhe(setor) {
  const s = S.painel.setores.find(x => x.setor === setor); if (!s || !s.acoes.conferir) return;
  S.abertos.add(setor);
  const chave = setor + S.painel.cmpt;
  if (!S.conferencias[chave]) {
    redesenharLinha(setor);
    const r = await comCarga(chamar('conferir', setor, S.painel.cmpt));
    S.conferencias[chave] = r.ok ? r.conferencia : { erro: r.erro };
  }
  redesenharLinha(setor);
}
function redesenharLinha(setor) {
  const l = $(`tr.lin[data-id="${CSS.escape(setor)}"]`), det = $(`tr.det[data-det="${CSS.escape(setor)}"]`); if (!l || !det) return;
  const s = S.painel.setores.find(x => x.setor === setor), aberta = S.abertos.has(setor);
  l.classList.toggle('aberta', aberta); det.classList.toggle('aberta', aberta);
  $('.dentro', det).innerHTML = aberta ? detalhe(s) : '';
}
async function fecharEPublicar(setor) {
  const b = $(`[data-ok="${CSS.escape(setor)}"]`); if (b) { b.disabled = true; b.innerHTML = '<span class="gira"></span>Publicando'; }
  const r = await comCarga(chamar('fechar_e_publicar', setor, S.painel.cmpt));
  if (!r.ok) { toast(r.erro, true); S.confirmando = null; redesenharLinha(setor); return; }
  toast(`${setor} fechada e publicada para o setor e para o master final.`);
  S.confirmando = null; S.abertos.delete(setor);
  await carregarPainel(true, S.painel.cmpt);
}
async function reabrir(setor) {
  if (!await confirmar({ titulo: 'Reabrir competência', texto: `Reabrir ${setor} em ${S.painel.rotulo}? O painel do setor e o consolidado do master final somem, e o setor poderá corrigir e reenviar.`, acao: 'Reabrir' })) return;
  const r = await comCarga(chamar('reabrir', setor, S.painel.cmpt));
  if (!r.ok) { toast(r.erro, true); return; }
  toast(`${setor} reaberta. O setor pode corrigir e reenviar.`);
  await carregarPainel(true, S.painel.cmpt);
}
$('#corpo').addEventListener('click', e => {
  const ok = e.target.closest('[data-ok]'); if (ok) { fecharEPublicar(ok.dataset.ok); return; }
  if (e.target.closest('[data-cancela]')) { const id = [...S.abertos][0]; S.confirmando = null; if (id) redesenharLinha(id); return; }
  const fe = e.target.closest('[data-fechar]'); if (fe) { S.confirmando = fe.dataset.fechar; redesenharLinha(fe.dataset.fechar); return; }
  const a = e.target.closest('[data-acao]');
  if (a) {
    e.stopPropagation(); const s = S.painel.setores.find(x => x.setor === a.dataset.acao);
    if (s.estado === 'fechada') reabrir(s.setor); else if (S.abertos.has(s.setor)) { S.abertos.delete(s.setor); redesenharLinha(s.setor); } else abrirDetalhe(s.setor);
    return;
  }
  const l = e.target.closest('tr.lin'); if (!l || l.classList.contains('sem-detalhe')) return;
  const id = l.dataset.id;
  if (S.abertos.has(id)) { S.abertos.delete(id); if (S.confirmando === id) S.confirmando = null; redesenharLinha(id); } else abrirDetalhe(id);
});

/* ---------------- cadastros e configuração ---------------- */
const tituloSetor = s => s.charAt(0) + s.slice(1).toLowerCase();
function cadastrarSetor() {
  formulario({
    titulo: 'Cadastrar setor', sub: 'O setor recebe o arquivo .cred e a senha que você definir aqui (entregue a senha em separado).',
    campos: [{ id: 'setor', rotulo: 'Código do setor', dica: 'Letras sem acento, números e _ (ex.: FATURAMENTO, FARMACIA).' }, { id: 'senha', rotulo: 'Senha do setor', tipo: 'password', dica: SENHA_DICA }, { id: 'conf', rotulo: 'Repita a senha', tipo: 'password' }],
    acao: 'Cadastrar e salvar',
    aoEnviar: async v => { const r = await chamar('cadastrar_setor', v.setor, v.senha, v.conf); if (r.ok) { toast(`Setor cadastrado. Entregue o arquivo salvo em ${r.caminho} e a senha ao setor.`); carregarPainel(true); } return r; },
  });
}
function novaCredencial() {
  const setores = (S.painel?.setores || []).map(s => s.setor);
  if (!setores.length) { toast('Cadastre um setor antes.', true); return; }
  const opcoes = setores.map(s => `<option value="${esc(s)}">${esc(tituloSetor(s))}</option>`).join('');
  const m = formulario({
    titulo: 'Nova credencial', sub: 'Gera outro arquivo .cred e outra senha e cancela a credencial anterior do setor.',
    campos: [{ id: 'senha', rotulo: 'Nova senha do setor', tipo: 'password', dica: SENHA_DICA }, { id: 'conf', rotulo: 'Repita a senha', tipo: 'password' },
      { id: 'girar', rotulo: 'Trocar também a chave de cifragem (use se a credencial antiga vazou)', tipo: 'caixa' }],
    acao: 'Gerar',
    aoEnviar: async v => { const r = await chamar('nova_credencial', $('#sel_setor').value, v.senha, v.conf, v.girar); if (r.ok) toast(`Nova credencial salva em ${r.caminho}. Entregue o arquivo e a senha ao setor.`); return r; },
  });
  $('.corpo-j', m.el).insertAdjacentHTML('afterbegin', `<label class="campo"><span>Setor</span><select id="sel_setor">${opcoes}</select></label>`);
}
async function rele() {
  const r = await chamar('rele'); if (!r.ok) { toast(r.erro, true); return; }
  const m = modal({
    titulo: 'Relé da Secretaria', sub: 'A URL termina em /exec e aparece ao publicar o app da Web no Apps Script.',
    corpo: `<label class="campo"><span>URL do relé</span><input id="c_url" value="${esc(r.url)}" autocomplete="off" spellcheck="false"></label><div class="teste-j" id="teste"></div>`,
    largura: 540,
    botoes: [{ rotulo: 'Ver hash do master', aoClicar: () => mostrarHash(r.hash, false) }, { rotulo: 'Fechar', aoClicar: x => x.fechar() },
      { rotulo: 'Salvar e testar', estilo: 'pri', aoClicar: async x => {
        x.ocupado(true); const t = $('#teste', x.el); t.className = 'teste-j'; t.textContent = 'Testando…';
        const z = await comCarga(chamar('salvar_e_testar_rele', $('#c_url', x.el).value));
        x.ocupado(false);
        t.className = 'teste-j ' + (z.ok ? 'ok' : 'erro'); t.textContent = z.ok ? z.mensagem : z.erro;
        if (z.ok) { S.usuario = z.usuario; carregarPainel(true); }
      } }],
  });
}
async function masters() {
  const analista = S.usuario.analista;
  const m = modal({
    titulo: analista ? 'Masters' : 'Minha senha', largura: analista ? 600 : 460,
    sub: analista ? 'Cada master tem a própria senha. O analista confere e publica; o final só recebe o consolidado.' : 'Aqui você troca a sua senha de acesso.',
    corpo: '<ul class="lista-m" id="lista_m"></ul>',
    botoes: [
      ...(analista ? [{ rotulo: 'Backup do cofre…', aoClicar: backup }] : []),
      { rotulo: 'Fechar', aoClicar: x => x.fechar() }],
    aoAbrir: x => {
      const barra = document.createElement('div'); barra.className = 'barra-m';
      barra.innerHTML = (analista ? '<button class="btn peq" data-m="add">Adicionar…</button>' : '') + '<button class="btn peq" data-m="senha">Trocar senha…</button>' +
        (analista ? '<button class="btn peq" data-m="rem">Remover</button><button class="btn peq" data-m="final">Cofre do final…</button>' : '');
      $('.corpo-j', x.el).appendChild(barra);
      barra.addEventListener('click', e => { const b = e.target.closest('[data-m]'); if (b) acaoMaster(b.dataset.m, x); });
      recarregarMasters();
    },
  });
  let lista = [], sel = null;
  async function recarregarMasters() {
    const r = await chamar('masters'); if (!r.ok) { m.erro(r.erro); return; }
    lista = r.masters; sel = (lista.find(x => x.voce) || lista[0])?.nome;
    const ul = $('#lista_m'); ul.innerHTML = lista.map(x => `<li data-n="${esc(x.nome)}" class="${x.nome === sel ? 'on' : ''}"><span class="av">${esc(iniciais(x.nome))}</span><b>${esc(x.nome)}</b><em class="chip ${x.papel}">${x.papel === 'final' ? 'final' : 'analista'}</em>${x.voce ? '<small>você</small>' : ''}</li>`).join('');
    $$('li', ul).forEach(li => li.addEventListener('click', () => { sel = li.dataset.n; $$('li', ul).forEach(y => y.classList.toggle('on', y === li)); }));
  }
  async function backup() { const r = await comCarga(chamar('backup_cofre')); r.ok ? m.erro('') : m.erro(r.erro); if (r.ok) toast(`Backup salvo em ${r.caminho}. Guarde-o fora deste computador.`); }
  async function acaoMaster(qual, x) {
    if (qual === 'add') {
      formulario({ titulo: 'Adicionar master', sub: 'A pessoa passa a abrir o cofre com a senha definida aqui.',
        campos: [{ id: 'nome', rotulo: 'Nome' }, { id: 'senha', rotulo: 'Senha', tipo: 'password', dica: SENHA_DICA }, { id: 'conf', rotulo: 'Repita a senha', tipo: 'password' },
          { id: 'final', rotulo: 'Master final: só recebe o consolidado que o analista publica', tipo: 'caixa' }], acao: 'Adicionar',
        aoEnviar: async v => { const r = await chamar('adicionar_master', v.nome, v.senha, v.conf, v.final); if (r.ok) { recarregarMasters(); if (v.final) x.erro('Use “Cofre do final…” para gerar o arquivo que ele vai abrir.'); } return r; } });
    } else if (qual === 'senha') {
      if (!sel) return;
      formulario({ titulo: `Trocar a senha de ${sel}`, sub: 'Vale na próxima vez que essa pessoa abrir o cofre.',
        campos: [{ id: 'senha', rotulo: 'Nova senha', tipo: 'password', dica: SENHA_DICA }, { id: 'conf', rotulo: 'Repita a senha', tipo: 'password' }], acao: 'Trocar',
        aoEnviar: async v => { const r = await chamar('trocar_senha', sel, v.senha, v.conf); if (r.ok) toast('Senha trocada.'); return r; } });
    } else if (qual === 'rem') {
      if (!sel) return;
      const r = await comCarga(chamar('remover_master', sel)); if (!r.ok) { x.erro(r.erro); return; } toast(`${sel} removido.`); recarregarMasters();
    } else if (qual === 'final') {
      const r = await comCarga(chamar('exportar_cofre_final')); if (!r.ok) { x.erro(r.erro); return; }
      x.erro(''); toast(`Cofre do final salvo em ${r.caminho}. Entregue o arquivo e, por outro caminho, a senha.`);
    }
  }
}
function avisos() {
  const L = S.painel?.avisos || [];
  modal({ titulo: 'Avisos', sub: L.length ? '' : 'Nenhum aviso agora.', corpo: L.map(t => `<div class="alerta-v">${esc(t)}</div>`).join(''), botoes: [{ rotulo: 'Fechar', estilo: 'pri', aoClicar: x => x.fechar() }] });
}

/* ---------------- conexão ---------------- */
function mostrarConexao() {
  const b = $('#conexao');
  b.classList.toggle('on', S.online); b.setAttribute('aria-checked', String(S.online));
  $('#conexao-rotulo').textContent = S.online ? 'Online' : 'Offline';
  document.body.dataset.conexao = S.online ? 'online' : 'offline';
  $('#atualizar').disabled = !S.online;
}
async function alternarConexao() {
  const r = await chamar('definir_conexao', !S.online);
  if (!r.ok) { toast(r.erro, true); return; }
  S.online = r.online; mostrarConexao();
  if (S.online) { toast('Online de novo. Atualizando os dados…'); if (S.usuario) carregarPainel(true); }
  else toast('Modo offline: só o que já está na tela. Nada é enviado ao relé.');
}

/* ---------------- dados antigos ---------------- */
async function dadosAntigos() {
  let itens = [], setores = [];
  const lista = () => itens.filter(i => !i.erro && !i.lancado);
  const m = modal({
    titulo: 'Lançar dados antigos', largura: 760,
    sub: 'Escolha planilhas Excel ou arquivos TXT do APAC de meses que já passaram. O programa resume tudo aqui (sem dados de pessoa), fecha cada mês e publica para o setor e para o master final.',
    corpo: `<div class="barra-ant"><button class="btn peq" id="ant_esc" type="button">Escolher arquivos…</button><label class="todos-ant" id="ant_todos_r" hidden>Mesmo setor para todos <select id="ant_todos"></select></label></div><div class="lista-ant" id="ant_lista"></div>`,
    botoes: [{ rotulo: 'Fechar', aoClicar: x => { chamar('descartar_dados_antigos'); x.fechar(); } },
      { rotulo: 'Lançar', estilo: 'pri', aoClicar: lancar }],
  });
  const botao = () => $$('button', $('.botoes-j', m.el)).pop();
  function desenha() {
    const L = $('#ant_lista', m.el);
    L.innerHTML = itens.length ? `<table class="mini"><thead><tr><th>Arquivo</th><th>Mês</th><th class="dir">APACs</th><th>Setor</th><th></th></tr></thead><tbody>${itens.map((i, k) => i.erro
      ? `<tr><td colspan="4"><b>${esc(i.nome)}</b><div class="ant-erro">${esc(i.erro)}</div></td><td><button class="x-ant" data-k="${k}" aria-label="Tirar da lista">×</button></td></tr>`
      : `<tr class="${i.lancado ? 'lancado' : ''}"><td><b>${esc(i.nome)}</b><small class="cod">${esc(i.formato)}</small></td><td>${esc(i.rotulo)}</td><td class="dir n">${fmt(i.apacs)}</td>
        <td>${i.lancado ? `<span class="ant-ok">Lançado em ${esc(i.setor)}</span>` : `<select data-k="${k}" class="sel-ant"><option value="">Escolher…</option>${setores.map(s => `<option value="${esc(s)}" ${s === i.setor ? 'selected' : ''}>${esc(tituloSetor(s))}</option>`).join('')}</select>${i.falha ? `<div class="ant-erro">${esc(i.falha)}</div>` : ''}`}</td>
        <td>${i.lancado ? '' : `<button class="x-ant" data-k="${k}" aria-label="Tirar da lista">×</button>`}</td></tr>`).join('')}</tbody></table>`
      : '<div class="vazio" style="padding:22px 0">Nenhum arquivo escolhido ainda.</div>';
    $('#ant_todos_r', m.el).hidden = lista().length < 2;
    const n = lista().length;
    botao().textContent = n ? `Lançar ${n} ${n === 1 ? 'mês' : 'meses'}` : 'Lançar'; botao().disabled = !n;
  }
  $('#ant_todos', m.el).innerHTML = '';
  $('#ant_lista', m.el).addEventListener('change', e => { const k = e.target.dataset.k; if (k !== undefined && e.target.matches('select')) { itens[k].setor = e.target.value; itens[k].falha = ''; } });
  $('#ant_lista', m.el).addEventListener('click', e => { const b = e.target.closest('.x-ant'); if (b) { itens.splice(+b.dataset.k, 1); desenha(); } });
  $('#ant_todos', m.el).addEventListener('change', e => { if (e.target.value) { lista().forEach(i => { i.setor = e.target.value; i.falha = ''; }); desenha(); e.target.value = ''; } });
  $('#ant_esc', m.el).addEventListener('click', async () => {
    m.ocupado(true);
    const r = await comCarga(chamar('ler_dados_antigos'));
    m.ocupado(false);
    if (!r.ok) { m.erro(r.erro); return; }
    setores = r.setores;
    $('#ant_todos', m.el).innerHTML = '<option value="">Escolher…</option>' + setores.map(s => `<option value="${esc(s)}">${esc(tituloSetor(s))}</option>`).join('');
    itens = itens.filter(i => !i.erro).concat(r.itens.map(i => ({ ...i, setor: setores.length === 1 ? setores[0] : '' })));
    if (r.cortados) m.erro(`Só os primeiros ${r.itens.length} arquivos foram lidos; lance estes e escolha os demais depois.`);
    desenha();
  });
  async function lancar(x) {
    const pend = lista();
    if (!pend.length) return;
    if (pend.some(i => !i.setor)) { x.erro('Escolha o setor de cada arquivo.'); return; }
    x.ocupado(true);
    const r = await comCarga(chamar('lancar_dados_antigos', pend.map(i => ({ id: i.id, setor: i.setor }))));
    x.ocupado(false);
    if (!r.ok) { x.erro(r.erro); return; }
    let boas = 0;
    r.resultados.forEach(z => { const i = itens.find(t => t.id === z.id); if (!i) return; if (z.ok) { i.lancado = true; boas++; } else i.falha = z.erro; });
    desenha();
    if (boas) { toast(`${boas} ${boas === 1 ? 'mês lançado' : 'meses lançados'} e publicados.`); carregarPainel(true); }
    if (boas < r.resultados.length) x.erro('Alguns arquivos não foram lançados; veja o motivo na lista.');
  }
  desenha();
}

/* ---------------- navegação e tema ---------------- */
function menuCompetencia() {
  const menu = $('#menu-comp'), L = S.painel?.competencias || [];
  menu.innerHTML = L.length ? L.map(c => `<button data-c="${esc(c.cmpt)}" class="${c.cmpt === S.painel.cmpt ? 'on' : ''}">${esc(c.rotulo)}</button>`).join('') : '<small>Sem competências ainda</small>';
  menu.classList.toggle('on');
}
function ligarEventos() {
  $$('#filtros button').forEach(b => b.addEventListener('click', () => { $$('#filtros button').forEach(x => x.classList.toggle('on', x === b)); S.filtro = b.dataset.f; if (S.painel) tabela(); }));
  $('#busca').addEventListener('input', e => { S.busca = e.target.value.trim(); if (S.painel) tabela(); });
  $('#comp').addEventListener('click', e => { e.stopPropagation(); menuCompetencia(); });
  $('#menu-comp').addEventListener('click', e => { const b = e.target.closest('[data-c]'); if (b && S.painel && b.dataset.c !== S.painel.cmpt) { S.abertos.clear(); S.confirmando = null; carregarPainel(false, b.dataset.c); } });
  $('#atualizar').addEventListener('click', () => carregarPainel(true));
  $('#conexao').addEventListener('click', alternarConexao);
  $('#sino').addEventListener('click', avisos);
  $('#nav-painel').addEventListener('click', () => carregarPainel(true));
  $('#nav-setor').addEventListener('click', cadastrarSetor);
  $('#nav-cred').addEventListener('click', novaCredencial);
  $('#nav-antigos').addEventListener('click', () => { if (!S.online) { toast('Você está offline. Volte para online para lançar dados.', true); return; } dadosAntigos(); });
  $('#nav-masters').addEventListener('click', masters);
  $('#nav-rele').addEventListener('click', rele);
  $('#sair').addEventListener('click', sair);
  addEventListener('keydown', e => { if (e.key === '/' && document.body.dataset.tela === 'app' && !['INPUT', 'SELECT'].includes(document.activeElement.tagName) && !$('.veu')) { e.preventDefault(); $('#busca').focus(); } if (e.key === 'F5') { e.preventDefault(); if (S.usuario) carregarPainel(true); } });
  addEventListener('resize', () => { clearTimeout(ligarEventos.t); ligarEventos.t = setTimeout(() => { if (S.painel) { grafico(); porSetor(); } indFiltro(); }, 150); });
  const btn = $('#euBtn'), menu = $('#menu'), fechar = () => { menu.classList.remove('on'); btn.setAttribute('aria-expanded', 'false'); $('#menu-comp').classList.remove('on'); };
  btn.addEventListener('click', e => { e.stopPropagation(); btn.setAttribute('aria-expanded', menu.classList.toggle('on')); }); addEventListener('click', fechar);
  $('#tema').addEventListener('click', () => { raiz.dataset.tema = raiz.dataset.tema === 'claro' ? 'escuro' : 'claro'; chamar('definir_tema', raiz.dataset.tema); });
  $$('#seg button').forEach(b => b.addEventListener('click', () => { S.serieN = +b.dataset.n; $$('#seg button').forEach(x => x.classList.toggle('on', x === b)); grafico(); }));
  if (window.ResizeObserver) { let rt; const ro = new ResizeObserver(() => { clearTimeout(rt); rt = setTimeout(() => { if (S.painel) { grafico(); porSetor(); } indFiltro(); }, 120); }); $$('#graf, #grafSetor').forEach(e => ro.observe(e)); }
}

async function iniciar() {
  ligarEventos();
  const pref = await chamar('preferencias');
  raiz.dataset.tema = hash.includes('claro') ? 'claro' : hash.includes('escuro') ? 'escuro' : (pref.ok ? pref.tema : 'escuro');
  const e = await chamar('estado');
  if (!e.ok) { cartaoEntrada('Penna Master', e.erro, '', []); mostrarTela('entrada'); return; }
  $('#versao').textContent = 'v' + e.versao;
  S.online = e.online !== false; mostrarConexao();
  if (e.usuario) entrouComo(e.usuario); else if (e.tem_cofre) telaLogin(); else telaPrimeiroAcesso();
}
if (window.pywebview && window.pywebview.api) iniciar(); else window.addEventListener('pywebviewready', iniciar);
})();
