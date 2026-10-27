# Guia da Secretaria: Penna Master

Para as pessoas (masters) da Secretaria. Há **dois tipos**:

| Tipo | O que faz |
|---|---|
| **Master analista** | Recebe os envios dos setores, confere, fecha e **publica**. Cadastra setores e outros masters. |
| **Master final** | Só recebe e vê o consolidado que o analista publicou (painel geral e lista de publicações). Não vê os envios dos setores, não confere nem publica. |

O fluxo é: **setor** envia, o **analista** confere e publica, e a publicação chega ao **setor** (o painel dele) e ao **master final** (o consolidado) ao mesmo tempo.

O **Penna Master** (`PennaMaster.exe`) fica só no computador da Secretaria. Os setores usam apenas o Penna Conversor.

## Primeiro acesso

1. Abra o PennaMaster. Informe seu nome e uma senha de **8 caracteres ou mais** (quanto mais longa, melhor: uma frase que você lembre).
2. O programa cria o **cofre** deste computador e mostra o **hash do master**. Esse hash é o que o relé usa para reconhecer você. Copie-o.
3. Publique o relé no Google (veja [relay/README.md](../relay/README.md)), colando o hash em `HASH_MASTER_INICIAL`. Ao final você terá a URL terminada em `/exec`.
4. No Master, botão **Relé**: cole a URL e clique em **Salvar e testar**. O esperado é "Relé respondeu e reconheceu este master."
5. **Faça o backup do cofre agora** (botão Masters, depois Backup do cofre) e guarde a cópia fora do computador.

## Cadastrar os outros masters

Botão **Masters** > Adicionar: nome e uma senha própria. Marque **Master final** quando a pessoa só deve receber o consolidado.

- **Outro analista:** abre o mesmo cofre com a senha dele e vê as mesmas coisas que você.
- **Master final:** depois de adicioná-lo, use **Cofre do final…** para gerar o arquivo que ele vai abrir. Esse arquivo **não tem as chaves dos setores**. Entregue-o a ele (pendrive ou pasta segura) e a senha por outro caminho. No primeiro acesso, ele escolhe **Abrir cofre recebido…** e informa a senha. Sempre que adicionar outro final, gere e entregue o arquivo de novo.

Para tirar alguém: Masters > Remover (o acesso dela ao relé é cancelado).

## Cadastrar um setor

1. Botão **Cadastrar setor**.
2. Código do setor (letras sem acento, números e `_`: `FATURAMENTO`, `FARMACIA`, `POSTO_CENTRO`...), uma senha para o setor e onde salvar o arquivo `.cred`.
3. Entregue o `.cred` e, **por outro caminho**, a senha. Orientação do uso: [GUIA_SETOR.md](GUIA_SETOR.md).

## Rotina mensal

1. **Atualizar** (F5) lista o que cada setor enviou, da competência mais recente para a mais antiga. Em destaque ficam os envios que pedem atenção (retificados e reabertos).
2. Selecione uma linha e clique em **Conferir** (ou dê dois cliques). Aparecem os totais e as linhas do resumo, com avisos de inconsistência, se houver.
3. Estando certo, **Fechar e publicar**. O programa passa a competência por "em conferência", fecha e publica: o painel do mês vai para o **setor** (com a série dos meses já fechados) e o consolidado vai para o **master final**, no mesmo ato.
4. **Painel geral** mostra todos os setores: totais do mês, quantos enviaram e quais faltam, ranking de setores, procedimentos, faixa etária, sexo e municípios. Envios ainda não fechados entram nos totais, com um aviso.

## O que o master final faz

Abre o PennaMaster com a senha dele. **Atualizar** (F5) lista o que o analista já publicou, por setor e competência; **Painel geral** mostra os totais, o ranking de setores, procedimentos, faixa etária, sexo e municípios, só das competências publicadas. Ele pode trocar a própria senha (botão **Minha senha**). Não confere, não fecha, não cadastra e não vê o que os setores enviaram antes da publicação.

## Lançar dados antigos (só o master analista)

Para trazer para o painel meses que o setor não enviou pelo Conversor: **Dados antigos** no menu lateral.

1. **Escolher arquivos…** e selecione, de uma vez, quantas planilhas Excel (`.xlsx`) ou TXT do APAC (o arquivo que o Conversor gera, com extensão do mês, como `.JUN`) quiser. O mês de cada arquivo é identificado sozinho.
2. Escolha o **setor** de cada arquivo (ou use "Mesmo setor para todos").
3. **Lançar N meses**: cada mês é resumido no seu computador (só contagens, sem dados de pessoa), enviado em nome do setor, fechado e publicado para o setor e para o master final.

Só valem meses anteriores ao atual. Se o setor já tem aquele mês fechado, o programa avisa: reabra a competência antes de lançar de novo. É preciso estar **online**, e o relé precisa estar na versão com a operação `importar` (republique o `Codigo.gs`).

## Setor errou: reabrir

Selecione a competência fechada e clique em **Reabrir**. O painel publicado some, **o consolidado do master final também é retirado**, e o setor pode corrigir e reenviar. Ao fechar e publicar de novo, o final recebe a versão corrigida. Depois da retificação, confira e feche de novo.

## Quando o setor perde a senha, a credencial vaza ou alguém sai

Botão **Nova credencial** (com a competência de um envio do setor selecionada): gera outro `.cred` com outra senha e **cancela a credencial anterior**. Marque "Trocar também a chave de cifragem" se houver chance de a credencial antiga ter sido copiada por quem não devia. Entregue o novo arquivo e a nova senha. Os envios antigos continuam legíveis para você.

## Se um master sai da Secretaria

1. Masters > Remover o nome dele (cancela o token no relé).
2. Para cada setor, **Nova credencial** com "girar a chave" (assim cópias antigas do cofre deixam de servir para os envios novos).
3. Cada master restante pode trocar a própria senha (Masters > Trocar senha).

## Cofre: backup e restauração

- **Backup:** Masters > Backup do cofre. O arquivo é cifrado e só abre com a senha de um master. Guarde cópias atualizadas depois de cadastrar setores ou masters.
- **Restaurar** (computador novo ou cofre perdido): abra o PennaMaster, clique em **Restaurar backup** na tela de primeiro acesso, escolha o arquivo e digite a senha de um master.
- **Se todos os masters esquecerem a senha e não houver backup**, o cofre não abre: seria preciso publicar outro relé e entregar novas credenciais a todos os setores.

## Relé e conta do Google

- A conta do Google do relé é o **ponto único de falha**. Mantenha a verificação em duas etapas, mais de uma pessoa na recuperação da conta e nenhum link público.
- Para atualizar o relé depois de mudar o `Codigo.gs`: Implantar > Gerenciar implantações > editar > Nova versão. A URL não muda.
- Para trocar de conta: publique um relé novo na conta nova, configure a URL nova (botão Relé) e gere **Nova credencial** para cada setor (a credencial guarda a URL).

## Onde ficam os arquivos (computador do master)

| Arquivo | O que é |
|---|---|
| `%LOCALAPPDATA%\PennaConversor\master\cofre.json` | O cofre, cifrado |
| `%LOCALAPPDATA%\PennaConversor\master\cache\` | Resumos já lidos, cifrados com chave derivada do cofre |
| `%LOCALAPPDATA%\PennaConversor\penna_master.log` | Registro de falhas, sem dado de paciente |

## Problemas comuns

| Mensagem | O que fazer |
|---|---|
| "O relé não reconheceu o token deste master" | O hash não está no relé: confira `HASH_MASTER_INICIAL` e rode `iniciar()`, ou peça a outro master para cadastrá-lo (Masters > Adicionar) |
| "O relé respondeu algo inesperado" | A implantação não está como "Qualquer pessoa" ou a URL não termina em `/exec` |
| "Configure a URL do relé antes" | Botão Relé |
| "O pacote ... foi adulterado ou cifrado com outra chave" | Peça ao setor para reenviar; confira se a credencial dele é a atual |
| "Essa mudança de situação não é permitida agora" | Só se fecha depois de "em conferência", e só se reabre o que está fechado |
