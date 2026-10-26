# Implantação do envio à Secretaria

Checklist para colocar o Penna Conversor (setores) e o Penna Master (Secretaria) em uso. Cada item tem um responsável sugerido e um critério de pronto.

## 1. Antes de começar

| Item | Responsável | Pronto quando |
|---|---|---|
| Conta Google **própria do projeto** (nome neutro, não pessoal), com verificação em duas etapas | Faturamento + TIC | A conta abre com o segundo fator |
| Recuperação da conta com e-mail e telefone de **mais de uma pessoa** | TIC | Duas pessoas conseguem recuperar a conta |
| Parecer da Procuradoria e do encarregado de dados sobre enviar resumos agregados e cifrados por um serviço de terceiros (veja [SEGURANCA_SECRETARIA.md](SEGURANCA_SECRETARIA.md) e [LGPD.md](LGPD.md)) | Procuradoria / DPO | Parecer registrado |
| Definir quem serão os 2 ou 3 masters | Coordenações | Nomes definidos |
| Lista dos setores e dos códigos (`FATURAMENTO`, `FARMACIA`...) e de quem opera cada um | Coordenações | Planilha de setores pronta |

## 2. Relé (uma vez)

1. Master cria o cofre e copia o hash (veja [GUIA_SECRETARIA.md](GUIA_SECRETARIA.md)).
2. Publicar o relé conforme [relay/README.md](../relay/README.md): colar `Codigo.gs`, preencher o hash, executar `iniciar()`, apagar o hash, implantar como App da Web (Executar como: Eu; Acesso: Qualquer pessoa).
3. Configurar a URL no Master (botão Relé) e testar.
4. Anotar a URL e o dia da publicação num lugar da Secretaria (a URL não é segredo forte, mas é necessária para refazer o relé).

## 3. Master

- [ ] PennaMaster instalado só nos computadores dos masters (copiar o `PennaMaster.exe`).
- [ ] **WebView2 Runtime** presente nesses computadores (Windows 11 já traz). Sem ele o Master abre a janela antiga; para instalar, use o instalador gratuito da Microsoft (link no `janela.py`/README).
- [ ] Cofre criado e **backup guardado fora do computador** (pendrive da Secretaria).
- [ ] Os demais masters adicionados, cada um com senha própria; marcar **Master final** em quem só recebe o consolidado.
- [ ] Para cada master final: **Cofre do final…** gerado e entregue (com a senha por outro caminho); ele abre com **Abrir cofre recebido…**.
- [ ] Cada master consegue abrir o cofre com a própria senha.
- [ ] Teste do final: depois de uma publicação do analista, **Atualizar** no final lista a competência; antes, não lista nada.
- [ ] Teste do botão Relé com resultado verde.

## 4. Piloto com um setor (Faturamento)

1. Cadastrar o setor e entregar o `.cred` e a senha (por caminhos diferentes).
2. Setor instala o Conversor atualizado (`PennaConversor.exe`, versão mostrada no rodapé).
3. Setor envia **uma competência real** (o envio leva só totais).
4. Master confere, compara com a planilha do setor e fecha.
5. Setor abre o painel.
6. Registrar o resultado: conferem os números? Quanto tempo levou? Algo confuso?

Critérios para seguir: totais do painel iguais aos da planilha (APACs e procedimentos); setor conseguiu enviar sem ajuda; master conseguiu conferir e fechar; nenhuma mensagem sem explicação.

## 5. Provas de falha (antes de ampliar)

- [ ] Enviar sem internet e depois reenviar pelo Status.
- [ ] Reabrir, corrigir e reenviar (versão 2, "Retificada").
- [ ] Tentar enviar com credencial cancelada (deve ser recusada).
- [ ] Restaurar o cofre de backup em outro computador.
- [ ] Setor esquecer a senha: gerar Nova credencial.

## 6. Ampliação

Um setor por vez, no mesmo roteiro do piloto. Para cada setor:

- [ ] Cadastro, `.cred` e senha entregues.
- [ ] Operador treinado com o [GUIA_SETOR.md](GUIA_SETOR.md).
- [ ] Primeiro envio conferido pelo master.

## 7. Operação mensal

| Quando | O quê | Quem |
|---|---|---|
| Até o prazo combinado do mês | Setores enviam o resumo | Setores |
| Depois do prazo | Master atualiza, vê quem não enviou (Painel geral > "faltam") e cobra | Master |
| Conferência | Conferir cada envio e fechar e publicar | Master |
| Mensal | Backup do cofre se houve mudança (setor ou master novo) | Master |
| Quando alguém sai | Nova credencial do setor (e remoção do master, se for o caso) | Master |
| Semestral | Rever quem tem acesso (masters e operadores) e testar a restauração do backup | Coordenações |

## 8. Riscos aceitos

- **A conta do Google é ponto único de falha.** Se ela for bloqueada, os envios ficam na fila dos setores até o relé voltar; para trocar de conta, publica-se outro relé e geram-se novas credenciais. Os resumos que o Master já leu ficam no cache cifrado dele.
- **A senha é do setor, não da pessoa.** Não há como saber quem enviou; o campo "responsável" do resumo é só registro.
- **Não há bloqueio por tentativas de senha** (o programa funciona sem servidor). A defesa é a senha longa e a função de derivação lenta.
- **O relé não limita frequência** além das cotas do Apps Script.

## 9. Se der errado

| Situação | Ação |
|---|---|
| Relé fora do ar | Os setores continuam enviando: tudo vai para a fila e segue quando voltar |
| Conta do Google comprometida | Trocar a senha, encerrar as sessões, publicar um relé novo e gerar Nova credencial para todos os setores |
| Cofre perdido | Restaurar do backup; sem backup, publicar relé novo e refazer as credenciais |
| Resumo errado já fechado | Reabrir, o setor corrige e reenvia, conferir e fechar de novo |
