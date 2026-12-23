package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.BpaRepo;
import br.com.penna.web.atendimento.dados.CnesRepo;
import br.com.penna.web.atendimento.dados.LancamentosRepo;
import br.com.penna.web.atendimento.dados.LancamentosRepo.Lancamento;
import br.com.penna.web.atendimento.servicos.BpaServico;
import br.com.penna.web.atendimento.servicos.BpaServico.Item;
import br.com.penna.web.atendimento.servicos.Documentos;
import br.com.penna.web.atendimento.servicos.DominiosSus;
import br.com.penna.web.atendimento.servicos.LancamentosServico;
import br.com.penna.web.atendimento.servicos.TabelaSigtap;
import br.com.penna.web.servicos.ErroUsuario;
import br.com.penna.web.web.ErroHttp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.text.Normalizer;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;

/** O que se fazia no BPA-Mag à mão: digitar, importar remessa, importar o CNES e consultar as tabelas. */
@Controller
@RequestMapping("/atendimento/bpa")
public class BpaDigitacaoControlador {

    private static final int LINHAS_NA_TELA = 500;
    private static final int RESULTADOS = 40;
    private static final String MES = "\\d{4}-(0[1-9]|1[0-2])";

    /** As tabelas da consulta, na ordem da tela. */
    static final Map<String, String> TABELAS = new LinkedHashMap<>();

    static {
        TABELAS.put("procedimento", "Procedimento");
        TABELAS.put("cbo", "CBO (ocupação)");
        TABELAS.put("cid", "CID-10");
        TABELAS.put("classificacao", "Serviço e classificação");
        TABELAS.put("municipio", "Município");
        TABELAS.put("nacionalidade", "Nacionalidade");
        TABELAS.put("etnia", "Etnia indígena");
        TABELAS.put("logradouro", "Tipo de via");
        TABELAS.put("carater", "Caráter do atendimento");
        TABELAS.put("raca", "Raça/cor");
        TABELAS.put("complexidade", "Complexidade");
        TABELAS.put("financiamento", "Tipo de financiamento");
        TABELAS.put("unidade", "Unidades do município (CNES)");
        TABELAS.put("profissional", "Profissionais do município (CNES)");
        TABELAS.put("equipe", "Equipes do município (INE)");
    }

    /** Um resultado de busca. */
    public record Achado(String codigo, String nome) {
    }

    private final ContextoWeb contexto;
    private final PortaDoBpa porta;
    private final LancamentosServico servico;
    private final LancamentosRepo repo;
    private final BpaServico conferencia;
    private final BpaRepo bpa;
    private final CnesRepo cnes;

    public BpaDigitacaoControlador(ContextoWeb contexto, LancamentosServico servico, LancamentosRepo repo, BpaServico conferencia,
            BpaRepo bpa, CnesRepo cnes) {
        this.contexto = contexto;
        this.porta = new PortaDoBpa(contexto);
        this.servico = servico;
        this.repo = repo;
        this.conferencia = conferencia;
        this.bpa = bpa;
        this.cnes = cnes;
    }

    // ------------------------------------------------------------------ digitação

    private static boolean contem(String texto, String busca) {
        return busca.isEmpty() || simples(texto).contains(simples(busca));
    }

    private static String simples(String v) {
        return Normalizer.normalize(v, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    @GetMapping("/digitacao")
    public String lista(@RequestParam(name = "mes", required = false) String mes, @RequestParam(name = "tipo", defaultValue = "") String tipo,
            @RequestParam(name = "q", defaultValue = "") String q, @RequestParam(name = "erros", required = false) String erros,
            HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        YearMonth m = PortaDoBpa.mes(mes);
        String busca = q.strip();
        boolean usaBpa = PortaDoBpa.usaBpa(tela);
        modelo.addAttribute("usaBpa", usaBpa);
        if (!usaBpa) {
            contexto.preencher(modelo, tela, "bpa");
            return "atendimento/bpa-digitacao";
        }
        BpaServico.Conferencia c = conferencia.conferir(tela.escopo(), m);
        List<Item> todos = Stream.concat(c.itens().stream(), c.faturados().stream().map(p -> new Item(p, List.of(), List.of())))
                .filter(i -> i.p().lancamentoId() != null && (tipo.isEmpty() || tipo.equals(i.p().c("instrumento")))
                        && (erros == null || !i.pronto())
                        && (contem(i.p().c("cnes") + " " + i.p().c("prof_cns") + " " + i.p().c("prof_nome") + " " + i.p().c("cbo") + " "
                                + i.p().c("nome") + " " + i.p().c("cpf") + " " + i.p().c("cns") + " " + i.p().c("procedimento") + " "
                                + i.p().origem(), busca)))
                .toList();
        modelo.addAttribute("itens", todos.stream().limit(LINHAS_NA_TELA).toList());
        modelo.addAttribute("total", todos.size());
        modelo.addAttribute("mes", m.toString());
        modelo.addAttribute("tipo", tipo);
        modelo.addAttribute("q", busca);
        modelo.addAttribute("erros", erros != null);
        modelo.addAttribute("excluidas", pedido.getParameter("excluidas"));
        contexto.preencher(modelo, tela, "bpa");
        return "atendimento/bpa-digitacao";
    }

    private String formulario(ContextoWeb.Tela tela, Integer id, Map<String, String> v, String erro, Model modelo) {
        modelo.addAttribute("id", id);
        modelo.addAttribute("v", v);
        modelo.addAttribute("erro", erro);
        String c = v.getOrDefault("competencia", "");
        modelo.addAttribute("mes", c.matches("\\d{6}") ? c.substring(0, 4) + "-" + c.substring(4) : c);
        contexto.preencher(modelo, tela, "bpa");
        return "atendimento/bpa-linha";
    }

    /**
     * Uma linha nova. Depois de gravar, {@code de} traz a anterior: o cabeçalho (unidade, mês e profissional) continua, como
     * no BPA-Mag; com {@code repetir}, o resto também.
     */
    @GetMapping("/digitacao/nova")
    public String nova(@RequestParam(name = "tipo", defaultValue = "I") String tipo, @RequestParam(name = "mes", required = false) String mes,
            @RequestParam(name = "de", required = false) Integer de, @RequestParam(name = "repetir", required = false) String repetir,
            HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        PortaDoBpa.exigirSetor(tela);
        Map<String, String> v = new HashMap<>(Map.of("instrumento", "C".equals(tipo) ? "C" : "I", "quantidade", "1", "carater", "01",
                "nacionalidade", "010", "cod_logradouro", "081"));
        v.put("competencia", PortaDoBpa.mes(mes).format(PortaDoBpa.AAAAMM));
        v.put("cnes", bpa.cnes(tela.escopo()));
        v.put("municipio_ibge", bpa.orgao(tela.escopo()).municipioIbge());
        if (de != null) {
            Lancamento anterior = servico.obter(tela.escopo(), de);
            Map<String, String> a = anterior.campos();
            if (repetir != null) {
                v.putAll(a);
            } else {
                for (String campo : List.of("instrumento", "competencia", "cnes", "prof_cns", "prof_nome", "cbo", "ine")) {
                    v.put(campo, a.get(campo));
                }
                if ("C".equals(a.get("instrumento"))) {
                    v.put("quantidade", "");
                }
                modelo.addAttribute("gravada", anterior);
                modelo.addAttribute("pendencias", servico.pendencias(anterior));
            }
        }
        return formulario(tela, null, v, null, modelo);
    }

    @GetMapping("/digitacao/{id}")
    public String editar(@PathVariable("id") int id, HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Lancamento l = servico.obter(tela.escopo(), id);
        modelo.addAttribute("pendencias", servico.pendencias(l));
        modelo.addAttribute("presa", l.remessaId());
        return formulario(tela, id, l.campos(), null, modelo);
    }

    @PostMapping("/digitacao")
    public String gravar(@RequestParam(name = "id", required = false) Integer id, @RequestParam Map<String, String> form,
            HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        PortaDoBpa.exigirSetor(tela);
        Map<String, String> f = new HashMap<>(form);
        String mes = f.getOrDefault("competencia", "");
        f.put("competencia", mes.replace("-", ""));
        try {
            int gravada = servico.gravar(tela.acesso(), tela.escopo(), id, f);
            return id == null ? "redirect:/atendimento/bpa/digitacao/nova?de=" + gravada
                    : "redirect:/atendimento/bpa/digitacao?mes=" + mes(repo.porId(tela.escopo(), gravada).orElseThrow());
        } catch (ErroUsuario e) {
            return formulario(tela, id, f, e.getMessage(), modelo);
        }
    }

    private static String mes(Lancamento l) {
        String c = l.campos().get("competencia");
        return c.substring(0, 4) + "-" + c.substring(4);
    }

    @PostMapping("/digitacao/excluir")
    public String excluir(@RequestParam(name = "ids", required = false) List<Integer> ids, @RequestParam("mes") String mes,
            HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        PortaDoBpa.exigirSetor(tela);
        int n = ids == null ? 0 : servico.excluir(tela.acesso(), tela.escopo(), ids);
        return "redirect:/atendimento/bpa/digitacao?mes=" + PortaDoBpa.mes(mes) + "&excluidas=" + n;
    }

    /** Completa o formulário a partir do CPF/CNS do paciente ou do CNS do profissional. */
    @PostMapping("/completar")
    @ResponseBody
    public Map<String, String> completar(@RequestParam(name = "cpf", defaultValue = "") String cpf,
            @RequestParam(name = "cns", defaultValue = "") String cns, @RequestParam(name = "prof_cns", defaultValue = "") String profissional,
            @RequestParam(name = "cnes", defaultValue = "") String unidade, HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.Tela tela = porta.entrarSemPagina(pedido, resposta, true);
        PortaDoBpa.exigirSetor(tela);
        resposta.setHeader("Cache-Control", "no-store");
        return profissional.isEmpty() ? servico.paciente(tela.escopo(), Documentos.soDigitos(cpf), Documentos.soDigitos(cns))
                : servico.profissional(tela.escopo(), Documentos.soDigitos(profissional), Documentos.soDigitos(unidade));
    }

    // ------------------------------------------------------------------ importar

    private String importacao(ContextoWeb.Tela tela, String erro, Model modelo) {
        modelo.addAttribute("erro", erro);
        modelo.addAttribute("cnesEm", cnes.importadaEm().orElse(null));
        modelo.addAttribute("unidades", cnes.unidades().size());
        contexto.preencher(modelo, tela, "bpa");
        return "atendimento/bpa-importar";
    }

    @GetMapping("/importar")
    public String importar(HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        return tela.seguir() ? importacao(tela, null, modelo) : tela.desvio();
    }

    @PostMapping("/importar")
    public String importarRemessa(@RequestParam("arquivo") MultipartFile arquivo,
            @RequestParam(name = "repetidos", required = false) String repetidos, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) throws IOException {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        PortaDoBpa.exigirSetor(tela);
        try {
            if (arquivo.isEmpty()) {
                throw new ErroUsuario("Escolha o arquivo da remessa.");
            }
            modelo.addAttribute("importado", servico.importar(tela.acesso(), tela.escopo(), arquivo.getOriginalFilename(),
                    arquivo.getBytes(), repetidos != null));
            return importacao(tela, null, modelo);
        } catch (ErroUsuario e) {
            return importacao(tela, e.getMessage(), modelo);
        }
    }

    @PostMapping("/importar/cnes")
    public String importarCnes(@RequestParam("arquivos") List<MultipartFile> arquivos, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) throws IOException {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Map<String, byte[]> porNome = new HashMap<>();
        for (MultipartFile a : arquivos) {
            String nome = a.getOriginalFilename() == null ? "" : a.getOriginalFilename().replaceAll(".*[/\\\\]", "").toUpperCase(Locale.ROOT);
            if (nome.endsWith(".DBF")) {
                porNome.put(nome.substring(0, nome.length() - 4), a.getBytes());
            }
        }
        try {
            modelo.addAttribute("base", servico.importarCnes(tela.acesso(), tela.escopo(), porNome));
            return importacao(tela, null, modelo);
        } catch (ErroUsuario e) {
            return importacao(tela, e.getMessage(), modelo);
        }
    }

    // ------------------------------------------------------------------ consultas

    /**
     * Procura numa tabela por código ou nome.
     *
     * @param procedimento se dado, CBO, CID e serviço vêm só os que ele aceita
     */
    private List<Achado> procurar(String tabela, String busca, YearMonth mes, String procedimento, String unidade, int limite) {
        String b = busca.strip();
        if ("unidade".equals(tabela)) {
            return cnes.unidades().stream().map(u -> new Achado(u.cnes(), u.nome()))
                    .filter(a -> contem(a.codigo() + " " + a.nome(), b)).limit(limite).toList();
        }
        if ("profissional".equals(tabela)) {
            return cnes.profissionais(unidade, b, limite).stream()
                    .map(p -> new Achado(p.cns(), p.nome() + " · CBO " + p.cbo() + " · CNES " + p.cnes())).toList();
        }
        if ("equipe".equals(tabela)) {
            return cnes.equipes(unidade).stream().map(e -> new Achado(e.ine(), e.nome() + " · CNES " + e.cnes()))
                    .filter(a -> contem(a.codigo() + " " + a.nome(), b)).limit(limite).toList();
        }
        Map<String, String> lista = DominiosSus.lista(tabela);
        Set<String> so = Set.of();
        if (lista.isEmpty()) {
            TabelaSigtap t = conferencia.tabela(mes).orElse(null);
            if (t == null) {
                return List.of();
            }
            TabelaSigtap.Procedimento p = t.procedimento(Documentos.soDigitos(procedimento)).orElse(null);
            if ("procedimento".equals(tabela)) {
                String digitos = b.matches("[\\d .-]+") ? Documentos.soDigitos(b) : null;
                return t.procedimentos().entrySet().stream().filter(e -> digitos != null ? e.getKey().startsWith(digitos)
                        : contem(e.getValue().nome(), b)).limit(limite).map(e -> new Achado(e.getKey(), e.getValue().nome())).toList();
            }
            lista = t.lista(tabela);
            so = p == null ? Set.of() : switch (tabela) {
                case "cbo" -> p.ocupacoes();
                case "cid" -> p.cids();
                case "classificacao" -> p.servicos();
                default -> Set.of();
            };
        }
        Set<String> aceitos = so;
        String semPonto = b.replace(".", "");
        return lista.entrySet().stream().filter(e -> aceitos.isEmpty() || aceitos.contains(e.getKey()))
                .filter(e -> contem(e.getKey(), semPonto) || contem(e.getValue(), b)).limit(limite)
                .map(e -> new Achado(e.getKey(), e.getValue())).toList();
    }

    /** A busca enquanto se digita. As listas são públicas; quem entrou no Atendimento usa (o cadastro de paciente também). */
    @GetMapping("/buscar")
    @ResponseBody
    public List<Achado> buscar(@RequestParam("tabela") String tabela, @RequestParam(name = "q", defaultValue = "") String q,
            @RequestParam(name = "mes", defaultValue = "") String mes, @RequestParam(name = "procedimento", defaultValue = "") String procedimento,
            @RequestParam(name = "cnes", defaultValue = "") String unidade, HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            throw new ErroHttp(401, "Entre de novo.");
        }
        boolean cadastro = tela.acesso().gereUsuarios() || tela.acesso().coordena();
        if (!TABELAS.containsKey(tabela) && !"cep".equals(tabela) || "profissional".equals(tabela) && !cadastro) {
            throw new ErroHttp(404, "Não existe esta tabela.");
        }
        if ("cep".equals(tabela)) {
            String m = DominiosSus.municipioDoCep(Documentos.soDigitos(q));
            return m.isEmpty() ? List.of() : List.of(new Achado(m, DominiosSus.nome("municipio", m)));
        }
        return procurar(tabela, q, PortaDoBpa.mes(mes.matches(MES) ? mes : null), procedimento, Documentos.soDigitos(unidade), RESULTADOS);
    }

    @GetMapping("/consultas")
    public String consultas(@RequestParam(name = "tabela", defaultValue = "procedimento") String tabela,
            @RequestParam(name = "q", defaultValue = "") String q, @RequestParam(name = "mes", required = false) String mes,
            @RequestParam(name = "codigo", defaultValue = "") String codigo, HttpServletRequest pedido, HttpServletResponse resposta,
            Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, false);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        String qual = TABELAS.containsKey(tabela) ? tabela : "procedimento";
        YearMonth m = PortaDoBpa.mes(mes);
        modelo.addAttribute("tabelas", TABELAS);
        modelo.addAttribute("tabela", qual);
        modelo.addAttribute("q", q.strip());
        modelo.addAttribute("mes", m.toString());
        modelo.addAttribute("fatura", tela.acesso().gereUsuarios());
        TabelaSigtap t = conferencia.tabela(m).orElse(null);
        modelo.addAttribute("sigtap", t == null ? "" : BpaServico.rotulo(t.competencia()));
        modelo.addAttribute("achados", procurar(qual, q, m, "", "", RESULTADOS * 5));
        TabelaSigtap.Procedimento p = t == null ? null : t.procedimento(codigo).orElse(null);
        if (p != null) {
            modelo.addAttribute("p", p);
            modelo.addAttribute("codigo", codigo);
            modelo.addAttribute("valor", br.com.penna.web.atendimento.servicos.RelatorioBpa.reais(p.centavos()));
            modelo.addAttribute("complexidade", DominiosSus.nome("complexidade", p.complexidade()));
            modelo.addAttribute("financiamento", t.lista("financiamento").getOrDefault(p.financiamento(), "não informado"));
            Map<String, List<Achado>> regras = new LinkedHashMap<>();
            regras.put("Instrumentos de registro", nomes(t, "registro", p.registros()));
            regras.put("Regras", nomes(t, "detalhe", p.detalhes()));
            regras.put("Serviço e classificação", nomes(t, "classificacao", p.servicos()));
            regras.put("Ocupações (CBO)", nomes(t, "cbo", p.ocupacoes()));
            regras.put("CID", nomes(t, "cid", p.cids()));
            modelo.addAttribute("regras", regras);
        }
        contexto.preencher(modelo, tela, "bpa");
        return "atendimento/bpa-consultas";
    }

    private static List<Achado> nomes(TabelaSigtap t, String lista, Set<String> codigos) {
        List<Achado> l = new ArrayList<>();
        codigos.forEach(c -> l.add(new Achado(c, t.lista(lista).getOrDefault(c, ""))));
        return l;
    }
}
