package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.EncaminhamentosRepo;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo.Dados;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo.Tratamento;
import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.EventosRepo;
import br.com.penna.web.atendimento.dados.ListasRepo;
import br.com.penna.web.atendimento.dados.ListasRepo.Lista;
import br.com.penna.web.atendimento.dados.NaoEncontrado;
import br.com.penna.web.atendimento.dados.PacientesRepo;
import br.com.penna.web.atendimento.dados.PacientesRepo.Paciente;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo.Tipo;
import br.com.penna.web.dados.Escrita;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * O encaminhamento e a fila de espera. Cada ação muda o registro e grava um fato na linha do tempo; não há regra
 * automática: o sistema só faz o que o funcionário escolheu.
 */
public final class FilaServico {

    public static final List<String> PRIORIDADES = List.of("URGENTE", "PRIORIDADE", "NORMAL", "CRONICO");
    public static final List<String> SITUACOES = List.of("AGUARDANDO", "AGENDADO", "ATENDIDO", "ALTA", "SAIU");
    private static final List<String> REGIOES = List.of("", "CERVICAL", "TORACICA", "LOMBAR", "OMBRO", "COTOVELO",
            "PUNHO_MAO", "QUADRIL", "JOELHO", "TORNOZELO_PE", "NEUROLOGICO", "MULTIPLAS", "OUTRA");

    private final Escrita escrita;
    private final PacientesServico pacientesServico;
    private final PacientesRepo pacientes;
    private final EncaminhamentosRepo encaminhamentos;
    private final EventosRepo eventos;
    private final TiposTratamentoRepo tipos;
    private final ListasRepo listas;

    public FilaServico(Escrita escrita, PacientesServico pacientesServico, PacientesRepo pacientes,
            EncaminhamentosRepo encaminhamentos, EventosRepo eventos, TiposTratamentoRepo tipos, ListasRepo listas) {
        this.escrita = escrita;
        this.pacientesServico = pacientesServico;
        this.pacientes = pacientes;
        this.encaminhamentos = encaminhamentos;
        this.eventos = eventos;
        this.tipos = tipos;
        this.listas = listas;
    }

    public static String rotuloPrioridade(String p) {
        return switch (p) {
            case "URGENTE" -> "Urgente";
            case "PRIORIDADE" -> "Prioridade";
            case "CRONICO" -> "Crônico";
            default -> "Normal";
        };
    }

    public static String rotuloSituacao(String s) {
        return switch (s) {
            case "AGUARDANDO" -> "Aguardando";
            case "AGENDADO" -> "Agendado";
            case "ATENDIDO" -> "Atendido";
            case "ALTA" -> "Alta";
            default -> "Saiu";
        };
    }

    private static LocalDate data(Map<String, String> f, String chave, Map<String, String> erros, boolean obrigatoria) {
        String valor = f.getOrDefault(chave, "").strip();
        if (valor.isEmpty()) {
            if (obrigatoria) {
                erros.put(chave, "Informe a data.");
            }
            return null;
        }
        try {
            LocalDate d = LocalDate.parse(valor);
            if (d.isAfter(LocalDate.now())) {
                erros.put(chave, "A data não pode ser no futuro.");
            }
            return d;
        } catch (DateTimeParseException e) {
            erros.put(chave, "Data inválida.");
            return null;
        }
    }

    private static Integer inteiro(String valor) {
        try {
            return valor == null || valor.isBlank() ? null : Integer.valueOf(valor.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Registra o encaminhamento. Com {@code pacienteId} nulo, cadastra antes o paciente (campos {@code p_*} no formulário,
     * sem o prefixo) na mesma transação: os passos valem juntos ou nenhum.
     */
    public Retorno novoEncaminhamento(Acesso acesso, Escopo escopo, Integer pacienteId, Map<String, String> f,
            List<Integer> tiposPedidos) {
        if (escopo.setorId().isEmpty()) {
            return Retorno.falhou("Escolha um setor (no alto da tela) para registrar o encaminhamento.");
        }
        Map<String, String> erros = new LinkedHashMap<>();
        if (pacienteId == null) {
            erros.putAll(prefixar("p_", pacientesServico.validar(semPrefixo(f, "p_"), true)));
        }
        String prioridade = f.getOrDefault("prioridade", "NORMAL");
        if (!PRIORIDADES.contains(prioridade)) {
            erros.put("prioridade", "Escolha a prioridade.");
        }
        LocalDate entrega = data(f, "data_entrega", erros, true);
        LocalDate pedido = data(f, "data_pedido", erros, false);
        if (tiposPedidos.isEmpty()) {
            erros.put("tratamentos", "Escolha pelo menos um tratamento.");
        }
        Integer diagnostico = inteiro(f.get("diagnostico"));
        if (diagnostico == null) {
            erros.put("diagnostico", "Escolha o diagnóstico (indicação).");
        }
        String regiao = f.getOrDefault("regiao", "").strip();
        String lado = f.getOrDefault("lado", "").strip();
        if (!REGIOES.contains(regiao) || !List.of("", "D", "E", "B").contains(lado)) {
            erros.put("regiao", "Região ou lado inválido.");
        }
        if (!erros.isEmpty()) {
            return Retorno.falhou(erros);
        }
        Dados dados = new Dados(prioridade, entrega, pedido, inteiro(f.get("unidade")), f.getOrDefault("medico", "").strip(),
                diagnostico, f.getOrDefault("complemento", "").strip(), regiao, lado,
                f.getOrDefault("observacao", "").strip());
        return escrita.executar(c -> {
            int idPaciente;
            if (pacienteId == null) {
                Retorno novo = pacientesServico.gravarNovo(acesso, escopo, semPrefixo(f, "p_"));
                if (!novo.ok()) {
                    return Retorno.falhou(prefixar("p_", novo.erros()));
                }
                idPaciente = novo.id();
            } else {
                idPaciente = pacientes.obter(escopo, pacienteId).filter(p -> !p.arquivado()).map(Paciente::id)
                        .orElseThrow(() -> new NaoEncontrado("Paciente"));
            }
            int enc = encaminhamentos.criar(escopo, idPaciente, dados, tiposPedidos, acesso.usuarioId());
            List<Tipo> pedidos = tiposPedidos.stream().distinct()
                    .map(id -> tipos.obter(escopo, id).orElseThrow(() -> new NaoEncontrado("Tratamento"))).toList();
            String nomes = String.join(", ", pedidos.stream().map(Tipo::nome).toList());
            eventos.registrar(escopo, idPaciente, enc, null, "ENCAMINHAMENTO", "Encaminhamento recebido (" + nomes
                    + ") · prioridade " + rotuloPrioridade(prioridade).toLowerCase(), entrega, acesso.usuarioId());
            for (Tipo t : pedidos) {
                eventos.registrar(escopo, idPaciente, enc, null, "FILA", "Entrou na fila de " + t.nome(), entrega,
                        acesso.usuarioId());
            }
            return Retorno.deu(idPaciente);
        });
    }

    private static Map<String, String> semPrefixo(Map<String, String> f, String prefixo) {
        Map<String, String> r = new LinkedHashMap<>();
        f.forEach((k, v) -> {
            if (k.startsWith(prefixo)) {
                r.put(k.substring(prefixo.length()), v);
            }
        });
        return r;
    }

    private static Map<String, String> prefixar(String prefixo, Map<String, String> erros) {
        Map<String, String> r = new LinkedHashMap<>();
        erros.forEach((k, v) -> r.put("_".equals(k) ? k : prefixo + k, v));
        return r;
    }

    /** Muda a situação de um tratamento (e grava o fato). Devolve o id do paciente, para voltar à tela dele. */
    public Retorno mudarSituacao(Acesso acesso, Escopo escopo, int tratamentoId, String nova, Map<String, String> f) {
        if (!SITUACOES.contains(nova)) {
            return Retorno.falhou("Situação desconhecida.");
        }
        Map<String, String> erros = new LinkedHashMap<>();
        LocalDate dia = data(f, "data", erros, false);
        if (!erros.isEmpty()) {
            return Retorno.falhou(erros);
        }
        LocalDate quando = dia == null ? LocalDate.now() : dia;
        Integer motivoId = inteiro(f.get("motivo"));
        String observacao = f.getOrDefault("observacao", "").strip();
        return escrita.executar(c -> {
            Tratamento t = encaminhamentos.tratamento(escopo, tratamentoId).orElseThrow(() -> new NaoEncontrado("Tratamento"));
            encaminhamentos.mudarSituacao(escopo, t, nova, quando, motivoId);
            String nome = t.tipo();
            String motivo = motivoId == null ? "" : listas.obter(escopo, Lista.MOTIVO_SAIDA, motivoId)
                    .map(m -> " — " + m.nome()).orElse("");
            String[] fato = switch (nova) {
                case "AGUARDANDO" -> new String[] {"FILA", ("ALTA".equals(t.situacao()) || "SAIU".equals(t.situacao())
                        ? "Recolocado na fila de " : "Voltou a aguardar na fila de ") + nome};
                case "AGENDADO" -> new String[] {"AGENDADO", "Agendado — " + nome};
                case "ATENDIDO" -> new String[] {"ATENDIDO", "Atendido — " + nome};
                case "ALTA" -> new String[] {"ALTA", "Alta de " + nome + motivo};
                default -> new String[] {"SAIU", "Saiu da fila de " + nome + motivo};
            };
            eventos.registrar(escopo, t.pacienteId(), t.encaminhamentoId(), t.id(), fato[0],
                    fato[1] + (observacao.isEmpty() ? "" : " — " + observacao), quando, acesso.usuarioId());
            return Retorno.deu(t.pacienteId());
        });
    }

    /** Anota uma tentativa de contato sem sucesso. */
    public Retorno registrarContato(Acesso acesso, Escopo escopo, int tratamentoId, Map<String, String> f) {
        String observacao = f.getOrDefault("observacao", "").strip();
        return escrita.executar(c -> {
            Tratamento t = encaminhamentos.tratamento(escopo, tratamentoId).orElseThrow(() -> new NaoEncontrado("Tratamento"));
            eventos.registrar(escopo, t.pacienteId(), t.encaminhamentoId(), t.id(), "CONTATO",
                    "Tentativa de contato sem sucesso — " + t.tipo() + (observacao.isEmpty() ? "" : " — " + observacao),
                    LocalDate.now(), acesso.usuarioId());
            return Retorno.deu(t.pacienteId());
        });
    }

    /** Muda a prioridade do encaminhamento do tratamento. */
    public Retorno mudarPrioridade(Acesso acesso, Escopo escopo, int tratamentoId, String nova) {
        if (!PRIORIDADES.contains(nova)) {
            return Retorno.falhou("Prioridade desconhecida.");
        }
        return escrita.executar(c -> {
            Tratamento t = encaminhamentos.tratamento(escopo, tratamentoId).orElseThrow(() -> new NaoEncontrado("Tratamento"));
            if (!nova.equals(t.prioridade())) {
                encaminhamentos.mudarPrioridade(escopo, t.encaminhamentoId(), nova);
                eventos.registrar(escopo, t.pacienteId(), t.encaminhamentoId(), null, "PRIORIDADE",
                        "Prioridade alterada de " + rotuloPrioridade(t.prioridade()) + " para " + rotuloPrioridade(nova),
                        LocalDate.now(), acesso.usuarioId());
            }
            return Retorno.deu(t.pacienteId());
        });
    }
}
