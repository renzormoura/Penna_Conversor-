package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.BairrosRepo;
import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.EventosRepo;
import br.com.penna.web.atendimento.dados.NaoEncontrado;
import br.com.penna.web.atendimento.dados.PacientesRepo;
import br.com.penna.web.atendimento.dados.PacientesRepo.NovoPaciente;
import br.com.penna.web.atendimento.dados.PacientesRepo.Paciente;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.web.ErroHttp;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;

/** Cadastro, edição e arquivamento de pacientes, com as regras do FisioViewer e a linha do tempo. */
public final class PacientesServico {

    private final Escrita escrita;
    private final PacientesRepo pacientes;
    private final BairrosRepo bairros;
    private final EventosRepo eventos;

    public PacientesServico(Escrita escrita, PacientesRepo pacientes, BairrosRepo bairros, EventosRepo eventos) {
        this.escrita = escrita;
        this.pacientes = pacientes;
        this.bairros = bairros;
        this.eventos = eventos;
    }

    private static String v(Map<String, String> f, String chave) {
        String valor = f.get(chave);
        return valor == null ? "" : valor.strip();
    }

    /**
     * Lê o formulário. Cadastro novo exige nascimento, sexo, telefone e CPF ou Cartão SUS; a edição de quem já existe não
     * (importados das planilhas podem ter lacunas). Devolve os erros por campo (vazio = válido).
     */
    Map<String, String> validar(Map<String, String> f, boolean exigirCompleto) {
        Map<String, String> erros = new LinkedHashMap<>();
        if (v(f, "nome").isEmpty()) {
            erros.put("nome", "Informe o nome completo.");
        }
        String nascimento = v(f, "data_nascimento");
        if (nascimento.isEmpty()) {
            if (exigirCompleto) {
                erros.put("data_nascimento", "Informe a data de nascimento.");
            }
        } else {
            try {
                if (LocalDate.parse(nascimento).isAfter(LocalDate.now())) {
                    erros.put("data_nascimento", "A data de nascimento não pode ser no futuro.");
                }
            } catch (DateTimeParseException e) {
                erros.put("data_nascimento", "Data de nascimento inválida.");
            }
        }
        String sexo = v(f, "sexo");
        if (sexo.isEmpty() ? exigirCompleto : !List.of("F", "M", "O").contains(sexo)) {
            erros.put("sexo", "Escolha o sexo.");
        }
        if (exigirCompleto && v(f, "telefone").isEmpty()) {
            erros.put("telefone", "Informe um telefone.");
        }
        String cpf = Documentos.soDigitos(f.get("cpf"));
        String cns = Documentos.soDigitos(f.get("cns"));
        if (!cpf.isEmpty() && !Documentos.cpfValido(cpf)) {
            erros.put("cpf", "CPF inválido. Confira os números.");
        }
        if (!cns.isEmpty() && !Documentos.cnsValido(cns)) {
            erros.put("cns", "Cartão SUS inválido. Confira os 15 números.");
        }
        if (exigirCompleto && cpf.isEmpty() && cns.isEmpty()) {
            erros.put("cpf", "Informe o CPF ou o Cartão SUS.");
        }
        return erros;
    }

    private NovoPaciente montar(Map<String, String> f) {
        String nascimento = v(f, "data_nascimento");
        String bairro = v(f, "bairro");
        return new NovoPaciente(v(f, "nome"), v(f, "nome_social"), nascimento.isEmpty() ? null : LocalDate.parse(nascimento),
                v(f, "sexo"), Documentos.soDigitos(f.get("cpf")), Documentos.soDigitos(f.get("cns")), v(f, "nome_mae"),
                v(f, "telefone"), v(f, "telefone_recado"), v(f, "endereco"),
                bairro.isEmpty() ? null : bairros.acharOuCriar(bairro), v(f, "ponto_referencia"),
                v(f, "responsavel_nome"), v(f, "responsavel_telefone"), v(f, "observacoes"), false);
    }

    /** Outro paciente do mesmo setor (arquivado ou não) com o mesmo CPF ou CNS: o banco só deixa um. */
    private Optional<String> repetido(Escopo escopo, String cpf, String cns, Integer exceto) {
        return pacientes.donoDoDocumento(escopo, cpf, cns, exceto);
    }

    /** Cadastra no setor do escopo. */
    public Retorno cadastrar(Acesso acesso, Escopo escopo, Map<String, String> f) {
        if (escopo.setorId().isEmpty()) {
            return Retorno.falhou("Escolha um setor (no alto da tela) para cadastrar.");
        }
        Map<String, String> erros = validar(f, true);
        if (!erros.isEmpty()) {
            return Retorno.falhou(erros);
        }
        return gravarNovo(acesso, escopo, f);
    }

    /** Já validado: grava o novo paciente e o fato "Paciente cadastrado". */
    Retorno gravarNovo(Acesso acesso, Escopo escopo, Map<String, String> f) {
        try {
            return escrita.executar(c -> {
                String cpf = Documentos.soDigitos(f.get("cpf"));
                String cns = Documentos.soDigitos(f.get("cns"));
                Optional<String> igual = repetido(escopo, cpf, cns, null);
                if (igual.isPresent()) {
                    return Retorno.falhou(Map.of(cpf.isEmpty() ? "cns" : "cpf",
                            "Já existe um paciente com este documento: " + igual.get() + "."));
                }
                int id = pacientes.criar(escopo, montar(f), acesso.usuarioId());
                eventos.registrar(escopo, id, "CADASTRO", "Paciente cadastrado", LocalDate.now(), acesso.usuarioId());
                return Retorno.deu(id);
            });
        } catch (DuplicateKeyException e) {
            return Retorno.falhou("Já existe um paciente com este CPF ou Cartão SUS neste setor.");
        }
    }

    /** Edita os dados de um paciente do escopo. */
    public Retorno editar(Acesso acesso, Escopo escopo, int id, Map<String, String> f) {
        Map<String, String> erros = validar(f, false);
        if (!erros.isEmpty()) {
            return Retorno.falhou(erros);
        }
        try {
            return escrita.executar(c -> {
                Paciente antes = pacientes.obter(escopo, id).filter(p -> !p.arquivado())
                        .orElseThrow(() -> new NaoEncontrado("Paciente"));
                String cpf = Documentos.soDigitos(f.get("cpf"));
                String cns = Documentos.soDigitos(f.get("cns"));
                Optional<String> igual = repetido(escopo, cpf, cns, id);
                if (igual.isPresent()) {
                    return Retorno.falhou(Map.of(cpf.isEmpty() ? "cns" : "cpf",
                            "Já existe outro paciente com este documento: " + igual.get() + "."));
                }
                NovoPaciente novo = montar(f);
                pacientes.atualizar(escopo, id, novo, acesso.usuarioId());
                List<String> mudou = camposAlterados(antes, novo);
                if (!mudou.isEmpty()) {
                    eventos.registrar(escopo, id, "DADOS", "Dados atualizados: " + String.join(", ", mudou),
                            LocalDate.now(), acesso.usuarioId());
                }
                return Retorno.deu(id);
            });
        } catch (DuplicateKeyException e) {
            return Retorno.falhou("Já existe outro paciente com este CPF ou Cartão SUS neste setor.");
        }
    }

    private static List<String> camposAlterados(Paciente a, NovoPaciente n) {
        List<String> r = new ArrayList<>();
        if (!a.nome().equals(n.nome())) {
            r.add("nome");
        }
        if (!a.nomeSocial().equals(n.nomeSocial())) {
            r.add("nome social");
        }
        if (!java.util.Objects.equals(a.dataNascimento(), n.dataNascimento())) {
            r.add("data de nascimento");
        }
        if (!a.sexo().equals(n.sexo())) {
            r.add("sexo");
        }
        if (!java.util.Objects.equals(a.cpf(), n.cpf().isEmpty() ? null : n.cpf())) {
            r.add("CPF");
        }
        if (!java.util.Objects.equals(a.cns(), n.cns().isEmpty() ? null : n.cns())) {
            r.add("cartão SUS");
        }
        if (!a.nomeMae().equals(n.nomeMae())) {
            r.add("nome da mãe");
        }
        if (!a.telefone().equals(n.telefone()) || !a.telefoneRecado().equals(n.telefoneRecado())) {
            r.add("telefone");
        }
        if (!a.endereco().equals(n.endereco()) || !java.util.Objects.equals(a.bairroId(), n.bairroId())
                || !a.pontoReferencia().equals(n.pontoReferencia())) {
            r.add("endereço");
        }
        if (!a.responsavelNome().equals(n.responsavelNome()) || !a.responsavelTelefone().equals(n.responsavelTelefone())) {
            r.add("responsável");
        }
        if (!a.observacoes().equals(n.observacoes())) {
            r.add("observações");
        }
        return r;
    }

    /** Só a coordenação arquiva; os dados continuam guardados. */
    public void arquivar(Acesso acesso, Escopo escopo, int id) {
        if (!acesso.coordena()) {
            throw new ErroHttp(403, "Só a coordenação arquiva pacientes.");
        }
        escrita.rodar(c -> {
            Paciente p = pacientes.obter(escopo, id).filter(x -> !x.arquivado())
                    .orElseThrow(() -> new NaoEncontrado("Paciente"));
            pacientes.arquivar(escopo, p.id(), acesso.usuarioId());
            eventos.registrar(escopo, p.id(), "ARQUIVADO", "Paciente arquivado pela coordenação", LocalDate.now(),
                    acesso.usuarioId());
        });
    }
}
