-- V6: o que o faturamento precisa saber de quem atende (CNS e CBO vão no BPA). Um registro por conta, tudo opcional:
-- a pessoa, a coordenação ou o faturamento completam depois. Nada muda nas tabelas do Penna antigo.
CREATE TABLE atendimento.dados_profissionais (
    usuario_id        INTEGER PRIMARY KEY REFERENCES public.usuario (id) ON DELETE CASCADE,
    cns               TEXT NOT NULL DEFAULT '',
    cpf               TEXT NOT NULL DEFAULT '',
    cbo               TEXT NOT NULL DEFAULT '',
    conselho          TEXT NOT NULL DEFAULT '',
    registro          TEXT NOT NULL DEFAULT '',
    registro_uf       TEXT NOT NULL DEFAULT '',
    atualizado_em     TIMESTAMP NOT NULL DEFAULT now(),
    atualizado_por_id INTEGER REFERENCES public.usuario (id) ON DELETE SET NULL
);
