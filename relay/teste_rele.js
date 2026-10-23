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
  const publicar = () => c.chamar('publicar', c.master, { setor: 'FATURAMENTO', cmpt: '202606', dados: b64(painel) });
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
  c.chamar('publicar', c.master, { setor: 'FATURAMENTO', cmpt: '202606', dados: b64(pacote('painel')) });
  assert.equal(estado('reaberta').estado, 'reaberta');
  assert.equal(c.chamar('painel', a, { cmpt: '202606' }).erro, 'competencia_nao_fechada');
  const r = c.chamar('enviar', a, { cmpt: '202606', ver: 2, dados: b64(pacote('corrigido')) });
  assert.equal(r.estado, 'retificada');
  estado('em_conferencia');
  estado('fechada');
  assert.equal(c.chamar('painel', a, { cmpt: '202606' }).erro, 'nao_publicado', 'o painel antigo nao reaparece');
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
