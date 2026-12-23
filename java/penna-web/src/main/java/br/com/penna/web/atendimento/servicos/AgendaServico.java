package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.AgendaRepo;
import br.com.penna.web.atendimento.dados.AgendaRepo.Horario;
import br.com.penna.web.atendimento.dados.AgendaRepo.Visibilidade;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo.Tratamento;
import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.EventosRepo;
import br.com.penna.web.atendimento.dados.NaoEncontrado;
import br.com.penna.web.atendimento.dados.PerfisRepo;
import br.com.penna.web.dados.Escrita;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Agendar, marcar "Atendido" ou falta, e remarcar. Sem regra automática: a situação do paciente só muda pelo que a
 * funcionária escolheu (agendar → Agendado; Atendido → Atendido; depois de uma falta ela escolhe o que fazer).
 */
public final class AgendaServico {

    public static final String DEPOIS_CONTINUA = "CONTINUA";
    public static final String DEPOIS_FILA = "FILA";
    public static final String DEPOIS_SAIR = "SAIR";
    public static final List<String> TIPOS = List.of("AVALIACAO", "SESSAO", "REAVALIACAO");
    public static final List<String> RESULTADOS = List.of("AGENDADO", "ATENDIDO", "FALTOU", "JUSTIFICADA", "DESMARCADO",
            "CANCELADO");

    private static final DateTimeFormatter QUANDO = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm");
    private static final int DURACAO_PADRAO = 30;
    private static final int ANOS_NA_AGENDA = 2;
    static final String DIA_IMPOSSIVEL = "Confira o ano deste dia.";

    private final Escrita escrita;
    private final AgendaRepo agenda;
    private final EncaminhamentosRepo encaminhamentos;
    private final EventosRepo eventos;
    private final PerfisRepo perfis;
    private final FilaServico fila;
    private final ApacServico apac;
    private final Supplier<LocalDate> hoje;

    public AgendaServico(Escrita escrita, AgendaRepo agenda, EncaminhamentosRepo encaminhamentos, EventosRepo eventos,
            PerfisRepo perfis, FilaServico fila, ApacServico apac, Supplier<LocalDate> hoje) {
        this.escrita = escrita;
        this.agenda = agenda;
        this.encaminhamentos = encaminhamentos;
        this.eventos = eventos;
        this.perfis = perfis;
        this.fila = fila;
        this.apac = apac;
        this.hoje = hoje;
    }

    public static String rotuloTipo(String tipo) {
        return switch (tipo) {
            case "AVALIACAO" -> "avaliação inicial";
            case "REAVALIACAO" -> "reavaliação";
            default -> "sessão";
        };
    }

    public static String rotuloResultado(String r) {
        return switch (r) {
            case "ATENDIDO" -> "Atendido";
            case "FALTOU" -> "Faltou";
            case "JUSTIFICADA" -> "Falta justificada";
            case "DESMARCADO" -> "Desmarcado pelo paciente";
            case "CANCELADO" -> "Cancelado pela unidade";
            default -> "Agendado";
        };
    }

    /** A coordenação vê todas as agendas; os demais veem as do setor menos as que ela ocultou (a própria sempre aparece). */
    public Visibilidade visibilidade(Acesso acesso) {
        if (acesso.coordena() || acesso.veTudo()) {
            return Visibilidade.tudo();
        }
        Set<Integer> ocultos = perfis.agendasOcultas(acesso.usuarioId()).stream()
                .filter(id -> id != acesso.usuarioId()).collect(Collectors.toSet());
        return new Visibilidade(ocultos);
    }

    private static Integer inteiro(String valor) {
        try {
            return valor == null || valor.isBlank() ? null : Integer.valueOf(valor.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalDate dia(String valor) {
        try {
            return LocalDate.parse(valor == null ? "" : valor.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static LocalTime hora(String valor) {
        try {
            return LocalTime.parse(valor == null ? "" : valor.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static LocalDate hojeOuAntes(LocalDate d) {
        return d.isAfter(LocalDate.now()) ? LocalDate.now() : d;
    }

    /** Um dia que faz sentido na agenda: um ano digitado errado (1800, 20267) não passa. */
    private static boolean diaPossivel(LocalDate d) {
        LocalDate agora = LocalDate.now();
        return !d.isBefore(agora.minusYears(ANOS_NA_AGENDA)) && !d.isAfter(agora.plusYears(ANOS_NA_AGENDA));
    }

    private Optional<String> repetido(Escopo escopo, int pacienteId, LocalDateTime inicio, Integer exceto) {
        return agenda.repetido(escopo, pacienteId, inicio, exceto)
                .map(t -> "Este paciente já tem um horário em " + inicio.format(QUANDO) + " (" + t + ").");
    }

    // ------------------------------------------------------------------ agendar

    /** Marca o horário (e, se pedido, repete a mesma hora em outros dias). Devolve o id do paciente. */
    public Retorno agendar(Acesso acesso, Escopo escopo, int tratamentoId, Map<String, String> f,
            List<String> diasExtras) {
        Map<String, String> erros = new LinkedHashMap<>();
        LocalDate primeiro = dia(f.get("data"));
        LocalTime hora = hora(f.get("hora"));
        if (primeiro == null) {
            erros.put("data", "Informe o dia.");
        } else if (!diaPossivel(primeiro) || diasExtras.stream().map(AgendaServico::dia).anyMatch(d -> d != null && !diaPossivel(d))) {
            erros.put("data", DIA_IMPOSSIVEL);
        }
        if (hora == null) {
            erros.put("hora", "Informe o horário.");
        }
        String tipo = f.getOrDefault("tipo", "SESSAO");
        if (!TIPOS.contains(tipo)) {
            erros.put("tipo", "Escolha o tipo.");
        }
        if (!erros.isEmpty()) {
            return Retorno.falhou(erros);
        }
        TreeSet<LocalDate> dias = new TreeSet<>();
        dias.add(primeiro);
        for (String extra : diasExtras) {
            LocalDate d = dia(extra);
            if (d != null) {
                dias.add(d);
            }
        }
        Integer profissional = inteiro(f.get("profissional"));
        String observacao = f.getOrDefault("observacao", "").strip();
        return escrita.executar(c -> {
            Tratamento t = encaminhamentos.tratamento(escopo, tratamentoId)
                    .orElseThrow(() -> new NaoEncontrado("Tratamento"));
            for (LocalDate d : dias) {
                Optional<String> repetido = repetido(escopo, t.pacienteId(), d.atTime(hora), null);
                if (repetido.isPresent()) {
                    return Retorno.falhou(Map.of("hora", repetido.get()));
                }
            }
            java.util.concurrent.atomic.AtomicBoolean primeiraMarcacao = new java.util.concurrent.atomic.AtomicBoolean(
                    "AGUARDANDO".equals(t.situacao()));
            for (LocalDate d : dias) {
                LocalDateTime inicio = d.atTime(hora);
                agenda.criar(escopo, t.id(), inicio, DURACAO_PADRAO, tipo, profissional, observacao, acesso.usuarioId());
                String texto = "para " + inicio.format(QUANDO) + " (" + rotuloTipo(tipo) + ")";
                if (primeiraMarcacao.getAndSet(false)) {
                    fila.mudarSituacao(acesso, escopo, t.id(), "AGENDADO",
                            Map.of("data", LocalDate.now().toString(), "observacao", texto));
                } else {
                    eventos.registrar(escopo, t.pacienteId(), t.encaminhamentoId(), t.id(), "AGENDADO",
                            "Agendado — " + t.tipo() + " — " + texto, LocalDate.now(), acesso.usuarioId());
                }
            }
            return Retorno.deu(t.pacienteId());
        });
    }

    // ------------------------------------------------------------------ resultado

    /** Marca como atendido (o botão da lista do dia). */
    public Retorno atendido(Acesso acesso, Escopo escopo, int id) {
        return registrarResultado(acesso, escopo, id, "ATENDIDO", Map.of());
    }

    /** Atendido, falta, desmarcação, cancelamento ou desfazer — e o que acontece com o paciente depois. */
    public Retorno registrarResultado(Acesso acesso, Escopo escopo, int id, String resultado, Map<String, String> f) {
        if (!RESULTADOS.contains(resultado)) {
            return Retorno.falhou("Resultado desconhecido.");
        }
        String depois = f.getOrDefault("depois", DEPOIS_CONTINUA);
        Integer motivo = inteiro(f.get("motivo"));
        if (DEPOIS_SAIR.equals(depois) && motivo == null && !"ATENDIDO".equals(resultado)) {
            return Retorno.falhou(Map.of("motivo", "Escolha o motivo da saída."));
        }
        String observacao = f.getOrDefault("observacao", "").strip();
        Visibilidade vis = visibilidade(acesso);
        return escrita.executar(c -> {
            Horario h = agenda.obter(escopo, vis, id).orElseThrow(() -> new NaoEncontrado("Horário"));
            Tratamento t = encaminhamentos.tratamento(escopo, h.tratamentoId())
                    .orElseThrow(() -> new NaoEncontrado("Tratamento"));
            LocalDate diaDoHorario = h.inicio().toLocalDate();
            String sobre = rotuloTipo(h.tipo()) + " de " + h.inicio().format(QUANDO);
            if (!"ATENDIDO".equals(resultado) && apac.enviado(escopo, id)) {
                return Retorno.falhou("Este atendimento já foi enviado ao faturamento e não pode ser desfeito.");
            }
            if (List.of("ATENDIDO", "FALTOU").contains(resultado) && diaDoHorario.isAfter(hoje.get())) {
                return Retorno.falhou("Este horário é de " + h.inicio().format(QUANDO) + ": só dá para marcar “"
                        + rotuloResultado(resultado) + "” no dia.");
            }
            if ("ATENDIDO".equals(resultado) && "ATENDIDO".equals(h.resultado())) {
                if (!observacao.isEmpty()) {
                    agenda.mudarResultado(escopo, vis, id, resultado, observacao);
                }
                return Retorno.deu(t.pacienteId());    // clicou duas vezes: não repete no histórico
            }
            if ("ATENDIDO".equals(resultado) || "AGENDADO".equals(resultado)) {
                Optional<String> repetido = repetido(escopo, h.pacienteId(), h.inicio(), id);
                if (repetido.isPresent()) {
                    return Retorno.falhou(repetido.get());
                }
            }
            agenda.mudarResultado(escopo, vis, id, resultado, observacao);
            apac.resultadoMudou(acesso, escopo, id, resultado);
            String complemento = observacao.isEmpty() ? "" : " — " + observacao;

            if ("ATENDIDO".equals(resultado)) {
                if (!"ATENDIDO".equals(t.situacao())) {
                    fila.mudarSituacao(acesso, escopo, t.id(), "ATENDIDO",
                            Map.of("data", hojeOuAntes(diaDoHorario).toString(), "observacao", sobre));
                } else {
                    eventos.registrar(escopo, t.pacienteId(), t.encaminhamentoId(), t.id(), "ATENDIDO",
                            "Atendido — " + t.tipo() + " — " + sobre + complemento, diaDoHorario, acesso.usuarioId());
                }
                return Retorno.deu(t.pacienteId());
            }
            if ("AGENDADO".equals(resultado)) {
                eventos.registrar(escopo, t.pacienteId(), t.encaminhamentoId(), t.id(), "OUTRO",
                        "Resultado corrigido para “agendado” — " + t.tipo() + " — " + sobre + complemento, diaDoHorario,
                        acesso.usuarioId());
                return Retorno.deu(t.pacienteId());
            }
            String texto = switch (resultado) {
                case "FALTOU" -> "Faltou";
                case "JUSTIFICADA" -> "Falta justificada";
                case "CANCELADO" -> "Atendimento cancelado pela unidade";
                default -> "Desmarcado pelo paciente";
            };
            // desmarcar ou cancelar não é falta: não entra na contagem de faltosos
            String tipoEvento = "CANCELADO".equals(resultado) || "DESMARCADO".equals(resultado) ? "OUTRO" : "FALTOU";
            eventos.registrar(escopo, t.pacienteId(), t.encaminhamentoId(), t.id(), tipoEvento,
                    texto + " — " + t.tipo() + " — " + sobre + complemento, diaDoHorario, acesso.usuarioId());
            if (DEPOIS_FILA.equals(depois) && !"AGUARDANDO".equals(t.situacao())) {
                fila.mudarSituacao(acesso, escopo, t.id(), "AGUARDANDO",
                        Map.of("data", hojeOuAntes(diaDoHorario).toString()));
            } else if (DEPOIS_SAIR.equals(depois)) {
                Map<String, String> saida = new LinkedHashMap<>();
                saida.put("data", hojeOuAntes(diaDoHorario).toString());
                saida.put("motivo", String.valueOf(motivo));
                fila.mudarSituacao(acesso, escopo, t.id(), "SAIU", saida);
            }
            return Retorno.deu(t.pacienteId());
        });
    }

    // ------------------------------------------------------------------ remarcar

    /** Remarca um horário ainda agendado; um que já teve resultado (ex.: faltou) gera um novo agendamento. */
    public Retorno remarcar(Acesso acesso, Escopo escopo, int id, LocalDateTime novoInicio) {
        Visibilidade vis = visibilidade(acesso);
        if (!diaPossivel(novoInicio.toLocalDate())) {
            return Retorno.falhou(Map.of("data", DIA_IMPOSSIVEL));
        }
        return escrita.executar(c -> {
            Horario h = agenda.obter(escopo, vis, id).orElseThrow(() -> new NaoEncontrado("Horário"));
            Tratamento t = encaminhamentos.tratamento(escopo, h.tratamentoId())
                    .orElseThrow(() -> new NaoEncontrado("Tratamento"));
            if (h.inicio().equals(novoInicio)) {
                return Retorno.deu(t.pacienteId());
            }
            Optional<String> repetido = repetido(escopo, h.pacienteId(), novoInicio, id);
            if (repetido.isPresent()) {
                return Retorno.falhou(Map.of("hora", repetido.get()));
            }
            if (h.pendente()) {
                agenda.remarcar(escopo, vis, id, novoInicio);
                eventos.registrar(escopo, t.pacienteId(), t.encaminhamentoId(), t.id(), "AGENDADO",
                        "Remarcado — " + t.tipo() + " — de " + h.inicio().format(QUANDO) + " para "
                                + novoInicio.format(QUANDO), LocalDate.now(), acesso.usuarioId());
            } else {
                agenda.criar(escopo, t.id(), novoInicio, DURACAO_PADRAO, h.tipo(), h.profissionalId(), "",
                        acesso.usuarioId());
                eventos.registrar(escopo, t.pacienteId(), t.encaminhamentoId(), t.id(), "AGENDADO",
                        "Agendado — " + t.tipo() + " — para " + novoInicio.format(QUANDO) + " (" + rotuloTipo(h.tipo())
                                + ")", LocalDate.now(), acesso.usuarioId());
            }
            return Retorno.deu(t.pacienteId());
        });
    }

    /** O dia e a hora do formulário da janela "remarcar". */
    public Retorno remarcar(Acesso acesso, Escopo escopo, int id, Map<String, String> f) {
        LocalDate d = dia(f.get("data"));
        LocalTime h = hora(f.get("hora"));
        if (d == null || h == null) {
            return Retorno.falhou(Map.of(d == null ? "data" : "hora", "Informe o novo dia e horário."));
        }
        return remarcar(acesso, escopo, id, d.atTime(h));
    }
}
