# Roteiro de entrega do Atendimento (Fase 10)

O Atendimento entra em produção **junto com o corte do Java (F7)**, e não antes (regra M-04: o Java novo nunca roda no
banco de produção antes do corte). Até lá o FisioViewer segue atendendo os pacientes, sem mudança.
Este roteiro é o que se executa **depois** que o ensaio da F6 passou e a data do corte está marcada.

> Nada deste roteiro foi executado no servidor. O assistente nunca vê dado real: quem roda é o responsável.

## 0. Antes do dia (ensaio, sem risco)

1. No servidor do FisioViewer: `bash deploy/backup_agora.sh` e copiar o `.dump` e o `arquivos_*.tar.gz` para fora do servidor.
2. Num computador de teste, restaurar o dump numa cópia do PostgreSQL do FisioViewer (`deploy/restaurar.sh`) e extrair
   `arquivos_*.tar.gz` numa pasta `media/`.
3. Exportar da cópia: `python exportar_fisioviewer.py --postgres "..." --saida fisioviewer.json`.
4. Subir o Java **num banco de teste** (não o de produção) e ensaiar:
   `java -jar penna-web.jar --migrar-fisioviewer fisioviewer.json --media media/ --ensaio`.
   Esperado: "Conferência ... batem", todos os anexos "prontos para copiar", nenhum "RECUSADO".
5. Se recusar, ler a mensagem (login repetido, arquivo que não é PDF/JPG/PNG...) e resolver antes do dia.
6. Apagar o `fisioviewer.json` e a cópia (são dados de pacientes).

## 1. Dia do corte

1. Avisar todos: o FisioViewer e o Penna ficam fora por até 1 hora.
2. **Congelar o FisioViewer**: parar o serviço (`docker compose stop web` na pasta dele). A partir daqui ninguém digita nada nele.
3. Backup final do FisioViewer (`deploy/backup_agora.sh`) e do Penna (`./atualizar.sh --so-backup`; já inclui o banco e os
   anexos do Atendimento). Copiar os dois para fora do servidor.
4. Exportar o FisioViewer congelado: `exportar_fisioviewer.py --postgres ... --saida fisioviewer.json`, e extrair o
   `arquivos_*.tar.gz` em `media/`.
5. Fazer o corte do Java conforme `docs/migracao_spring/PLANO_SPRING_BOOT.md` (F7, passos 4 a 8) e a lista da seção 10 dele.
6. **Ensaiar de novo, agora no banco real do Penna**: `java -jar penna-web.jar --migrar-fisioviewer fisioviewer.json --media media/ --ensaio`
   (dentro do contêiner: `docker compose exec penna-web ...`, com os arquivos copiados para dentro). Nada é gravado.
7. **Migrar de verdade**: o mesmo comando com `--senhas /var/penna/senhas.txt` no lugar de `--ensaio`. Esperado: "GRAVADO".
   Se vier "RECUSADO", **nada foi gravado**: corrigir e repetir.
8. Pegar o `senhas.txt`, passar a senha provisória a cada pessoa (pessoalmente), e **apagar** o arquivo e o `fisioviewer.json`.
9. Teste de fumaça do Atendimento (seção 2).
10. Reabrir o acesso (túnel Cloudflare, com Cloudflare Access na frente).

## 2. Teste de fumaça do Atendimento (um usuário de cada perfil)

- [ ] Coordenação da Fisioterapia entra com a senha provisória e é obrigada a trocar a senha
- [ ] Funcionária da Fisioterapia entra, troca a senha, vê agenda, fila e pacientes; **não** vê Configurações nem Auditoria
- [ ] Coordenação do CI **não** enxerga nenhum paciente da Fisioterapia (busca pelo nome de um paciente conhecido)
- [ ] Administrador do Penna vê o seletor de setor e consegue alternar entre Fisioterapia e CI
- [ ] Contagens da fila por tratamento iguais às que o FisioViewer mostrava antes do congelamento
- [ ] Abrir a ficha de um paciente conhecido: histórico, encaminhamentos e tratamentos iguais
- [ ] Abrir uma foto/PDF de um encaminhamento antigo
- [ ] Agendar, marcar Atendido, desfazer; o atendimento aparece (e some) em Atendimentos recebidos (só de 2027 em diante)
- [ ] Imprimir comprovante e fila em PDF
- [ ] Dashboard abre e mostra os números do setor
- [ ] Auditoria mostra as ações do teste, com o nome de quem fez

## 3. Depois do corte

- O FisioViewer **fica desligado, não apagado**, por pelo menos quatro semanas (o mesmo prazo de volta do corte).
  O volume do banco dele e o `.dump` do último backup ficam guardados.
- Backup diário do Penna (`./atualizar.sh --so-backup` no cron) já copia o banco **e** os anexos do Atendimento.
  Copiar a pasta `backups/` para outro lugar de vez em quando.
- Quem mexe nas configurações do setor é a coordenação (menu Configurações): tratamentos, indicações, unidades, motivos,
  bairros e equipe.

## 4. Volta (se precisar)

- **Antes** de reabrir o acesso: parar o Penna Java, subir de novo o FisioViewer (`docker compose start web` na pasta dele).
  Nada foi digitado no Penna ainda; nada se perde.
- **Depois** que o pessoal já digitou no Penna: voltar para o FisioViewer perde o que foi digitado desde o corte. Decidir caso
  a caso; o ideal é corrigir para a frente, não voltar.

## 5. Cuidados (LGPD)

- `fisioviewer.json`, `media/` e `senhas.txt` têm dados pessoais ou senhas: nunca no Git (já estão no `.gitignore`), nunca por
  e-mail ou mensageiro, e apagar depois de usar.
- A Cloudflare Access deve exigir login antes de qualquer página; o Atendimento tem o próprio login por cima.
- As contas migradas entram no Penna com perfil "digitador" e setor "ATENDIMENTO", que não casa com nenhum setor de ficha
  do faturamento: elas não veem dados de APAC. Conferir isso no dia do corte (item da seção 2 do plano do Spring: "digitador
  vê só o próprio setor").
