// Testes do rele (Codigo.gs) com um Apps Script simulado em memoria (simulador.js).
// Rodar: node --test relay/teste_rele.js
// Cobre a logica do contrato; o comportamento real da publicacao no Google e confirmado a mao (relay/README.md).
'use strict';

const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const test = require('node:test');
const vm = require('node:vm');

const { CODIGO, sha256, novoAmbiente: novoSimulador } = require('./simulador');

function novoAmbiente(hashMaster) {
  const amb = novoSimulador(hashMaster);
  const chamar = (op, token, extra = {}, sobre = {}) => {
    const corpo = JSON.stringify({ v: 1, op, token, ts: Date.now(), ...extra, ...sobre });
    return JSON.parse(amb.contexto.doPost({ postData: { contents: corpo } }).getContent());
  };
  return { ...amb, chamar };
}

const novoToken = () => crypto.randomBytes(32).toString('base64url');
const hashDe = (token) => sha256(Buffer.from(token, 'utf8'));
const pacote = (texto = 'conteudo-cifrado-de-teste') => Buffer.concat([Buffer.from('PENNA1'), Buffer.from(texto.padEnd(30, '.'))]);
const b64 = (buf) => buf.toString('base64');

function cenario() {
  const master = novoToken();
  const amb = novoAmbiente(hashDe(master));
  const tokenSetor = (setor) => {
    const token = novoToken();
    const r = amb.chamar('cadastrar', master, { hash: hashDe(token), perfil: 'setor', setor, nome: setor });
    assert.equal(r.ok, true, JSON.stringify(r));
    return token;
  };
  return { ...amb, master, tokenSetor };
}

test('ping de master e de setor; token invalido e recusado', () => {
  const c = cenario();
  assert.deepEqual(c.chamar('ping', c.master).perfil, 'master');
  const a = c.tokenSetor('FATURAMENTO');
  const r = c.chamar('ping', a);
  assert.equal(r.perfil, 'setor');
  assert.equal(r.setor, 'FATURAMENTO');
  assert.equal(c.chamar('ping', novoToken()).erro, 'nao_autorizado');
  assert.equal(c.chamar('ping', 'curto').erro, 'nao_autorizado');
});

test('requisicao mal formada, contrato, operacao e relogio', () => {
  const c = cenario();
  const bruto = (texto) => JSON.parse(c.contexto.doPost({ postData: { contents: texto } }).getContent());
  assert.equal(bruto('{nao e json').erro, 'contrato_invalido');
  assert.equal(c.chamar('ping', c.master, {}, { v: 2 }).erro, 'contrato_invalido');
  assert.equal(c.chamar('apagar_tudo', c.master).erro, 'operacao_invalida');
  assert.equal(c.chamar('constructor', c.master).erro, 'operacao_invalida');
  assert.equal(c.chamar('ping', c.master, {}, { ts: Date.now() - 3600 * 1000 }).erro, 'relogio_fora');
  assert.equal(c.chamar('ping', c.master, {}, { ts: 'abc' }).erro, 'relogio_fora');
});

test('setor nao usa operacoes de master e master nao envia', () => {
  const c = cenario();
  const a = c.tokenSetor('FATURAMENTO');
  assert.equal(c.chamar('listar', a).erro, 'proibido');
  assert.equal(c.chamar('cadastrar', a, { hash: hashDe(novoToken()), perfil: 'master' }).erro, 'proibido');
  assert.equal(c.chamar('enviar', c.master, { cmpt: '202606', ver: 1, dados: b64(pacote()) }).erro, 'proibido');
});

test('enviar devolve recibo com hash e grava na pasta do proprio setor', () => {
  const c = cenario();
  const a = c.tokenSetor('FATURAMENTO');
  const b = c.tokenSetor('FARMACIA');
  const bytes = pacote();
  // o campo "setor" enviado pelo cliente deve ser ignorado: vale o do token
  const r = c.chamar('enviar', a, { cmpt: '202606', ver: 1, dados: b64(bytes), setor: 'FARMACIA' });
  assert.equal(r.ok, true, JSON.stringify(r));
  assert.equal(r.estado, 'enviada');
  assert.equal(r.sha256, sha256(bytes));
  const raiz = c.drive.pastas.get('pastaPENNA_SECRETARIA');
  const entrada = raiz.filhos.get('entrada');
  assert.ok(entrada.filhos.get('FATURAMENTO').arquivos.has('202606_v1.penna'));
  assert.equal(entrada.filhos.has('FARMACIA'), false);
  assert.equal(c.chamar('status', b).competencias.length, 0, 'um setor nao ve o status do outro');
  assert.equal(c.chamar('status', a).competencias[0].estado, 'enviada');
});

test('importar: so o master lanca em nome de um setor e valem as regras de versao e de fechamento', () => {
  const c = cenario();
  const a = c.tokenSetor('FATURAMENTO');
  const bytes = pacote();
  assert.equal(c.chamar('importar', a, { setor: 'FATURAMENTO', cmpt: '202501', ver: 1, dados: b64(bytes) }).erro, 'proibido');
  const r = c.chamar('importar', c.master, { setor: 'FATURAMENTO', cmpt: '202501', ver: 1, dados: b64(bytes) });
  assert.equal(r.ok, true, JSON.stringify(r));
  assert.equal(r.estado, 'enviada');
  const entrada = c.drive.pastas.get('pastaPENNA_SECRETARIA').filhos.get('entrada');
  assert.ok(entrada.filhos.get('FATURAMENTO').arquivos.has('202501_v1.penna'));
  assert.equal(c.chamar('importar', c.master, { setor: 'FATURAMENTO', cmpt: '202501', ver: 1, dados: b64(bytes) }).erro, 'versao_antiga');
  assert.equal(c.chamar('importar', c.master, { setor: 'x y', cmpt: '202501', ver: 2, dados: b64(bytes) }).erro, 'parametro_invalido');
  assert.equal(c.chamar('importar', c.master, { cmpt: '202501', ver: 2, dados: b64(bytes) }).erro, 'parametro_invalido');
  c.chamar('estado', c.master, { setor: 'FATURAMENTO', cmpt: '202501', estado: 'em_conferencia' });
  assert.equal(c.chamar('estado', c.master, { setor: 'FATURAMENTO', cmpt: '202501', estado: 'fechada' }).ok, true);
  assert.equal(c.chamar('importar', c.master, { setor: 'FATURAMENTO', cmpt: '202501', ver: 2, dados: b64(bytes) }).erro, 'competencia_fechada');
  assert.equal(c.chamar('listar', c.master).competencias.length, 1);
});

test('versao deve crescer; entradas invalidas sao recusadas', () => {
  const c = cenario();
  const a = c.tokenSetor('FATURAMENTO');
  const env = (extra) => c.chamar('enviar', a, { cmpt: '202606', ver: 1, dados: b64(pacote()), ...extra });
  assert.equal(env({}).ok, true);
  assert.equal(env({}).erro, 'versao_antiga');
  assert.equal(env({ ver: 2 }).ok, true);
  assert.equal(env({ ver: 0 }).erro, 'parametro_invalido');
  assert.equal(env({ ver: 1.5 }).erro, 'parametro_invalido');
  assert.equal(env({ cmpt: '202613' }).erro, 'parametro_invalido');
  assert.equal(env({ cmpt: '2026-06' }).erro, 'parametro_invalido');
  assert.equal(env({ ver: 3, dados: '' }).erro, 'parametro_invalido');
  assert.equal(env({ ver: 3, dados: '!!!' }).erro, 'parametro_invalido');
  assert.equal(env({ ver: 3, dados: b64(Buffer.from('sem magia no inicio do arquivo')) }).erro, 'arquivo_invalido');
  const grande = Buffer.concat([Buffer.from('PENNA1'), Buffer.alloc(2 * 1024 * 1024)]);
  assert.equal(env({ ver: 3, dados: b64(grande) }).erro, 'arquivo_grande');
});

test('ciclo de estados: conferencia, fechamento, publicacao e painel', () => {
  const c = cenario();
  const a = c.tokenSetor('FATURAMENTO');
  const b = c.tokenSetor('FARMACIA');
  const bytes = pacote('resumo-do-faturamento');
  c.chamar('enviar', a, { cmpt: '202606', ver: 1, dados: b64(bytes) });

  const baixado = c.chamar('baixar', c.master, { setor: 'FATURAMENTO', cmpt: '202606' });
  assert.equal(baixado.ok, true);
  assert.deepEqual(Buffer.from(baixado.dados, 'base64'), bytes);
  assert.equal(baixado.sha256, sha256(bytes));

  const estado = (setor, novo) => c.chamar('estado', c.master, { setor, cmpt: '202606', estado: novo });
  assert.equal(estado('FATURAMENTO', 'fechada').erro, 'estado_invalido', 'fechar exige passar pela conferencia');
  assert.equal(estado('FATURAMENTO', 'inventado').erro, 'estado_invalido');
  assert.equal(estado('FARMACIA', 'em_conferencia').erro, 'inexistente');
  assert.equal(estado('FATURAMENTO', 'em_conferencia').estado, 'em_conferencia');

  const painel = pacote('painel-do-faturamento');
  const consolidado = pacote('consolidado-do-faturamento');
  const publicar = () => c.chamar('publicar', c.master, { setor: 'FATURAMENTO', cmpt: '202606', dados: b64(painel), final: b64(consolidado) });
  assert.equal(publicar().erro, 'competencia_nao_fechada');
  assert.equal(c.chamar('painel', a, { cmpt: '202606' }).erro, 'competencia_nao_fechada');

  assert.equal(estado('FATURAMENTO', 'fechada').estado, 'fechada');
  assert.equal(c.chamar('painel', a, { cmpt: '202606' }).erro, 'nao_publicado');
  assert.equal(c.chamar('enviar', a, { cmpt: '202606', ver: 2, dados: b64(pacote()) }).erro, 'competencia_fechada');
  assert.equal(publicar().ok, true);

  const lido = c.chamar('painel', a, { cmpt: '202606' });
  assert.equal(lido.ok, true);
  assert.deepEqual(Buffer.from(lido.dados, 'base64'), painel);
  assert.equal(lido.sha256, sha256(painel));
  assert.equal(c.chamar('painel', b, { cmpt: '202606' }).erro, 'inexistente', 'outro setor nao alcanca este painel');
  assert.equal(c.chamar('status', a).competencias[0].publicado, true);
  assert.equal(c.chamar('listar', c.master, { cmpt: '202606' }).competencias.length, 1);
  assert.equal(c.chamar('listar', c.master, { cmpt: '202607' }).competencias.length, 0);
});

test('reabrir permite retificar e esconde o painel antigo', () => {
  const c = cenario();
  const a = c.tokenSetor('FATURAMENTO');
  const estado = (novo) => c.chamar('estado', c.master, { setor: 'FATURAMENTO', cmpt: '202606', estado: novo });
  c.chamar('enviar', a, { cmpt: '202606', ver: 1, dados: b64(pacote()) });
  estado('em_conferencia');
  estado('fechada');
  const publicar = () => c.chamar('publicar', c.master, { setor: 'FATURAMENTO', cmpt: '202606', dados: b64(pacote('painel')), final: b64(pacote('consolidado')) });
  assert.equal(publicar().ok, true);
  assert.equal(c.chamar('listar_final', c.master).publicados.length, 1);
  assert.equal(estado('reaberta').estado, 'reaberta');
  assert.equal(c.chamar('listar_final', c.master).publicados.length, 0, 'reabrir retira o consolidado do master final');
  assert.equal(c.chamar('painel', a, { cmpt: '202606' }).erro, 'competencia_nao_fechada');
  const r = c.chamar('enviar', a, { cmpt: '202606', ver: 2, dados: b64(pacote('corrigido')) });
  assert.equal(r.estado, 'retificada');
  estado('em_conferencia');
  estado('fechada');
  assert.equal(c.chamar('painel', a, { cmpt: '202606' }).erro, 'nao_publicado', 'o painel antigo nao reaparece');
});

test('master final so le o consolidado publicado; setor e analista tem seus limites', () => {
  const c = cenario();
  const a = c.tokenSetor('FATURAMENTO');
  const final = novoToken();
  assert.equal(c.chamar('cadastrar', c.master, { hash: hashDe(final), perfil: 'final', nome: 'Diretoria' }).ok, true);
  assert.equal(c.chamar('ping', final).perfil, 'final');

  const consolidado = pacote('consolidado-so-do-final');
  c.chamar('enviar', a, { cmpt: '202606', ver: 1, dados: b64(pacote()) });
  const estado = (novo) => c.chamar('estado', c.master, { setor: 'FATURAMENTO', cmpt: '202606', estado: novo });
  estado('em_conferencia');
  estado('fechada');
  const publicar = (extra = {}) => c.chamar('publicar', c.master, { setor: 'FATURAMENTO', cmpt: '202606', dados: b64(pacote('painel')), ...extra });
  assert.equal(publicar().erro, 'parametro_invalido', 'sem o consolidado a publicacao e recusada');
  assert.equal(c.chamar('listar_final', final).publicados.length, 0, 'recusada, nada chega ao final');
  assert.equal(publicar({ final: b64(consolidado) }).ok, true);

  const lista = c.chamar('listar_final', final).publicados;
  assert.deepEqual(lista.map((p) => [p.setor, p.cmpt, p.ver]), [['FATURAMENTO', '202606', 1]]);
  const baixado = c.chamar('baixar_final', final, { setor: 'FATURAMENTO', cmpt: '202606' });
  assert.deepEqual(Buffer.from(baixado.dados, 'base64'), consolidado);
  assert.equal(baixado.sha256, sha256(consolidado));
  assert.equal(c.chamar('baixar_final', final, { setor: 'FATURAMENTO', cmpt: '202607' }).erro, 'nao_publicado');

  // o final nao alcanca nada alem do consolidado
  for (const op of ['listar', 'baixar', 'estado', 'publicar', 'cadastrar', 'revogar', 'tokens', 'enviar', 'importar', 'status', 'painel']) {
    assert.equal(c.chamar(op, final, { setor: 'FATURAMENTO', cmpt: '202606' }).erro, 'proibido', op);
  }
  // o setor nao ve o consolidado; so o analista e o final
  assert.equal(c.chamar('listar_final', a).erro, 'proibido');
  assert.equal(c.chamar('listar_final', c.master).publicados.length, 1);
  // so o analista cadastra final
  assert.equal(c.chamar('cadastrar', final, { hash: hashDe(novoToken()), perfil: 'final' }).erro, 'proibido');
});

test('cadastrar, revogar e listar tokens', () => {
  const c = cenario();
  const a = c.tokenSetor('FATURAMENTO');
  const hash = hashDe(a);
  assert.equal(c.chamar('cadastrar', c.master, { hash, perfil: 'setor', setor: 'FATURAMENTO' }).erro, 'ja_existe');
  assert.equal(c.chamar('cadastrar', c.master, { hash: 'zz', perfil: 'setor', setor: 'X1' }).erro, 'parametro_invalido');
  assert.equal(c.chamar('cadastrar', c.master, { hash: hashDe(novoToken()), perfil: 'setor' }).erro, 'parametro_invalido');
  assert.equal(c.chamar('cadastrar', c.master, { hash: hashDe(novoToken()), perfil: 'outro' }).erro, 'parametro_invalido');

  const tokens = c.chamar('tokens', c.master).tokens;
  assert.equal(tokens.length, 2);
  assert.ok(tokens.every((t) => t.hash8.length === 8));
  assert.ok(!JSON.stringify(tokens).includes(a), 'o token em claro nunca aparece');

  assert.equal(c.chamar('revogar', c.master, { hash: hashDe(c.master) }).erro, 'proibido');
  assert.equal(c.chamar('revogar', c.master, { hash: hashDe(novoToken()) }).erro, 'inexistente');
  assert.equal(c.chamar('revogar', c.master, { hash }).ok, true);
  assert.equal(c.chamar('ping', a).erro, 'nao_autorizado');
});

test('o rele nao guarda o token em claro em lugar nenhum', () => {
  const c = cenario();
  const a = c.tokenSetor('FATURAMENTO');
  c.chamar('enviar', a, { cmpt: '202606', ver: 1, dados: b64(pacote()) });
  const guardado = JSON.stringify([...c.props.entries()]);
  assert.ok(!guardado.includes(a));
  assert.ok(!guardado.includes(c.master));
});

test('iniciar exige o hash do master inicial', () => {
  assert.throws(() => {
    const ctx = vm.createContext({ console: { log() {} } });
    vm.runInContext(CODIGO, ctx);
    ctx.iniciar();
  }, /HASH_MASTER_INICIAL/);
});
