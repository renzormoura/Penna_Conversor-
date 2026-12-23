# Atendimento (FisioViewer dentro do Penna): de onde continuar

Escrito em 19/12/2026. Leia junto com `PLANO_MODULO_ATENDIMENTO.md` (plano e decisões) e
`ROTEIRO_ENTREGA_ATENDIMENTO.md` (dia do corte).

## Onde está

- Tudo na branch **`integracao-atendimento`** deste repositório (a `main` não tem o Atendimento).
- Enviados ao GitHub: `c0064d0` (fases 1 a 8) e `213face` (fases 9 e 10). Não há pull request aberto.
- Código: `java/penna-web/src/main/java/br/com/penna/web/atendimento/`, telas em `resources/templates/atendimento/`,
  migração dos dados em `ferramentas/migracao/`.

## Última mudança (ainda SEM commit)

Pedidos: o início deve ser como no FisioViewer, e todos caem nele ao abrir o link.

- Início novo: `InicioServico.java`, `inicio.html`, `janela.html` (janela usada também pela Agenda).
- `/` leva ao `/atendimento`; o Penna (APAC) fica em `/?penna` (`AbrirNoInicio.java`). Continuam no Penna: instalação
  sem usuários e quem entrou sem perfil de atendimento.
- `AgendaWebTest` passou. **Falta**: o resultado do `./mvnw -B verify` completo (paridade com o Python), olhar a tela
  nova no navegador e fazer o commit.

O faturamento recebe atendimentos desde 01/01/2027. Só o ambiente de teste antecipa, com `PENNA_FATURAMENTO_DESDE=2026-12-01`;
em produção essa variável não deve existir.

## BPA no lugar do BPA-Mag (sem commit)

O caminho é Penna → SIA → Transmissor. O Penna faz o que o BPA-Mag fazia; o SIA continua (só ele gera o `.DTS`).

- **Conferir e gerar** (`BpaControlador`, `BpaServico`): junta os "Atendido" da agenda e a digitação (`Producao`), confere,
  gera tudo ou só PAB/MAC, recibo, desfazer e "o SIA recusou" (a linha volta com o motivo até alguém marcar "Já corrigi").
- **Digitar** (`BpaDigitacaoControlador`, `LancamentosServico`): BPA-I e BPA-C; grava com erro, mantém o cabeçalho, repete a linha.
- **Importar**: remessa de qualquer sistema (`LeitorBpa`) e a base do CNES (`BaseCnes`, os LFCES que o APAC também usa).
- **Consultar tabelas**: SIGTAP do mês (`TabelaSigtap`) e listas públicas em `resources/tabelas-sus` (`DominiosSus`).
- **Relatório** (`RelatorioBpa`): erros, glosa de quantidade, prévia de valor, por CNES; imprime e baixa CSV.
- `ArquivoBpa` monta o TXT no layout do DATASUS. Migrações `V7__bpa.sql` e `V8__bpa_completo.sql`.
- Só avisam, não impedem: sexo diferente (como no BPA-Mag desde a 02.89) e vínculo que não está na base do CNES.
- Ficou de fora: procedimento excludente (não há par para BPA na tabela do SUS), período maior dos procedimentos com atributo
  029, cópia de segurança (é a do banco do servidor) e exportar cadastros (o banco é um só).
- **Setores e tratamentos** (`SetoresControlador`, `SetoresServico`, Configurações): o faturamento cria, renomeia e desativa setores
  (com o CNES) e, no setor escolhido, cria e edita os tratamentos com os códigos do BPA. O `slug` nasce do nome e nunca muda; o CEOF
  não pode ser desativado. A coordenação continua editando os tratamentos do próprio setor, sem ver os códigos; a equipe é só dela.
- **Falta**: importar um arquivo no SIA de verdade, os códigos reais (só na tela, nunca no Git) e saber se o CEOF usa BPA.

- **Revisão geral (23/12/2026), corrigida**: a sessão confere a conta no banco a cada pedido (desativar ou trocar a senha derruba
  quem está dentro); "Atendido"/"Faltou" não valem em dia futuro; o mesmo paciente não tem dois horários no mesmo dia e hora, e o BPA
  segura repetido e data futura; todo erro do Atendimento vira mensagem (`PaginaDeErro`, `TratadorDoAtendimento`); PDF de 22 mil
  pacientes em cerca de 1 s. Servidor Java: `docker-compose.java.yml` (só no corte, F7). Os testes de faturamento usam
  "hoje" = 01/08/2027 (`hojeDeTeste`).
- **CI do GitHub**: causas achadas e corrigidas (PDFs de referência fora do Git, caminhos do Windows no Linux, `lxml` e `httpx`
  ausentes). O passo `discover -s tests` falhava lá e nunca falhou aqui: se repetir, o nome do teste sai no resumo da execução.
- **Fora, por decisão do usuário**: exigir senha mais forte.

## Como o usuário trabalha

- Antes de programar, montar o plano; antes de decisão importante, consultar.
- Commit e push só quando pedir. Nada vai para o servidor sem backup e aprovação.
- O código Python do Penna e o `app.js` da página não mudam. Java novo não roda no banco de produção antes do corte (F7).
- Dados de pacientes são sensíveis (LGPD): não sair da máquina nem entrar no Git.

## Pendências

- Ensaio da migração com o dump do PostgreSQL e a pasta `media` do servidor do FisioViewer (o usuário fornece).
- Corte para o Java (F7), pelo roteiro.
- Renomear a pasta `PENNA_CONVERSOR` para `PENNA`.
- Apagar `C:\Projetos\PENNA_antiga_para_apagar` **somente** quando o usuário disser "pode apagar".

## Sistema original

O FisioViewer (Django) continua em `C:\Projetos\Fisioviewer` e é o que está **em uso com pacientes reais**. Não foi
apagado nem movido: serve de referência e é a origem da migração.
