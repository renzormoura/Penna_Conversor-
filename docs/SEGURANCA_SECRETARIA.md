# Segurança do envio à Secretaria

O que o sistema protege, como, e o que ele **não** faz. Serve de base para o parecer da Procuradoria e do encarregado de dados.

## O que trafega e o que fica

- **Sai do computador do setor:** apenas um resumo agregado (contagem por procedimento, faixa etária, sexo e município), cifrado. Nunca nome, CPF, CNS, endereço, número de APAC ou data de nascimento.
- **Combinações com menos de 5 APACs** são agrupadas antes do envio, para o dado não apontar para uma pessoa.
- **No Google** ficam apenas arquivos cifrados, com nomes neutros (`AAAAMM_vN.penna`), e metadados mínimos (setor, mês, versão, estado e hora).
- **Dados pessoais de pacientes não passam por nenhum servidor**: continuam só nos computadores dos setores, como antes (veja [LGPD.md](LGPD.md)).

## Controles

| Controle | Como funciona |
|---|---|
| Cifragem | AES-256-GCM com chave do setor; o cabeçalho (setor, mês, versão) é autenticado: trocar qualquer um invalida o arquivo |
| Chaves | Uma por setor, geradas no cofre do master; giram a pedido (as antigas continuam abrindo envios antigos) |
| Senha do setor | Abre a credencial `.cred` (chave, token e URL do relé); derivação Argon2id (128 MiB, 4 passadas); não há tabela de senhas |
| Cofre do master | Chave-mestra cifrando o conteúdo; cada master tem a própria senha; adicionar, remover ou trocar senha não afeta os outros |
| Dois tipos de master | O **analista** abre as chaves dos setores; o **final** só tem a chave do final. O arquivo entregue ao final não contém o conteúdo do analista. No relé, o perfil `final` só chama `listar_final` e `baixar_final` |
| Consolidado do final | Cifrado com a chave do final (AES-256-GCM, cabeçalho autenticado); é o resumo agregado já sem dado pessoal; reabrir a competência o retira do relé |
| Autorização no relé | Cada setor tem um token; o relé guarda só o hash e deduz o setor **do token** (o setor não escolhe onde grava nem o que lê) |
| Revogação | Desativar o token no relé vale na hora |
| Versões | Cada envio tem versão crescente; vale o último; competência fechada não aceita envio |
| Conferência | O master abre o pacote, confere setor, mês e versão contra o registrado no relé e descarta divergências |
| Entradas do relé | O Master ignora itens fora do formato (setor/mês), para um relé comprometido não injetar nomes de arquivo |
| Cache do master | Resumos já lidos ficam cifrados com chave derivada do cofre |
| Fila do setor | Guarda o pacote já cifrado até o recibo do relé; escrita atômica |
| Transporte | HTTPS obrigatório (exceção só para teste em `localhost`) |
| Logs | Só falhas; não registram token, senha, chave nem dado de paciente |

## Ameaças e respostas

| Ameaça | O que acontece | Resposta |
|---|---|---|
| Vazamento da conta ou do Drive do Google | O atacante vê arquivos cifrados e metadados | Sem a chave do setor não lê o conteúdo; trocar a senha da conta, publicar relé novo e gerar novas credenciais |
| Relé adulterado ou mal-intencionado | Pode recusar, apagar ou trocar arquivos | Adulteração é detectada (cifra autenticada, cabeçalho conferido); recusa e perda são visíveis nos Status e na conferência |
| Computador de um setor roubado | A credencial depende da senha; a fila tem só pacotes cifrados | Nova credencial do setor (cancela o token antigo); girar a chave se houver dúvida |
| Senha do setor compartilhada ou vazada | Quem a tem consegue enviar como o setor | Nova credencial; a senha é do setor, então vale orientar o uso |
| Funcionário sai do setor | Ainda sabe a senha | Nova credencial |
| Master final vê além do combinado | Só abre o consolidado (resumo agregado) das competências publicadas; não tem as chaves dos setores nem acesso às operações do analista no relé | Nenhuma ação extra; se o arquivo dele vazar, remover o master (cancela o token) e gerar o cofre do final de novo |
| Master sai | Pode ter cópia do cofre e do token | Remover o master (cancela o token) e girar as chaves de todos os setores com Nova credencial |
| Computador de um master roubado | O cofre é cifrado; o cache também | Remover o master e girar as chaves, como acima |
| Tentativa de adivinhar a senha de uma `.cred` copiada | Possível offline (sem bloqueio por tentativas) | Senha longa e derivação lenta; Nova credencial se houver suspeita |
| Reidentificação por números pequenos | Células com menos de 5 APACs são agrupadas; ainda assim, municípios pequenos e procedimentos raros merecem cuidado | Revisar o limite mínimo e os campos enviados com o encarregado de dados |
| Adulteração em trânsito | Não alcança: HTTPS e cifra autenticada | — |

## Limites assumidos

1. **Sem bloqueio por tentativas de senha**: não existe servidor próprio. O que protege é o comprimento da senha e o custo da derivação. O programa exige no mínimo 8 caracteres, mas senhas curtas resistem pouco a um ataque offline sobre uma credencial copiada: oriente frases longas, sobretudo para os masters.
2. **A senha é do setor, não da pessoa**: não há como atribuir um envio a quem digitou. O campo "responsável" do resumo é só registro.
3. **O relé é de terceiros** (Google Apps Script): disponibilidade, cotas e termos de uso são do Google. A conta é ponto único de falha.
4. **Remover um master não anula cópias antigas do cofre** que ele já tenha: por isso a resposta inclui girar as chaves e cancelar o token.
5. **Não há auditoria própria** além do log de execuções do Apps Script.
6. **O relé não limita a frequência** de chamadas além das cotas do Google; tamanho e formato são limitados.
7. **Resumos não são dados anônimos por definição legal**: a classificação (anonimizado ou pseudonimizado) e a base legal devem ser confirmadas pela Procuradoria e pelo encarregado.

## Para o parecer

Pontos a confirmar por escrito:

- uso de uma conta Google do projeto, com os cuidados acima, para guardar arquivos cifrados;
- o mínimo de 5 APACs por célula e os campos do resumo (procedimento, faixa etária, sexo, município);
- quem pode ser master e como se registra a entrada e a saída dessas pessoas;
- prazo de guarda dos resumos no Drive e no cache do master;
- procedimento a seguir em caso de incidente (acima).
