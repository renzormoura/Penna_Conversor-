package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.AuditoriaRepo;
import br.com.penna.web.atendimento.dados.BairrosRepo;
import br.com.penna.web.atendimento.dados.AuditoriaRepo.Filtro;
import br.com.penna.web.atendimento.dados.BpaRepo;
import br.com.penna.web.atendimento.dados.ContasRepo;
import br.com.penna.web.atendimento.dados.EquipeRepo;
import br.com.penna.web.atendimento.dados.ListasRepo;
import br.com.penna.web.atendimento.dados.ListasRepo.Lista;
import br.com.penna.web.atendimento.dados.PerfisRepo;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo;
import br.com.penna.web.atendimento.servicos.BpaServico;
import br.com.penna.web.atendimento.servicos.ConfiguracoesServico;
import br.com.penna.web.atendimento.servicos.DadosProfissionaisServico;
import br.com.penna.web.atendimento.servicos.Retorno;
import br.com.penna.web.servicos.ErroUsuario;
import br.com.penna.web.web.ErroHttp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Configurações do setor (listas, tratamentos e equipe) e a auditoria. A equipe é só da coordenação e do administrador. */
@Controller
@RequestMapping("/atendimento")
public class ConfiguracoesControlador {

    private static final Map<String, Lista> LISTAS = new LinkedHashMap<>();
    private static final Map<String, String> TITULOS = new LinkedHashMap<>();
    private static final int POR_PAGINA = 50;

    static {
        LISTAS.put("diagnosticos", Lista.DIAGNOSTICO);
        LISTAS.put("unidades", Lista.UNIDADE_ORIGEM);
        LISTAS.put("motivos", Lista.MOTIVO_SAIDA);
        TITULOS.put("diagnosticos", "Indicações (diagnósticos)");
        TITULOS.put("unidades", "Unidades que encaminham");
        TITULOS.put("motivos", "Motivos de saída e alta");
    }

    private final ContextoWeb contexto;
    private final ConfiguracoesServico servico;
    private final ListasRepo listas;
    private final TiposTratamentoRepo tipos;
    private final EquipeRepo equipe;
    private final AuditoriaRepo auditoria;
    private final ContasRepo contas;
    private final BairrosRepo bairros;
    private final DadosProfissionaisServico dados;
    private final BpaServico bpa;
    private final BpaRepo bpaRepo;

    public ConfiguracoesControlador(ContextoWeb contexto, ConfiguracoesServico servico, ListasRepo listas,
            TiposTratamentoRepo tipos, EquipeRepo equipe, AuditoriaRepo auditoria, BairrosRepo bairros, ContasRepo contas,
            DadosProfissionaisServico dados, BpaServico bpa, BpaRepo bpaRepo) {
        this.bpa = bpa;
        this.bpaRepo = bpaRepo;
        this.dados = dados;
        this.bairros = bairros;
        this.contexto = contexto;
        this.servico = servico;
        this.listas = listas;
        this.tipos = tipos;
        this.equipe = equipe;
        this.auditoria = auditoria;
        this.contas = contas;
    }

    private ContextoWeb.Tela coordenacao(HttpServletRequest pedido, HttpServletResponse resposta, boolean gravando) {
        if (gravando) {
            ContextoWeb.exigirOrigemPropria(pedido);
        }
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (tela.seguir() && !tela.acesso().coordena()) {
            throw new ErroHttp(403, "Só a coordenação mexe nas configurações.");
        }
        return tela;
    }

    /** Tratamentos e listas: a coordenação e o faturamento. */
    private ContextoWeb.Tela configuracao(HttpServletRequest pedido, HttpServletResponse resposta, boolean gravando) {
        if (gravando) {
            ContextoWeb.exigirOrigemPropria(pedido);
        }
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (tela.seguir() && !tela.acesso().configura()) {
            throw new ErroHttp(403, "Só a coordenação e o faturamento mexem nas configurações.");
        }
        return tela;
    }

    private static Lista lista(String chave) {
        Lista l = LISTAS.get(chave);
        if (l == null) {
            throw new ErroHttp(404, "Lista desconhecida.");
        }
        return l;
    }

    // ------------------------------------------------------------------ a tela

    private String pagina(ContextoWeb.Tela tela, Model modelo, String aba, String aviso, String erro) {
        String abaCerta = "equipe".equals(aba) && tela.acesso().coordena() ? "equipe" : "listas";
        modelo.addAttribute("aba", abaCerta);
        modelo.addAttribute("aviso", aviso);
        modelo.addAttribute("erro", erro);
        boolean umSetor = tela.escopo().setorId().isPresent();
        modelo.addAttribute("umSetor", umSetor);
        if (umSetor) {
            Map<String, List<ListasRepo.Item>> itens = new LinkedHashMap<>();
            LISTAS.forEach((chave, l) -> itens.put(chave, listas.listar(tela.escopo(), l, false)));
            modelo.addAttribute("listas", itens);
            modelo.addAttribute("titulos", TITULOS);
            modelo.addAttribute("tratamentos", tipos.listar(tela.escopo(), false));
            boolean codigos = veCodigos(tela);
            modelo.addAttribute("veCodigos", codigos);
            Map<Integer, BpaRepo.Tratamento> porTratamento = new HashMap<>();
            if (codigos) {
                bpaRepo.tratamentos(tela.escopo(), false).forEach(t -> porTratamento.put(t.id(), t));
            }
            modelo.addAttribute("codigos", porTratamento);
            if (!modelo.containsAttribute("novo")) {
                modelo.addAttribute("novo", Map.of());
            }
            modelo.addAttribute("bairros", bairros.todos());
            List<EquipeRepo.Membro> membros = equipe.listar(tela.escopo());
            modelo.addAttribute("membros", membros);
            modelo.addAttribute("ocultas", equipe.ocultas(tela.escopo()));
            modelo.addAttribute("prontos", dados.prontos());
            if (!modelo.containsAttribute("digitado")) {
                modelo.addAttribute("digitado", Map.of());
            }
        }
        // A coordenação tem a equipe como item próprio do menu; o administrador a alcança só por Configurações.
        boolean itemProprio = "equipe".equals(abaCerta) && tela.acesso().perfil() == PerfisRepo.Perfil.COORDENACAO;
        contexto.preencher(modelo, tela, itemProprio ? "equipe" : "configuracoes");
        return "atendimento/configuracoes";
    }

    private String resposta(ContextoWeb.Tela tela, Model modelo, String aba, Retorno r, String aviso) {
        return pagina(tela, modelo, aba, r.ok() ? aviso : null, r.ok() ? null : r.erros().values().iterator().next());
    }

    @GetMapping("/configuracoes")
    public String tela(@RequestParam(name = "aba", required = false) String aba, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = configuracao(pedido, resposta, false);
        return tela.seguir() ? pagina(tela, modelo, aba, null, null) : tela.desvio();
    }

    // ------------------------------------------------------------------ listas

    @PostMapping("/configuracoes/listas/{lista}/novo")
    public String novoItem(@PathVariable String lista, @RequestParam("nome") String nome, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = configuracao(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        return resposta(tela, modelo, "listas", servico.adicionarItem(tela.acesso(), tela.escopo(), lista(lista), nome),
                "Item adicionado.");
    }

    @PostMapping("/configuracoes/listas/{lista}/{id}/renomear")
    public String renomearItem(@PathVariable String lista, @PathVariable int id, @RequestParam("nome") String nome,
            HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = configuracao(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        return resposta(tela, modelo, "listas", servico.renomearItem(tela.acesso(), tela.escopo(), lista(lista), id, nome),
                "Nome atualizado.");
    }

    @PostMapping("/configuracoes/listas/{lista}/{id}/ativo")
    public String ativoItem(@PathVariable String lista, @PathVariable int id, @RequestParam("ativo") boolean ativo,
            HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = configuracao(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        servico.ativarItem(tela.acesso(), tela.escopo(), lista(lista), id, ativo);
        return pagina(tela, modelo, "listas", ativo ? "Item ativado." : "Item desativado.", null);
    }

    // ------------------------------------------------------------------ bairros

    @PostMapping("/configuracoes/bairros/novo")
    public String novoBairro(@RequestParam("nome") String nome, HttpServletRequest pedido, HttpServletResponse resposta,
            Model modelo) {
        ContextoWeb.Tela tela = configuracao(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        return resposta(tela, modelo, "listas", servico.adicionarBairro(tela.acesso(), nome), "Bairro adicionado.");
    }

    @PostMapping("/configuracoes/bairros/{id}/renomear")
    public String renomearBairro(@PathVariable int id, @RequestParam("nome") String nome, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = configuracao(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        return resposta(tela, modelo, "listas", servico.renomearBairro(tela.acesso(), id, nome), "Nome atualizado.");
    }

    @PostMapping("/configuracoes/bairros/{id}/ativo")
    public String ativoBairro(@PathVariable int id, @RequestParam("ativo") boolean ativo, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = configuracao(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        servico.ativarBairro(tela.acesso(), id, ativo);
        return pagina(tela, modelo, "listas", ativo ? "Bairro ativado." : "Bairro desativado.", null);
    }

    // ------------------------------------------------------------------ tratamentos

    /** Grava o tratamento e, se quem salva cuida dos códigos, o BPA dele; um código errado não grava nada. */
    private Retorno comCodigos(ContextoWeb.Tela tela, int id, String nome, Map<String, String> form,
            java.util.function.Supplier<Retorno> gravar) {
        if (!veCodigos(tela) || !form.containsKey("procedimento")) {
            return gravar.get();
        }
        BpaRepo.Tratamento t;
        try {
            t = BpaServico.codigos(id, nome.strip(), form, "");
        } catch (ErroUsuario e) {
            return Retorno.falhou(e.getMessage());
        }
        Retorno r = gravar.get();
        if (r.ok()) {
            bpa.gravarCodigos(tela.acesso(), tela.escopo(), new BpaRepo.Tratamento(r.id(), t.nome(), t.procedimento(), t.servico(),
                    t.classificacao(), t.cid()));
        }
        return r;
    }

    private static boolean veCodigos(ContextoWeb.Tela tela) {
        return tela.acesso().gereUsuarios() && PortaDoBpa.usaBpa(tela);
    }

    @PostMapping("/configuracoes/tratamentos/novo")
    public String novoTratamento(@RequestParam("nome") String nome, @RequestParam(name = "cor", defaultValue = "") String cor,
            @RequestParam Map<String, String> form, HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = configuracao(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Retorno r = comCodigos(tela, 0, nome, form, () -> servico.adicionarTratamento(tela.acesso(), tela.escopo(), nome, cor));
        if (!r.ok()) {
            modelo.addAttribute("novo", form);
        }
        return resposta(tela, modelo, "listas", r, "Tratamento adicionado.");
    }

    @PostMapping("/configuracoes/tratamentos/{id}/editar")
    public String editarTratamento(@PathVariable int id, @RequestParam("nome") String nome,
            @RequestParam(name = "cor", defaultValue = "") String cor, @RequestParam(name = "ordem", defaultValue = "") String ordem,
            @RequestParam Map<String, String> form, HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = configuracao(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        return resposta(tela, modelo, "listas", comCodigos(tela, id, nome, form,
                () -> servico.editarTratamento(tela.acesso(), tela.escopo(), id, nome, cor, ordem)), "Tratamento atualizado.");
    }

    @PostMapping("/configuracoes/tratamentos/{id}/apac")
    public String apacDoTratamento(@PathVariable int id, @RequestParam("apac") String apac, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = configuracao(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Retorno r = servico.definirApac(tela.acesso(), tela.escopo(), id, apac);
        return pagina(tela, modelo, "listas", r.ok() ? "Número de APAC do tratamento atualizado." : null,
                r.ok() ? null : r.erros().values().iterator().next());
    }

    @PostMapping("/configuracoes/tratamentos/{id}/ativo")
    public String ativoTratamento(@PathVariable int id, @RequestParam("ativo") boolean ativo, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = configuracao(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        servico.ativarTratamento(tela.acesso(), tela.escopo(), id, ativo);
        return pagina(tela, modelo, "listas", ativo ? "Tratamento ativado." : "Tratamento desativado.", null);
    }

    // ------------------------------------------------------------------ equipe

    @PostMapping("/configuracoes/equipe/novo")
    public String novoMembro(@RequestParam("login") String login, @RequestParam("nome") String nome,
            @RequestParam("senha") String senha, @RequestParam(name = "perfil", defaultValue = "FUNCIONARIO") String perfil,
            HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = coordenacao(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Retorno r = servico.criarMembro(tela.acesso(), tela.escopo(), login, nome, senha, perfil, pedido::getParameter);
        if (!r.ok()) {
            modelo.addAttribute("digitado", PerfilControlador.digitado(pedido));
        }
        return resposta(tela, modelo, "equipe", r,
                "Conta criada. A pessoa troca a senha ao entrar.");
    }

    @PostMapping("/configuracoes/equipe/{id}/senha")
    public String senhaMembro(@PathVariable int id, @RequestParam("senha") String senha, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = coordenacao(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        return resposta(tela, modelo, "equipe", servico.redefinirSenha(tela.acesso(), tela.escopo(), id, senha),
                "Senha provisória definida. A pessoa troca ao entrar.");
    }

    @PostMapping("/configuracoes/equipe/{id}/ativo")
    public String ativoMembro(@PathVariable int id, @RequestParam("ativo") boolean ativo, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = coordenacao(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        return resposta(tela, modelo, "equipe", servico.definirAtivo(tela.acesso(), tela.escopo(), id, ativo),
                ativo ? "Acesso devolvido." : "Acesso revogado.");
    }

    @PostMapping("/configuracoes/equipe/{id}/agendas")
    public String agendas(@PathVariable int id, @RequestParam(name = "visiveis", required = false) List<Integer> visiveis,
            HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = coordenacao(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Set<Integer> v = visiveis == null ? new HashSet<>() : new HashSet<>(visiveis);
        servico.definirAgendas(tela.acesso(), tela.escopo(), id, v);
        return pagina(tela, modelo, "equipe", "Agendas atualizadas.", null);
    }

    // ------------------------------------------------------------------ auditoria

    private static LocalDate data(String texto) {
        try {
            return texto == null || texto.isBlank() ? null : LocalDate.parse(texto.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Integer inteiro(String texto) {
        try {
            return texto == null || texto.isBlank() ? null : Integer.valueOf(texto.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @GetMapping("/auditoria")
    public String auditoria(@RequestParam(name = "usuario", required = false) String usuario,
            @RequestParam(name = "tipo", required = false) String tipo, @RequestParam(name = "de", required = false) String de,
            @RequestParam(name = "ate", required = false) String ate, @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "pagina", defaultValue = "1") int pagina,
            @RequestParam(name = "origem", defaultValue = "atendimento") String origem, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        if (!tela.acesso().veTudo()) {
            throw new ErroHttp(403, "A auditoria é do faturamento, do master e do administrador.");
        }
        boolean penna = "penna".equals(origem);
        boolean comOcultos = tela.acesso().administrador();
        Filtro filtro = new Filtro(inteiro(usuario), tipo, data(de), data(ate), q);
        long total = penna ? auditoria.contarPenna(tela.escopo(), filtro, comOcultos)
                : auditoria.contar(tela.escopo(), filtro, comOcultos);
        int paginas = (int) Math.max(1, (total + POR_PAGINA - 1) / POR_PAGINA);
        int atual = Math.min(Math.max(1, pagina), paginas);
        int pulo = (atual - 1) * POR_PAGINA;
        modelo.addAttribute("penna", penna);
        modelo.addAttribute("registros", penna ? List.of()
                : auditoria.listar(tela.escopo(), filtro, comOcultos, POR_PAGINA, pulo));
        modelo.addAttribute("fatos", penna ? auditoria.listarPenna(tela.escopo(), filtro, comOcultos, POR_PAGINA, pulo)
                : List.of());
        modelo.addAttribute("total", total);
        modelo.addAttribute("pagina", atual);
        modelo.addAttribute("paginas", paginas);
        modelo.addAttribute("membros", contas.listar(comOcultos).stream()
                .filter(c -> tela.setor().map(s -> s.nome().equals(c.setor())).orElse(true)).toList());
        modelo.addAttribute("tiposEvento", List.of("CADASTRO", "DADOS", "ENCAMINHAMENTO", "FILA", "AGENDADO", "ATENDIDO",
                "PRIORIDADE", "FALTOU", "CONTATO", "ALTA", "SAIU", "ARQUIVADO", "OUTRO"));
        Map<String, String> f = new LinkedHashMap<>();
        f.put("usuario", usuario == null ? "" : usuario);
        f.put("tipo", tipo == null ? "" : tipo);
        f.put("de", de == null ? "" : de);
        f.put("ate", ate == null ? "" : ate);
        f.put("q", q == null ? "" : q);
        modelo.addAttribute("f", f);
        contexto.preencher(modelo, tela, "auditoria");
        return "atendimento/auditoria";
    }
}
