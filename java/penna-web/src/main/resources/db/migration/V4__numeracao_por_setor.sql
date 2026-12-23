-- V4: o faturamento entrega números de APAC a um setor. Número sem linha aqui vale para qualquer setor (o que já
-- existe). Fica numa tabela à parte para a tabela "numero" continuar idêntica à do Penna antigo.
CREATE TABLE atendimento.numero_destino (
    numero TEXT PRIMARY KEY REFERENCES public.numero (numero) ON DELETE CASCADE,
    setor  TEXT NOT NULL
);
