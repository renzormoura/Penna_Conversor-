/**
 * Rele Penna (contrato v1, docs/secretaria/CONTRATO.md).
 *
 * Recebe e entrega pacotes ja cifrados entre os setores, o master analista e o master final, gravando-os no Drive da
 * conta que publica este script. Nao le o conteudo dos pacotes: so decide quem pode gravar ou ler onde.
 *
 * Publicacao: ver relay/README.md. Nenhum segredo vai neste arquivo; o unico valor que se preenche
 * (HASH_MASTER_INICIAL) e o hash do primeiro token de master e deve ser apagado depois de rodar iniciar().
 */

const VERSAO_CONTRATO = 1;
const LIMITE_BYTES = 2 * 1024 * 1024;
const JANELA_MS = 10 * 60 * 1000;
const ESPERA_TRAVA_MS = 20000;
const MAGIA = [80, 69, 78, 78, 65, 49]; // "PENNA1"
const RE_SETOR = /^[A-Z0-9_]{2,30}$/;
const RE_CMPT = /^\d{6}$/;
const RE_HASH = /^[0-9a-f]{64}$/;

// Estados que o master pode definir e de quais estados cada um pode partir.
const TRANSICOES = {
  em_conferencia: ['enviada', 'retificada', 'em_conferencia'],
  fechada: ['em_conferencia', 'fechada'],
  reaberta: ['fechada', 'reaberta'],
};

// Preencha uma vez, rode iniciar() e apague o valor. Obtenha o hash com: python relay/cliente_teste.py gerar-token
const HASH_MASTER_INICIAL = '';

// --- Entradas do Apps Script -------------------------------------------------

function doGet() {
  return saida_({ ok: true, servico: 'penna-rele', contrato: VERSAO_CONTRATO });
}

function doPost(e) {
  let req;
  try {
    req = JSON.parse(e.postData.contents);
  } catch (_) {
    return saida_({ ok: false, erro: 'contrato_invalido' });
  }
  const trava = LockService.getScriptLock();
  try {
    trava.waitLock(ESPERA_TRAVA_MS);
  } catch (_) {
    return saida_({ ok: false, erro: 'ocupado' });
  }
  try {
    return saida_(despachar_(req));
  } catch (erro) {
    if (!erro.codigo) {
      console.error(erro);
    }
    return saida_({ ok: false, erro: erro.codigo || 'erro_interno' });
  } finally {
    trava.releaseLock();
  }
}

// Rodar uma vez, a partir do editor, depois de preencher HASH_MASTER_INICIAL.
function iniciar() {
  if (!RE_HASH.test(HASH_MASTER_INICIAL)) {
    throw new Error('Preencha HASH_MASTER_INICIAL com o hash gerado por gerar-token (64 caracteres hexadecimais).');
  }
  const props = props_();
  if (!props.getProperty('RAIZ_ID')) {
    const raiz = DriveApp.createFolder('PENNA_SECRETARIA');
    raiz.createFolder('entrada');
    raiz.createFolder('saida');
    props.setProperty('RAIZ_ID', raiz.getId());
  }
  gravarJson_('tok:' + HASH_MASTER_INICIAL, { perfil: 'master', nome: 'master inicial', ativo: true, criado_em: agora_() });
  console.log('Rele iniciado. Apague o valor de HASH_MASTER_INICIAL do codigo.');
}

// --- Despacho e autenticacao -------------------------------------------------

function despachar_(req) {
  if (!req || req.v !== VERSAO_CONTRATO) {
    falha_('contrato_invalido');
  }
  if (typeof req.op !== 'string' || !Object.prototype.hasOwnProperty.call(OPERACOES, req.op)) {
    falha_('operacao_invalida');
  }
  const ts = Number(req.ts);
  if (!isFinite(ts) || Math.abs(Date.now() - ts) > JANELA_MS) {
    falha_('relogio_fora');
  }
  if (typeof req.token !== 'string' || req.token.length < 20 || req.token.length > 200) {
    falha_('nao_autorizado');
  }
  const hash = sha256Hex_(req.token);
  const registro = lerJson_('tok:' + hash);
  if (!registro || !registro.ativo) {
    falha_('nao_autorizado');
  }
  const operacao = OPERACOES[req.op];
  if (operacao.perfis.indexOf(registro.perfil) < 0) {
    falha_('proibido');
  }
  const quem = { perfil: registro.perfil, setor: registro.setor || null, nome: registro.nome || '', hash: hash };
  console.log(req.op + ' ' + quem.perfil + ' ' + (quem.setor || quem.nome));
  return Object.assign({ ok: true }, operacao.executar(req, quem));
}

// --- Operacoes ---------------------------------------------------------------

function opPing_(req, quem) {
  return { servico: 'penna-rele', perfil: quem.perfil, setor: quem.setor };
}

function opEnviar_(req, quem) {
  return gravarEntrada_(quem.setor, req);
}

// Lancamento de dados antigos: o master analista entrega, em nome de um setor, o resumo de uma competencia passada.
// O pacote ja chega cifrado com a chave desse setor (o relé nunca le o conteudo) e segue o fluxo normal de conferencia.
function opImportar_(req, quem) {
  return gravarEntrada_(exigirSetor_(req.setor), req);
}

function gravarEntrada_(setor, req) {
  const cmpt = exigirCmpt_(req.cmpt);
  const ver = exigirVersao_(req.ver);
  const bytes = decodificar_(req.dados);
  const chave = 'est:' + setor + ':' + cmpt;
  const anterior = lerJson_(chave);
  if (anterior) {
    if (anterior.estado === 'fechada') {
      falha_('competencia_fechada');
    }
    if (ver <= anterior.ver) {
      falha_('versao_antiga');
    }
  }
  gravarArquivo_(pasta_('entrada', setor), cmpt + '_v' + ver + '.penna', bytes);
  const registro = {
    estado: anterior && anterior.estado === 'reaberta' ? 'retificada' : 'enviada',
    ver: ver,
    recebido_em: agora_(),
    sha256: sha256Hex_(bytes),
  };
  gravarJson_(chave, registro);
  return { cmpt: cmpt, ver: ver, estado: registro.estado, recebido_em: registro.recebido_em, sha256: registro.sha256 };
}

function opStatus_(req, quem) {
  return { competencias: registros_('est:' + quem.setor + ':', null) };
}

function opPainel_(req, quem) {
  const cmpt = exigirCmpt_(req.cmpt);
  const registro = lerJson_('est:' + quem.setor + ':' + cmpt);
  if (!registro) {
    falha_('inexistente');
  }
  if (registro.estado !== 'fechada') {
    falha_('competencia_nao_fechada');
  }
  const publicado = lerJson_('pub:' + quem.setor + ':' + cmpt);
  if (!publicado) {
    falha_('nao_publicado');
  }
  const bytes = lerArquivo_(pasta_('saida', quem.setor), cmpt + '.penna');
  return { cmpt: cmpt, dados: Utilities.base64Encode(bytes), sha256: publicado.sha256 };
}

function opListar_(req, quem) {
  const cmpt = req.cmpt === undefined || req.cmpt === null ? null : exigirCmpt_(req.cmpt);
  return { competencias: registros_('est:', cmpt) };
}

function opBaixar_(req, quem) {
  const setor = exigirSetor_(req.setor);
  const cmpt = exigirCmpt_(req.cmpt);
  const registro = lerJson_('est:' + setor + ':' + cmpt);
  if (!registro) {
    falha_('inexistente');
  }
  const ver = req.ver === undefined || req.ver === null ? registro.ver : exigirVersao_(req.ver);
  const bytes = lerArquivo_(pasta_('entrada', setor), cmpt + '_v' + ver + '.penna');
  return { setor: setor, cmpt: cmpt, ver: ver, dados: Utilities.base64Encode(bytes), sha256: sha256Hex_(bytes) };
}

function opEstado_(req, quem) {
  const setor = exigirSetor_(req.setor);
  const cmpt = exigirCmpt_(req.cmpt);
  if (typeof req.estado !== 'string' || !Object.prototype.hasOwnProperty.call(TRANSICOES, req.estado)) {
    falha_('estado_invalido');
  }
  const chave = 'est:' + setor + ':' + cmpt;
  const registro = lerJson_(chave);
  if (!registro) {
    falha_('inexistente');
  }
  if (TRANSICOES[req.estado].indexOf(registro.estado) < 0) {
    falha_('estado_invalido');
  }
  registro.estado = req.estado;
  gravarJson_(chave, registro);
  if (req.estado !== 'fechada') {
    props_().deleteProperty('pub:' + setor + ':' + cmpt); // painel velho nao pode reaparecer
    props_().deleteProperty('fin:' + setor + ':' + cmpt); // nem o consolidado do master final
  }
  return { setor: setor, cmpt: cmpt, estado: registro.estado };
}

function opPublicar_(req, quem) {
  const setor = exigirSetor_(req.setor);
  const cmpt = exigirCmpt_(req.cmpt);
  const registro = lerJson_('est:' + setor + ':' + cmpt);
  if (!registro) {
    falha_('inexistente');
  }
  if (registro.estado !== 'fechada') {
    falha_('competencia_nao_fechada');
  }
  // Uma publicacao entrega as duas coisas: o painel do setor e o consolidado do master final.
  const bytes = decodificar_(req.dados);
  const consolidado = decodificar_(req.final);
  gravarArquivo_(pasta_('saida', setor), cmpt + '.penna', bytes);
  gravarArquivo_(pasta_('final', setor), cmpt + '.penna', consolidado);
  const agora = agora_();
  gravarJson_('pub:' + setor + ':' + cmpt, { sha256: sha256Hex_(bytes), publicado_em: agora });
  gravarJson_('fin:' + setor + ':' + cmpt, {
    sha256: sha256Hex_(consolidado), publicado_em: agora, ver: registro.ver, por: quem.nome,
  });
  return { setor: setor, cmpt: cmpt, sha256: sha256Hex_(bytes), publicado_em: agora };
}

function opListarFinal_(req, quem) {
  const props = props_();
  const publicados = props
    .getKeys()
    .filter(function (k) { return k.indexOf('fin:') === 0; })
    .sort()
    .map(function (k) {
      const partes = k.split(':');
      const r = JSON.parse(props.getProperty(k));
      return { setor: partes[1], cmpt: partes[2], ver: r.ver, publicado_em: r.publicado_em, sha256: r.sha256 };
    });
  return { publicados: publicados };
}

function opBaixarFinal_(req, quem) {
  const setor = exigirSetor_(req.setor);
  const cmpt = exigirCmpt_(req.cmpt);
  const registro = lerJson_('fin:' + setor + ':' + cmpt);
  if (!registro) {
    falha_('nao_publicado');
  }
  const bytes = lerArquivo_(pasta_('final', setor), cmpt + '.penna');
  return { setor: setor, cmpt: cmpt, dados: Utilities.base64Encode(bytes), sha256: registro.sha256, publicado_em: registro.publicado_em };
}

function opCadastrar_(req, quem) {
  if (typeof req.hash !== 'string' || !RE_HASH.test(req.hash)) {
    falha_('parametro_invalido');
  }
  if (req.perfil !== 'setor' && req.perfil !== 'master' && req.perfil !== 'final') {
    falha_('parametro_invalido');
  }
  const nome = typeof req.nome === 'string' ? req.nome.slice(0, 60) : '';
  const registro = { perfil: req.perfil, nome: nome, ativo: true, criado_em: agora_() };
  if (req.perfil === 'setor') {
    registro.setor = exigirSetor_(req.setor);
  }
  if (lerJson_('tok:' + req.hash)) {
    falha_('ja_existe');
  }
  gravarJson_('tok:' + req.hash, registro);
  return {};
}

function opRevogar_(req, quem) {
  if (typeof req.hash !== 'string' || !RE_HASH.test(req.hash)) {
    falha_('parametro_invalido');
  }
  if (req.hash === quem.hash) {
    falha_('proibido'); // evita o master trancar o proprio acesso
  }
  const registro = lerJson_('tok:' + req.hash);
  if (!registro) {
    falha_('inexistente');
  }
  registro.ativo = false;
  gravarJson_('tok:' + req.hash, registro);
  return {};
}

function opTokens_(req, quem) {
  const props = props_();
  const lista = props
    .getKeys()
    .filter(function (k) { return k.indexOf('tok:') === 0; })
    .sort()
    .map(function (k) {
      const r = JSON.parse(props.getProperty(k));
      return { hash8: k.slice(4, 12), perfil: r.perfil, setor: r.setor || null, nome: r.nome, ativo: r.ativo, criado_em: r.criado_em };
    });
  return { tokens: lista };
}

const OPERACOES = {
  ping: { perfis: ['setor', 'master', 'final'], executar: opPing_ },
  enviar: { perfis: ['setor'], executar: opEnviar_ },
  importar: { perfis: ['master'], executar: opImportar_ },
  status: { perfis: ['setor'], executar: opStatus_ },
  painel: { perfis: ['setor'], executar: opPainel_ },
  listar: { perfis: ['master'], executar: opListar_ },
  baixar: { perfis: ['master'], executar: opBaixar_ },
  estado: { perfis: ['master'], executar: opEstado_ },
  publicar: { perfis: ['master'], executar: opPublicar_ },
  cadastrar: { perfis: ['master'], executar: opCadastrar_ },
  revogar: { perfis: ['master'], executar: opRevogar_ },
  tokens: { perfis: ['master'], executar: opTokens_ },
  listar_final: { perfis: ['final', 'master'], executar: opListarFinal_ },
  baixar_final: { perfis: ['final', 'master'], executar: opBaixarFinal_ },
};

// --- Validacao ---------------------------------------------------------------

function falha_(codigo) {
  const erro = new Error(codigo);
  erro.codigo = codigo;
  throw erro;
}

function exigirCmpt_(valor) {
  const texto = String(valor === undefined || valor === null ? '' : valor);
  const mes = Number(texto.slice(4));
  if (!RE_CMPT.test(texto) || mes < 1 || mes > 12) {
    falha_('parametro_invalido');
  }
  return texto;
}

function exigirSetor_(valor) {
  if (typeof valor !== 'string' || !RE_SETOR.test(valor)) {
    falha_('parametro_invalido');
  }
  return valor;
}

function exigirVersao_(valor) {
  const ver = Number(valor);
  if (!Number.isInteger(ver) || ver < 1 || ver > 9999) {
    falha_('parametro_invalido');
  }
  return ver;
}

function decodificar_(dados) {
  if (typeof dados !== 'string' || dados.length === 0) {
    falha_('parametro_invalido');
  }
  if (dados.length > Math.ceil((LIMITE_BYTES * 4) / 3) + 8) {
    falha_('arquivo_grande');
  }
  let bytes;
  try {
    bytes = Utilities.base64Decode(dados);
  } catch (_) {
    falha_('parametro_invalido');
  }
  if (bytes.length > LIMITE_BYTES) {
    falha_('arquivo_grande');
  }
  if (bytes.length < 20 || MAGIA.some(function (b, i) { return bytes[i] !== b; })) {
    falha_('arquivo_invalido');
  }
  return bytes;
}

// --- Persistencia ------------------------------------------------------------

function props_() {
  return PropertiesService.getScriptProperties();
}

function agora_() {
  return new Date().toISOString();
}

function lerJson_(chave) {
  const texto = props_().getProperty(chave);
  return texto ? JSON.parse(texto) : null;
}

function gravarJson_(chave, valor) {
  props_().setProperty(chave, JSON.stringify(valor));
}

// Competencias registradas cujo nome de chave comeca por `prefixo` (opcionalmente so as de `cmpt`).
function registros_(prefixo, cmpt) {
  const props = props_();
  return props
    .getKeys()
    .filter(function (k) { return k.indexOf(prefixo) === 0; })
    .sort()
    .map(function (k) {
      const partes = k.split(':');
      const r = JSON.parse(props.getProperty(k));
      return {
        setor: partes[1],
        cmpt: partes[2],
        estado: r.estado,
        ver: r.ver,
        recebido_em: r.recebido_em,
        publicado: !!props.getProperty('pub:' + partes[1] + ':' + partes[2]),
      };
    })
    .filter(function (r) { return cmpt === null || r.cmpt === cmpt; });
}

function hex_(bytes) {
  return bytes
    .map(function (b) { return ((b < 0 ? b + 256 : b) + 0x100).toString(16).slice(1); })
    .join('');
}

function sha256Hex_(entrada) {
  return hex_(Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, entrada));
}

function subpasta_(pai, nome) {
  const it = pai.getFoldersByName(nome);
  return it.hasNext() ? it.next() : pai.createFolder(nome);
}

function pasta_(base, setor) {
  const raiz = DriveApp.getFolderById(props_().getProperty('RAIZ_ID'));
  return subpasta_(subpasta_(raiz, base), setor);
}

function gravarArquivo_(pasta, nome, bytes) {
  const antigos = pasta.getFilesByName(nome);
  while (antigos.hasNext()) {
    antigos.next().setTrashed(true);
  }
  pasta.createFile(Utilities.newBlob(bytes, 'application/octet-stream', nome));
}

function lerArquivo_(pasta, nome) {
  const it = pasta.getFilesByName(nome);
  if (!it.hasNext()) {
    falha_('inexistente');
  }
  return it.next().getBlob().getBytes();
}

function saida_(objeto) {
  return ContentService.createTextOutput(JSON.stringify(objeto)).setMimeType(ContentService.MimeType.JSON);
}
