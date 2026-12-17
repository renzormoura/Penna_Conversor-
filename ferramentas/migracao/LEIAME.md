# Migração do FisioViewer para o Atendimento do Penna (Fase 9)

Dois passos. O primeiro só LÊ o FisioViewer; o segundo grava no Penna, e só em banco sem pacientes do Atendimento.
Os arquivos gerados têm dados de pacientes (LGPD): guarde com cuidado e apague depois.

1. **Exportar** (no computador/servidor do FisioViewer; precisa de Python 3.9+, e `psycopg` se for PostgreSQL):

   ```
   python exportar_fisioviewer.py --sqlite C:/caminho/db.sqlite3 --saida fisioviewer.json
   python exportar_fisioviewer.py --postgres "host=... dbname=... user=... password=..." --saida fisioviewer.json
   ```

2. **Ensaiar** no Penna (não grava nada; mostra o relatório e a conferência setor por setor):

   ```
   java -jar penna-web.jar --migrar-fisioviewer fisioviewer.json --ensaio
   ```

3. **Migrar de verdade**: só depois de ensaio sem recusa, com backup do banco do Penna e no dia do corte (regra M-04):

   ```
   java -jar penna-web.jar --migrar-fisioviewer fisioviewer.json --senhas senhas.txt
   ```

## O que acontece
- Tudo numa transação: se qualquer contagem não bater (pacientes, encaminhamentos, tratamentos por situação, eventos por
  tipo, agenda por resultado, retratos), **nada é gravado**.
- Setores casam pelo identificador ou pelo nome (o CI é `centro-integrado` no FisioViewer e `ci` no Penna).
- Os ids são refeitos; horários voltam para o horário de Brasília.
- Cada usuário (coordenação e funcionários) vira uma conta do Penna com o mesmo login, senha provisória gerada e troca
  obrigatória no primeiro acesso. As senhas vão para o arquivo de `--senhas`: entregue a cada pessoa e apague.
  Administradores do FisioViewer não viram conta (o administrador é o do Penna).
- Se um login já existir no Penna, a migração recusa (renomeie um dos dois e exporte de novo).
- **Não copia** as fotos/PDFs dos encaminhamentos (pasta `media`): o relatório avisa quantos existem.
