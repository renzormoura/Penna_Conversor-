// Apps Script simulado em memoria: carrega relay/Codigo.gs num contexto isolado do Node.
'use strict';

const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const CODIGO = fs.readFileSync(path.join(__dirname, 'Codigo.gs'), 'utf8');

const comSinal = (buf) => Array.from(buf, (b) => (b > 127 ? b - 256 : b));
const semSinal = (arr) => Buffer.from(arr.map((b) => b & 0xff));
const sha256 = (buf) => crypto.createHash('sha256').update(buf).digest('hex');
const iterador = (itens) => {
  let i = 0;
  return { hasNext: () => i < itens.length, next: () => itens[i++] };
};

function novoDrive() {
  let seq = 0;
  const pastas = new Map();
  const criar = (nome) => {
    const pasta = {
      nome,
      filhos: new Map(),
      arquivos: new Map(),
      getId: () => `pasta${nome}`,
      createFolder(n) {
        const filha = criar(n);
        this.filhos.set(n, filha);
        return filha;
      },
      getFoldersByName(n) {
        return iterador(this.filhos.has(n) ? [this.filhos.get(n)] : []);
      },
      getFilesByName(n) {
        return iterador(this.arquivos.has(n) ? [this.arquivos.get(n)] : []);
      },
      createFile(blob) {
        const arquivo = {
          bytes: blob.bytes,
          getBlob: () => ({ getBytes: () => blob.bytes }),
          setTrashed: () => pasta.arquivos.delete(blob.name),
        };
        this.arquivos.set(blob.name, arquivo);
        return arquivo;
      },
    };
    seq += 1;
    pastas.set(pasta.getId(), pasta);
    return pasta;
  };
  return { criar, pastas, seq: () => seq };
}

function novoAmbiente(hashMaster) {
  const props = new Map();
  const drive = novoDrive();
  const contexto = vm.createContext({
    console: { log() {}, error() {} },
    PropertiesService: {
      getScriptProperties: () => ({
        getProperty: (k) => (props.has(k) ? props.get(k) : null),
        setProperty: (k, v) => props.set(k, v),
        getKeys: () => [...props.keys()],
        deleteProperty: (k) => props.delete(k),
      }),
    },
    LockService: { getScriptLock: () => ({ waitLock() {}, releaseLock() {} }) },
    DriveApp: {
      createFolder: (n) => drive.criar(n),
      getFolderById: (id) => drive.pastas.get(id),
    },
    ContentService: {
      MimeType: { JSON: 'json' },
      createTextOutput: (texto) => ({ setMimeType() { return this; }, getContent: () => texto }),
    },
    Utilities: {
      DigestAlgorithm: { SHA_256: 'sha256' },
      computeDigest: (_alg, entrada) => {
        const dados = typeof entrada === 'string' ? Buffer.from(entrada, 'utf8') : semSinal(entrada);
        return comSinal(crypto.createHash('sha256').update(dados).digest());
      },
      base64Decode: (texto) => {
        if (!/^[A-Za-z0-9+/]*={0,2}$/.test(texto)) throw new Error('base64 invalido');
        return comSinal(Buffer.from(texto, 'base64'));
      },
      base64Encode: (bytes) => semSinal(bytes).toString('base64'),
      newBlob: (bytes, tipo, nome) => ({ bytes, tipo, name: nome }),
    },
  });
  const marcador = "const HASH_MASTER_INICIAL = '';";
  assert.ok(CODIGO.includes(marcador), 'marcador do hash inicial nao encontrado em Codigo.gs');
  vm.runInContext(CODIGO.replace(marcador, `const HASH_MASTER_INICIAL = '${hashMaster}';`), contexto);
  contexto.iniciar();
  return { contexto, drive, props };
}

module.exports = { CODIGO, comSinal, semSinal, sha256, novoAmbiente };
