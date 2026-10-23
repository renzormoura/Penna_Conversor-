// Servidor HTTP local que imita a publicacao do Apps Script (POST -> 302 -> GET do resultado) sobre o simulador.
// Serve para testar cliente_teste.py de ponta a ponta sem o Google. Nao e seguranca: so ambiente de teste.
// Uso: node relay/servidor_simulado.js <hash_do_token_master> [porta]
'use strict';

const crypto = require('node:crypto');
const http = require('node:http');

const { novoAmbiente } = require('./simulador');

const hashMaster = process.argv[2];
const porta = Number(process.argv[3] || 8787);
if (!/^[0-9a-f]{64}$/.test(hashMaster || '')) {
  console.error('Uso: node relay/servidor_simulado.js <hash_do_token_master> [porta]');
  process.exit(2);
}

const ambiente = novoAmbiente(hashMaster);
const resultados = new Map();

http
  .createServer((req, res) => {
    if (req.method === 'POST') {
      const partes = [];
      req.on('data', (p) => partes.push(p));
      req.on('end', () => {
        const saida = ambiente.contexto.doPost({ postData: { contents: Buffer.concat(partes).toString('utf8') } });
        const id = crypto.randomBytes(8).toString('hex');
        resultados.set(id, saida.getContent());
        res.writeHead(302, { Location: `/r/${id}` });
        res.end();
      });
      return;
    }
    const id = (req.url || '').replace('/r/', '');
    if (resultados.has(id)) {
      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(resultados.get(id));
      resultados.delete(id);
      return;
    }
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(ambiente.contexto.doGet().getContent());
  })
  .listen(porta, '127.0.0.1', () => console.log(`rele simulado em http://127.0.0.1:${porta}/`));
