# Dados pessoais e retenção (LGPD)

O Penna Conversor trata dados pessoais e de saúde de pacientes (dados sensíveis).
Este documento descreve **onde** eles ficam no disco e a **política de retenção
proposta**. A retenção é uma decisão do controlador (o estabelecimento): ajuste
os prazos abaixo à política dele e ao seu encarregado (DPO) antes de adotar.

## Onde ficam os dados

| Local | Conteúdo | Dado pessoal |
|---|---|---|
| `%USERPROFILE%\Penna\remessas\<AAAAMM>\<data_hora>\` (EXE) ou `dados\remessas\` (código-fonte) | cópia do TXT fiscal, `apacs.txt` (nº das APACs), `remessa.json`, comprovante (RELEXP) e demonstrativo (R0201) | **Sim, em texto puro**: o TXT e o demonstrativo trazem nome, CPF, CNS, data de nascimento e endereço |
| Pasta escolhida na exportação | TXT fiscal e fichas em PDF | Sim |
| `%LOCALAPPDATA%\PennaConversor\penna.log` | tracebacks de falhas inesperadas | Não deve conter dados de paciente; não anexe a terceiros sem conferir |
| `%LOCALAPPDATA%\PennaConversor\penna_config.json` | CNES, CGC e dados do estabelecimento | Não (dado do prestador) |

O Penna **não** grava mais o CSV `Formatado\numeracao_apac_usada.csv` (continha
nome e CPF); foi removido.

## Retenção proposta

- **Histórico de APACs (`apacs.txt`)**: manter. Alimenta o aviso 010084 (reenvio)
  e só contém números de APAC.
- **Cópia do TXT, demonstrativo e comprovante**: manter pelo prazo de auditoria
  do faturamento definido pelo estabelecimento (proposta inicial: **5 anos**) e
  depois eliminar a pasta `<AAAAMM>` correspondente.
- **Fichas em PDF e TXT exportados fora da pasta de remessas**: são cópias de
  trabalho; apagar após o envio ao DATASUS e a conferência.

A eliminação é manual (apagar a pasta da competência). Não há rotina automática.

## Envio à Secretaria

Quando o setor usa o envio à Secretaria, sai do computador **apenas um resumo agregado e cifrado** (contagem por procedimento, faixa etária, sexo e município; células com menos de 5 APACs são agrupadas). Nenhum dado pessoal de paciente é enviado. A descrição técnica e as ameaças estão em [SEGURANCA_SECRETARIA.md](SEGURANCA_SECRETARIA.md).

| Local | Conteúdo | Dado pessoal |
|---|---|---|
| `%LOCALAPPDATA%\PennaConversor\secretaria\credencial.cred` (setor) | Chave do setor, token e URL do relé, cifrados pela senha do setor | Não |
| `%LOCALAPPDATA%\PennaConversor\secretaria\fila\` (setor) | Pacotes cifrados aguardando conexão e recibos | Não |
| `%LOCALAPPDATA%\PennaConversor\master\cofre.json` (master) | Chaves dos setores e tokens, cifrados pelas senhas dos masters | Não |
| `%LOCALAPPDATA%\PennaConversor\master\cache\` (master) | Resumos já lidos, cifrados com chave derivada do cofre | Não (dado agregado) |
| Drive da conta do projeto | Arquivos cifrados com nomes neutros e metadados (setor, mês, versão, estado) | Não |

Pontos de decisão do controlador (Secretaria), com o encarregado de dados:

- **Enquadramento do resumo:** agregado e cifrado não é automaticamente "anonimizado" em sentido legal; a classificação e a base legal devem ser confirmadas.
- **Retenção:** prazo de guarda dos resumos no Drive e no cache do master (proposta inicial: o mesmo do faturamento). A eliminação é manual: apagar os arquivos da competência no Drive e a pasta `cache`.
- **Suboperador:** a conta do Google guarda arquivos cifrados; registrar a decisão de uso desse serviço.
- **Acessos:** quem é master analista, quem é master final e quem opera cada setor; revisar semestralmente. O master final só enxerga o consolidado agregado já publicado.

## Medidas recomendadas

- Manter `%USERPROFILE%` em disco criptografado (BitLocker) e com acesso restrito
  ao(s) operador(es) do faturamento.
- Não versionar nem enviar por e-mail/mensageria a pasta `Penna\remessas`; o
  `.gitignore` já exclui `dados/remessas/`, `Formatado/` e `Temp/`.
- Backups da pasta de remessas seguem o mesmo prazo e as mesmas proteções.
