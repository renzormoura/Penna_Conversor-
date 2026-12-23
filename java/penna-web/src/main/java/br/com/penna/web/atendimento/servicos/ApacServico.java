package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.ApacRepo;
import br.com.penna.web.atendimento.dados.ApacRepo.Situacao;
import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.servicos.Estoque;
import br.com.penna.web.servicos.Usuarios;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * O número de APAC nasce quando o atendimento de um tratamento de APAC do CEOF é marcado como "Atendido", volta ao
 * estoque se o "Atendido" for desfeito, e fica preso depois do envio ao faturamento. A ficha do Penna do mesmo
 * paciente, mês e tipo usa o mesmo número, seja ela digitada antes ou depois.
 */
public final class ApacServico {

    private static final DateTimeFormatter COMPETENCIA = DateTimeFormatter.ofPattern("yyyyMM");

    /** O resultado de um "Enviar Faturamento": {@code semNumero} ficaram para trás por falta de número no estoque. */
    public record Envio(int enviados, int semNumero) {
    }

    private final Escrita escrita;
    private final ApacRepo apac;
    private final Estoque estoque;
    private final Usuarios usuarios;

    public ApacServico(Escrita escrita, ApacRepo apac, Estoque estoque, Usuarios usuarios) {
        this.escrita = escrita;
        this.apac = apac;
        this.estoque = estoque;
        this.usuarios = usuarios;
    }

    /** Já foi ao faturamento? Então o resultado não muda mais. */
    public boolean enviado(Escopo escopo, int atendimentoId) {
        return apac.obter(escopo, atendimentoId).map(Situacao::enviado).orElse(false);
    }

    /** Chamado na mesma transação que muda o resultado do atendimento. */
    public void resultadoMudou(Acesso acesso, Escopo escopo, int atendimentoId, String resultado) {
        apac.obter(escopo, atendimentoId).ifPresent(s -> {
            if ("ATENDIDO".equals(resultado)) {
                numero(acesso, escopo, s);
            } else if (!s.numero().isEmpty() && !s.enviado()) {
                apac.gravarNumero(escopo, s.id(), "");
                estoque.liberarDoAtendimento(s.numero(), usuarios.loginDe(acesso.usuarioId()));
            }
        });
    }

    /** O número do atendimento, reservando um se couber; vazio se não é APAC ou o estoque do mês acabou. */
    private String numero(Acesso acesso, Escopo escopo, Situacao s) {
        if (s.tipo().isEmpty() || !s.numero().isEmpty()) {
            return s.numero();
        }
        String mes = s.inicio().format(COMPETENCIA);
        String daFicha = apac.numeroDeFicha(escopo, s.id(), mes, s.tipo()).orElse("");
        if (!daFicha.isEmpty()) {
            apac.gravarNumero(escopo, s.id(), daFicha);
            return daFicha;
        }
        if (estoque.livres(mes, s.tipo(), "CEOF") == 0) {
            return "";   // fica pendente: tenta de novo no envio, depois que o faturamento importar os números
        }
        String numero = estoque.reservar(null, "CEOF", mes, s.tipo(), usuarios.loginDe(acesso.usuarioId()));
        apac.gravarNumero(escopo, s.id(), numero);
        return numero;
    }

    /** O funcionário envia o que ele atendeu; a coordenação (e o administrador), o do setor inteiro. */
    public Envio enviar(Acesso acesso, Escopo escopo, LocalDate de, LocalDate ate) {
        Integer soDe = acesso.coordena() ? null : acesso.usuarioId();
        return escrita.executar(c -> {
            List<Situacao> pendentes = apac.aEnviar(escopo, de, ate, soDe);
            int envio = 0;
            int enviados = 0;
            for (Situacao s : pendentes) {
                if (numero(acesso, escopo, s).isEmpty()) {
                    continue;
                }
                if (envio == 0) {
                    envio = apac.criarEnvio(escopo, acesso.usuarioId(), LocalDateTime.now());
                }
                apac.marcarEnviado(escopo, s.id(), envio);
                enviados++;
            }
            return new Envio(enviados, pendentes.size() - enviados);
        });
    }
}
