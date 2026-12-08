package br.com.penna.nucleo.validacao;

import static br.com.penna.nucleo.validacao.Ocorrencia.AVS;
import static br.com.penna.nucleo.validacao.Ocorrencia.ERR;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Catálogo de códigos de ocorrência e suas severidades ({@code penna/validation/catalog.py}).
 *
 * <p>Fontes oficiais: RCONSIST.MAI/.JUN/.NOV/.OUT e R0201.NOV (códigos e mensagens reais), o S_APAERR.dbf dos backups,
 * o LERNOTAS.TXT v03.17..03.26 e as tabelas SIGTAP.
 */
public final class Catalogo {

    /**
     * Regras HIPOTESE (sem confirmação do comportamento oficial) só AVISAM: uma regra errada bloquearia exportações
     * válidas. Ao confirmar uma regra com uma amostra real do RCONSIST, mude para {@code ERR}.
     */
    public static final String SEVERIDADE_HIPOTESE = AVS;

    public static final List<String> CODIGOS_HIPOTESE = List.of(
            "000006", "000007", "000008", "000009", "010040", "010041", "010093", "010094", "010095", "010096");
    public static final List<String> CODIGOS_ERR = List.of(
            "000005", "000016", "000024", "010022", "010025", "010027", "010032", "010042", "010083", "010090", "010091");

    /** Código → descrição, na ordem do Python. */
    public static final Map<String, String> CODIGOS;

    /** Severidade de cada código (fonte única para documentação, relatórios e testes). */
    public static final Map<String, String> SEVERIDADE_PADRAO;

    static {
        Map<String, String> c = new LinkedHashMap<>();
        // ---- ERR (bloqueiam a exportação) ----
        c.put("000016", "PROC.(...) NAO PERMITIDO PARA IDADE MAX.DO USUARIO : n");
        c.put("000024", "PROC.(...) DE APAC PMAE, NAO É PERMITIDO QTD.(     0) ZERO PROC.PRINC. OU SECUNDARIO.");
        c.put("010022", "CEP (nnnnnnnnn) NAO ENCONTRADO");
        c.put("010025", "DATA DE NASCIMENTO INVALIDA");
        c.put("010027", "RACA (nn) INVALIDA");
        c.put("010032", "LOGRADOURO (nnn) INVALIDO");
        c.put("010042", "DATA DE SOLICITACAO (dd/mm/aaaa) ANTERIOR A DATA DE NASCIMENTO(dd/mm/aaaa)");
        c.put("010083", "DATA DE ENCERRAMENTO (dd/mm/aaaa) MAIOR QUE DATA DE FIM (dd/mm/aaaa)");
        c.put("010090", "<CAMPO>: DATA INVALIDA (valor)  [regra local do Penna]");
        c.put("010091", "<CAMPO>: CARACTERE NAO SUPORTADO NO TXT (cp1252/controle)  [regra local do Penna]");
        // 000005 é estrutural (planilha vazia, competência inválida ou mista): sem competência não há arquivo válido.
        c.put("000005", "COMPETENCIA / NUMERO APAC invalidos para exportacao (estrutural, sem amostra oficial)");
        // ---- AVS (avisos; o original exporta mesmo com eles) ----
        c.put("010084", "NUMERO APAC: ENCONTRADO NO HISTORICO DE APAC DO SITE");
        c.put("010092", "<CAMPO>: TEXTO MAIOR QUE A LARGURA DO LAYOUT, SERA TRUNCADO  [regra local do Penna]");
        c.put("030001", "CNES EXECUTANTE(nnnnnnn) NAO ENCONTRADO");
        c.put("030008", "PROCED.(...) EXIGE HABILITACAO NAO ENCONTRADA NO CNES(nnnnnnn)");
        c.put("030009", "REGRA CONDICIONADA 0009 : PROCEDIMENTO PRINCIPAL IMPEDE VALOR NOS SECUNDARIOS (AVS do R0201)");
        // ---- HIPOTESE: mensagens no padrão observado (LERNOTAS v03.25), sem amostra oficial do comportamento ----
        c.put("000006", "PROC.(...) EXIGE PELO MENOS (n) PROC. SECUNDARIO OBRIGATORIO. (HIPOTESE)");
        c.put("000007", "PROC.(...) NAO PERMITIDO PARA SEXO DO USUARIO (HIPOTESE)");
        c.put("000008", "PROC.(...) QTD. ACIMA DO MAXIMO PERMITIDO : n (HIPOTESE)");
        c.put("000009", "PROC. SECUNDARIO (x) NAO PERMITIDO PARA O PROC. PRINCIPAL (HIPOTESE)");
        c.put("010040", "CID (xxxx) NAO ENCONTRADO (HIPOTESE)");
        c.put("010041", "CID (xxxx) NAO PERMITIDO PARA O SEXO DO USUARIO (HIPOTESE)");
        // LERNOTAS 03.00/03.07 (CPF e CNS) e 02.44/02.49 (raça 99); mensagem no padrão, aguarda amostra do RCONSIST.
        c.put("010093", "CPF (***.***.***-nn) INVALIDO (HIPOTESE)");
        c.put("010094", "CNS (*************nn) INVALIDO (HIPOTESE)");
        c.put("010095", "NAO E PERMITIDO INFORMAR CNS E CPF DO PACIENTE AO MESMO TEMPO (HIPOTESE)");
        c.put("010096", "RACA (99) NAO PERMITIDA (HIPOTESE)");
        CODIGOS = Collections.unmodifiableMap(c);

        Map<String, String> s = new LinkedHashMap<>();
        for (String cod : CODIGOS.keySet()) {
            s.put(cod, CODIGOS_ERR.contains(cod) ? ERR : CODIGOS_HIPOTESE.contains(cod) ? SEVERIDADE_HIPOTESE : AVS);
        }
        SEVERIDADE_PADRAO = Collections.unmodifiableMap(s);
    }

    private Catalogo() {
    }
}
