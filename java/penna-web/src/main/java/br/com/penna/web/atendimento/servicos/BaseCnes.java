package br.com.penna.web.atendimento.servicos;

import br.com.penna.nucleo.referencia.Dbf;
import br.com.penna.web.atendimento.dados.CnesRepo;
import br.com.penna.web.servicos.ErroUsuario;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Lê a base do CNES do município dos mesmos arquivos que o APAC importa (pasta TXTCNES do mês): LFCES004 (unidades),
 * LFCES018 (pessoas), LFCES021 (quem trabalha onde, com o CBO), LFCES032 (serviços) e LFCES037 (equipes).
 */
final class BaseCnes {

    static final List<String> OBRIGATORIOS = List.of("LFCES004", "LFCES018", "LFCES021", "LFCES032");

    private BaseCnes() {
    }

    /** @param arquivos nome sem extensão, em maiúsculas, e os bytes */
    static CnesRepo.Base ler(Map<String, byte[]> arquivos) {
        for (String nome : OBRIGATORIOS) {
            if (!arquivos.containsKey(nome)) {
                throw new ErroUsuario("Falta o arquivo " + nome + ".DBF. Escolha juntos: " + String.join(", ", OBRIGATORIOS)
                        + " e, se houver equipes, LFCES037.");
            }
        }
        Map<String, String> cnesDe = new HashMap<>();
        List<CnesRepo.Unidade> unidades = new ArrayList<>();
        for (Map<String, String> r : tabela(arquivos, "LFCES004", "UNIDADE_ID", "CNES", "NOME_FANTA")) {
            if (c(r, "CNES").matches("\\d{7}")) {
                cnesDe.put(c(r, "UNIDADE_ID"), c(r, "CNES"));
                unidades.add(new CnesRepo.Unidade(c(r, "CNES"), c(r, "NOME_FANTA")));
            }
        }
        Map<String, Map<String, String>> pessoas = new HashMap<>();
        for (Map<String, String> r : tabela(arquivos, "LFCES018", "PROF_ID", "COD_CNS", "NOME_PROF")) {
            pessoas.put(c(r, "PROF_ID"), r);
        }
        List<CnesRepo.Profissional> profissionais = new ArrayList<>();
        for (Map<String, String> r : tabela(arquivos, "LFCES021", "UNIDADE_ID", "PROF_ID", "COD_CBO")) {
            Map<String, String> p = pessoas.get(c(r, "PROF_ID"));
            String cnes = cnesDe.get(c(r, "UNIDADE_ID"));
            if (p != null && cnes != null && Documentos.cnsValido(c(p, "COD_CNS"))) {
                profissionais.add(new CnesRepo.Profissional(cnes, c(p, "COD_CNS"), c(r, "COD_CBO"), c(p, "NOME_PROF")));
            }
        }
        List<CnesRepo.Servico> servicos = new ArrayList<>();
        for (Map<String, String> r : tabela(arquivos, "LFCES032", "UNIDADE_ID", "CODSERVICO", "COD_CLASS")) {
            if (cnesDe.containsKey(c(r, "UNIDADE_ID"))) {
                servicos.add(new CnesRepo.Servico(cnesDe.get(c(r, "UNIDADE_ID")), c(r, "CODSERVICO"), c(r, "COD_CLASS")));
            }
        }
        List<CnesRepo.Equipe> equipes = new ArrayList<>();
        if (arquivos.containsKey("LFCES037")) {
            for (Map<String, String> r : tabela(arquivos, "LFCES037", "UNIDADE_ID", "COD_INE", "NM_REFEREN")) {
                if (cnesDe.containsKey(c(r, "UNIDADE_ID")) && c(r, "COD_INE").matches("\\d{10}") && c(r, "DT_FIM").isEmpty()) {
                    equipes.add(new CnesRepo.Equipe(cnesDe.get(c(r, "UNIDADE_ID")), c(r, "COD_INE"), c(r, "TP_EQUIPE"),
                            c(r, "NM_REFEREN")));
                }
            }
        }
        if (unidades.isEmpty() || profissionais.isEmpty()) {
            throw new ErroUsuario("Os arquivos do CNES estão vazios ou não são do mesmo mês: a base que já existia foi mantida.");
        }
        return new CnesRepo.Base(unidades, profissionais, servicos, equipes);
    }

    private static List<Map<String, String>> tabela(Map<String, byte[]> arquivos, String nome, String... colunas) {
        List<Map<String, String>> l = Dbf.ler(arquivos.get(nome))
                .orElseThrow(() -> new ErroUsuario("O arquivo " + nome + ".DBF não pôde ser lido."));
        if (!l.isEmpty() && !l.get(0).keySet().containsAll(List.of(colunas))) {
            throw new ErroUsuario("O arquivo " + nome + ".DBF não tem as colunas esperadas do CNES.");
        }
        return l;
    }

    private static String c(Map<String, String> r, String coluna) {
        String v = r.get(coluna);
        return v == null ? "" : v.strip();
    }
}
