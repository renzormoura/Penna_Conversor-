package br.com.penna.nucleo.servicos;

import br.com.penna.nucleo.core.ComoPython;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** {@code penna/services/messages.py}: textos de status e de diálogo do fim da exportação. */
public final class Mensagens {

    private Mensagens() {
    }

    private static String competenciaLegivel(String competencia) {
        return ComoPython.fatia(competencia, 0, 4) + "/" + ComoPython.fatia(competencia, 4, 6);
    }

    private static String nome(Path caminho) {
        Path n = caminho.getFileName();
        return n == null ? "" : n.toString();
    }

    /** {@code rotulo_do_que_saiu}: só o que o usuário marcou ({@code APCEO26P.JUN + 3 ficha(s) em um PDF}). */
    public static String rotuloDoQueSaiu(ResultadoExportacao resultado) {
        List<String> partes = new ArrayList<>();
        if (resultado.txt() != null) {
            partes.add(nome(resultado.txt()));
        }
        if (resultado.fichas() != null) {
            partes.add(resultado.totalFichas() + " ficha(s) em um PDF");
        }
        return partes.isEmpty() ? "nenhum arquivo" : String.join(" + ", partes);
    }

    /** {@code status_exportacao}: a linha do rodapé ao concluir a exportação. */
    public static String statusExportacao(ResultadoExportacao resultado, int nAvs, String competencia, String extensao,
            String avisoDesativadas) {
        String mes = extensao.isEmpty() ? "" : " — competência " + competenciaLegivel(competencia);
        String desativadas = avisoDesativadas.isEmpty() ? "" : " — " + ComoPython.linhas(avisoDesativadas).get(0);
        String rotulo = rotuloDoQueSaiu(resultado);
        if (nAvs != 0) {
            return "Exportação com " + nAvs + " aviso(s)" + mes + ": " + rotulo + desativadas;
        }
        return "Exportação gerada" + mes + ": " + rotulo + desativadas;
    }

    /**
     * {@code mensagem_exportacao}: o diálogo final com os caminhos gerados e tudo o que o usuário precisa saber.
     *
     * @param escolhido o nome que o usuário escolheu ({@code null} se não houve)
     * @param msgAvisos o texto com {@code {n_avs}} (vem do tema da interface)
     */
    public static String mensagemExportacao(ResultadoExportacao resultado, int nAvs, String competencia,
            String extensao, Path escolhido, String avisoDesativadas, String msgAvisos) {
        StringBuilder m = new StringBuilder("Exportação concluída:");
        Path txt = resultado.txt();
        if (txt != null) {
            m.append("\n\nTXT gerado:\n").append(txt);
            if (!extensao.isEmpty()) {
                m.append("\n\nCompetência ").append(competenciaLegivel(competencia)).append(" — extensão ")
                        .append(extensao).append(" fixada pelo mês dos formulários.");
            }
            if (escolhido != null && !nome(txt).equals(nome(escolhido))) {
                m.append("\nNome ajustado: ").append(nome(escolhido)).append(" → ").append(nome(txt));
            }
            if (resultado.comprovante() != null) {
                m.append("\n\nComprovante:\n").append(resultado.comprovante());
                if (resultado.demonstrativo() != null) {
                    m.append("\n\nDemonstrativo:\n").append(resultado.demonstrativo());
                }
            }
            if (!resultado.avisoRemessa().isEmpty()) {
                // a remessa nunca bloqueia a exportação, mas o aviso não pode sumir: o histórico de APACs depende dela
                m.append("\n\nAviso: histórico de remessa não registrado (").append(resultado.avisoRemessa())
                        .append(").");
            }
        }
        if (resultado.fichas() != null) {
            m.append("\n\nFichas (PDF): ").append(resultado.totalFichas())
                    .append(" ficha(s) em um único arquivo:\n").append(resultado.fichas());
        }
        if (nAvs != 0) {
            m.append("\n\n").append(formatar(msgAvisos, nAvs));
        }
        if (!avisoDesativadas.isEmpty()) {
            m.append("\n\n").append(avisoDesativadas);
        }
        return m.toString();
    }

    /** O {@code str.format(n_avs=...)} do texto do tema: {@code {n_avs}} e as chaves duplicadas. */
    private static String formatar(String modelo, int nAvs) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < modelo.length(); i++) {
            char c = modelo.charAt(i);
            if (modelo.startsWith("{{", i)) {
                s.append('{');
                i++;
            } else if (modelo.startsWith("}}", i)) {
                s.append('}');
                i++;
            } else if (modelo.startsWith("{n_avs}", i)) {
                s.append(nAvs);
                i += "{n_avs}".length() - 1;
            } else if (c == '{' || c == '}') {
                throw new IllegalArgumentException("texto de avisos inválido: " + modelo);
            } else {
                s.append(c);
            }
        }
        return s.toString();
    }
}
