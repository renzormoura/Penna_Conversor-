package br.com.penna.nucleo.validacao;

import static br.com.penna.nucleo.validacao.Ocorrencia.AVS;
import static br.com.penna.nucleo.validacao.Ocorrencia.ERR;
import static br.com.penna.nucleo.validacao.Ocorrencia.ROTULO_CNES;
import static br.com.penna.nucleo.validacao.Ocorrencia.ROTULO_CORPO;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Datas;
import br.com.penna.nucleo.core.Identificadores;
import br.com.penna.nucleo.core.Texto;
import br.com.penna.nucleo.layout.Constantes;
import br.com.penna.nucleo.layout.Txt;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * As regras de linha que não olham os procedimentos: identificação da APAC, textos e datas do TXT, paciente, endereço e
 * CID ({@code penna/validation/rules/apac.py}, {@code text.py}, {@code dates.py}, {@code patient.py}, {@code cid.py}).
 */
public final class RegrasDaLinha {

    /** Raças válidas do campo AP_RACA (01..05 informadas, 99 = sem informação). */
    static final Set<String> RACAS_VALIDAS = Set.of("01", "02", "03", "04", "05", "99");

    /** A raça 99 deixou de ser aceita nas APAC iniciadas a partir de 04/2023 (LERNOTAS 02.44, 02.45 e 02.49). */
    static final String COMPETENCIA_SEM_RACA_99 = "202304";

    /** Datas gravadas no TXT além do nascimento (validado à parte). */
    static final List<String> CAMPOS_DATA_TXT = List.of(
            "Inicio_Validade", "Fim_Validade", "Data_Solicitacao", "Data_Autorizacao", "Data_Alta_Obito", "Data_Emissao");

    private RegrasDaLinha() {
    }

    // ------------------------------------------------------------------ APAC: número, histórico e CNES

    /** 000005: sem número de APAC válido as demais regras perdem o sentido (fatal). */
    static boolean numeroApac(LinhaApac linha, Contexto ctx, Emissor emit) {
        if (linha.numeroValido()) {
            return false;
        }
        String texto = linha.textoApac().isEmpty() ? "VAZIO" : linha.textoApac();
        emit.emitirComApac(ERR, "000005", "NUMERO DA APAC (" + texto + ") INVALIDO PARA EXPORTACAO", ROTULO_CORPO, "");
        return true;
    }

    /**
     * 010084: APAC já exportada. Avisa e não bloqueia: a correção reenvia os mesmos números legitimamente, e quem barra
     * duplicidade de verdade é o site do DATASUS.
     */
    static void historico(LinhaApac linha, Contexto ctx, Emissor emit) {
        if (ctx.historicoApacs() != null && ctx.historicoApacs().contains(linha.numApac())) {
            emit.emitir(AVS, "010084", "NUMERO APAC: ENCONTRADO NO HISTORICO DE APAC DO SITE", ROTULO_CORPO);
        }
    }

    /** {@code cnes_da_linha}: o CNES executante com 7 dígitos; sem valor na linha vale o padrão do config. */
    static String cnesDaLinha(LinhaApac linha, Contexto ctx) {
        String informado = Texto.digitos(linha.valor("Cnes_Executante"));
        if (informado.isEmpty()) {
            informado = ctx.cnesPadrao();
        }
        return ComoPython.fatia(ComoPython.zfill(informado, 7), 0, 7);
    }

    /** 030001: CNES executante diferente do estabelecimento configurado. */
    static void cnes(LinhaApac linha, Contexto ctx, Emissor emit) {
        String cnes7 = cnesDaLinha(linha, ctx);
        if (!cnes7.equals(ctx.cnesPadrao())) {
            emit.emitir(AVS, "030001", "CNES EXECUTANTE(" + cnes7 + ") NAO ENCONTRADO", ROTULO_CNES);
        }
    }

    // ------------------------------------------------------------------ textos do TXT

    /**
     * {@code caractere_invalido_no_txt}: o primeiro caractere que o TXT cp1252 não suporta ({@code ""} se nenhum).
     * Controle (quebra de linha, tab) desmonta o layout fixo e sai como o {@code repr} do Python; fora do cp1252, o
     * próprio caractere.
     */
    public static String caractereInvalidoNoTxt(String valor) {
        for (int c : valor.codePoints().toArray()) {
            if (c < 32 || c == 127) {
                return ComoPython.repr(c);
            }
            if (!Txt.cabeNoCp1252(c)) {
                return new String(Character.toChars(c));
            }
        }
        return "";
    }

    /** 010091 (ERR) caractere não suportado; 010092 (AVS) texto acima da largura (será truncado). */
    static void textos(LinhaApac linha, Contexto ctx, Emissor emit) {
        for (Map.Entry<String, Integer> e : Constantes.LARGURA_TEXTO.entrySet()) {
            String campo = ComoPython.upper(e.getKey());
            String valor = linha.valor(e.getKey());
            if (valor.isEmpty()) {
                continue;
            }
            String ruim = caractereInvalidoNoTxt(valor);
            if (!ruim.isEmpty()) {
                emit.emitir(ERR, "010091", campo + ": CARACTERE NAO SUPORTADO NO TXT (" + ruim + ")", ROTULO_CORPO);
            }
            int tamanho = Texto.tamanho(valor);
            if (tamanho > e.getValue()) {
                emit.emitir(AVS, "010092", campo + ": TEXTO COM " + tamanho + " CARACTERES, MAXIMO " + e.getValue()
                        + " (SERA TRUNCADO)", ROTULO_CORPO);
            }
        }
    }

    // ------------------------------------------------------------------ datas

    private static String ddMmAaaa(String aaaammdd) {
        return Texto.tamanho(aaaammdd) == 8
                ? ComoPython.fatia(aaaammdd, 6, 8) + "/" + ComoPython.fatia(aaaammdd, 4, 6) + "/"
                        + ComoPython.fatia(aaaammdd, 0, 4)
                : aaaammdd;
    }

    /** 010090 (regra local): data do TXT preenchida e inexistente. */
    static void datasTxt(LinhaApac linha, Contexto ctx, Emissor emit) {
        for (String campo : CAMPOS_DATA_TXT) {
            String bruto = linha.valor(campo);
            if (!bruto.isEmpty() && Datas.normalizarData(bruto).isEmpty()) {
                emit.emitir(ERR, "010090", ComoPython.upper(campo) + ": DATA INVALIDA (" + bruto + ")", ROTULO_CORPO);
            }
        }
    }

    /** 010042: solicitação anterior ao nascimento. */
    static void solicitacaoVsNascimento(LinhaApac linha, Contexto ctx, Emissor emit) {
        String solicitacao = Datas.normalizarData(linha.valor("Data_Solicitacao"));
        if (linha.nascimentoValido() && !solicitacao.isEmpty()
                && ComoPython.comparar(solicitacao, linha.nascimento()) < 0) {
            emit.emitir(ERR, "010042", "DATA DE SOLICITACAO (" + ddMmAaaa(solicitacao)
                    + ") ANTERIOR A DATA DE NASCIMENTO(" + ddMmAaaa(linha.nascimento()) + ")", ROTULO_CORPO);
        }
    }

    /** 010083: alta/óbito depois do fim da validade. */
    static void encerramentoVsFim(LinhaApac linha, Contexto ctx, Emissor emit) {
        String encerramento = Datas.normalizarData(linha.valor("Data_Alta_Obito"));
        String fim = Datas.normalizarData(linha.valor("Fim_Validade"));
        if (!encerramento.isEmpty() && !fim.isEmpty() && ComoPython.comparar(encerramento, fim) > 0) {
            emit.emitir(ERR, "010083", "DATA DE ENCERRAMENTO (" + ddMmAaaa(encerramento) + ") MAIOR QUE DATA DE FIM ("
                    + ddMmAaaa(fim) + ")", ROTULO_CORPO);
        }
    }

    // ------------------------------------------------------------------ paciente e endereço

    /** 010025: data de nascimento inexistente. */
    static void nascimento(LinhaApac linha, Contexto ctx, Emissor emit) {
        if (!linha.nascimentoValido()) {
            emit.emitir(ERR, "010025", "DATA DE NASCIMENTO INVALIDA", ROTULO_CORPO);
        }
    }

    /** 010022: CEP fora da S_CEP (só com a base presente). */
    static void cep(LinhaApac linha, Contexto ctx, Emissor emit) {
        if (ctx.baseCeps() == null) {
            return;
        }
        String d = Texto.digitos(linha.valor("Cep"));
        String cep8 = d.isEmpty() ? "00000000" : ComoPython.fatia(ComoPython.zfill(d, 8), 0, 8);
        if (!ctx.baseCeps().contains(cep8)) {
            emit.emitir(ERR, "010022", "CEP (" + cep8 + ") NAO ENCONTRADO", ROTULO_CORPO);
        }
    }

    private static String dois(String d) {
        return ComoPython.fatia(ComoPython.zfill(d, 2), 0, 2);
    }

    /** 010027: raça/cor fora de 01..05 e 99 (vazio vale 99). */
    static void raca(LinhaApac linha, Contexto ctx, Emissor emit) {
        String d = Texto.digitos(linha.valor("Raca"));
        String raca = d.isEmpty() ? "99" : dois(d);
        if (!RACAS_VALIDAS.contains(raca)) {
            emit.emitir(ERR, "010027", "RACA (" + raca + ") INVALIDA", ROTULO_CORPO);
        }
    }

    /** 010096 (HIPOTESE): raça 99, ou vazia (o TXT sairia 99), em competência que já não aceita. */
    static void racaSemInformacao(LinhaApac linha, Contexto ctx, Emissor emit) {
        if (!linha.cmpt().isEmpty() && ComoPython.comparar(linha.cmpt(), COMPETENCIA_SEM_RACA_99) < 0) {
            return;
        }
        String d = Texto.digitos(linha.valor("Raca"));
        if (d.isEmpty() || dois(d).equals("99")) {
            emit.emitir(Catalogo.SEVERIDADE_HIPOTESE, "010096", "RACA (99) NAO PERMITIDA", ROTULO_CORPO);
        }
    }

    /** Os dígitos do campo; campo todo zero vale como não informado. */
    private static String informado(String valor) {
        String d = Texto.digitos(valor);
        return ComoPython.tirar(d, '0').isEmpty() ? "" : d;
    }

    /** 010093 (HIPOTESE): CPF com dígitos verificadores errados (só os dois últimos números aparecem). */
    static void cpfDoPaciente(LinhaApac linha, Contexto ctx, Emissor emit) {
        String cpf = informado(linha.valor("Cpf_Paciente"));
        if (!cpf.isEmpty() && !Identificadores.cpfValido(cpf)) {
            emit.emitir(Catalogo.SEVERIDADE_HIPOTESE, "010093",
                    "CPF (***.***.***-" + ComoPython.fatia(ComoPython.zfill(cpf, 11), -2) + ") INVALIDO", ROTULO_CORPO);
        }
    }

    /** 010094 (HIPOTESE): CNS com dígito verificador errado (só os dois últimos números aparecem). */
    static void cnsDoPaciente(LinhaApac linha, Contexto ctx, Emissor emit) {
        String cns = informado(linha.valor("Cns_Paciente"));
        if (!cns.isEmpty() && !Identificadores.cnsValido(cns)) {
            emit.emitir(Catalogo.SEVERIDADE_HIPOTESE, "010094",
                    "CNS (*************" + ComoPython.fatia(ComoPython.zfill(cns, 15), -2) + ") INVALIDO", ROTULO_CORPO);
        }
    }

    /** 010095 (HIPOTESE): LERNOTAS 03.07, não pode informar CNS e CPF do paciente no mesmo atendimento. */
    static void cpfECnsJuntos(LinhaApac linha, Contexto ctx, Emissor emit) {
        if (!informado(linha.valor("Cpf_Paciente")).isEmpty() && !informado(linha.valor("Cns_Paciente")).isEmpty()) {
            emit.emitir(Catalogo.SEVERIDADE_HIPOTESE, "010095",
                    "NAO E PERMITIDO INFORMAR CNS E CPF DO PACIENTE AO MESMO TEMPO", ROTULO_CORPO);
        }
    }

    /** 010032: código do logradouro não numérico ou com mais de 3 dígitos. */
    static void logradouro(LinhaApac linha, Contexto ctx, Emissor emit) {
        String codigo = Texto.texto(linha.valor("Codigo_Logradouro", "Cod_Logradouro"));
        if (codigo.isEmpty()) {
            codigo = Texto.texto(linha.valor("Logradouro"));
        }
        if (codigo.isEmpty() || !ComoPython.eDigito(codigo) || Texto.tamanho(codigo) > 3) {
            emit.emitir(ERR, "010032", "LOGRADOURO (" + codigo + ") INVALIDO", ROTULO_CORPO);
        }
    }

    // ------------------------------------------------------------------ CID principal

    /** 010040 (HIPOTESE) CID inexistente; 010041 (HIPOTESE) CID restrito ao outro sexo. */
    static void cidPrincipal(LinhaApac linha, Contexto ctx, Emissor emit) {
        String cid = ComoPython.fatia(Texto.maiusculas(linha.valor("Cid_Princ")).replace(" ", ""), 0, 4);
        if (cid.isEmpty() || ctx.cidsValidos() == null) {
            return;
        }
        String categoria = ComoPython.fatia(cid, 0, 3);
        // aceita a categoria (3 caracteres) quando a subcategoria digitada não existe
        if (!ctx.cidsValidos().contains(cid) && !ctx.cidsValidos().contains(categoria)) {
            emit.emitir(Catalogo.SEVERIDADE_HIPOTESE, "010040", "CID (" + cid + ") NAO ENCONTRADO", ROTULO_CORPO);
            return;
        }
        String restricao = Consultas.restricaoSexoCid(categoria, ctx.cidsRestricoes(), ctx.cidsRegistros());
        String esperado = "1".equals(restricao) ? "M" : "2".equals(restricao) ? "F" : "";
        if (!esperado.isEmpty() && (linha.sexo().equals("M") || linha.sexo().equals("F"))
                && !linha.sexo().equals(esperado)) {
            emit.emitir(Catalogo.SEVERIDADE_HIPOTESE, "010041", "CID (" + cid + ") NAO PERMITIDO PARA O SEXO DO USUARIO",
                    ROTULO_CORPO);
        }
    }
}
