package br.com.penna.web.atendimento.web;

import br.com.penna.web.AmbienteDoServidor;
import br.com.penna.web.atendimento.dados.BpaRepo;
import br.com.penna.web.atendimento.dados.RecebidosRepo;
import br.com.penna.web.atendimento.servicos.BpaServico;
import br.com.penna.web.atendimento.servicos.BpaServico.Conferencia;
import br.com.penna.web.atendimento.servicos.RelatorioBpa;
import br.com.penna.web.servicos.ErroUsuario;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.YearMonth;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * A aba "BPA": o faturamento confere o mês do setor, gera o arquivo para o SIA e informa os códigos. A coordenação vê
 * a conferência do setor dela, para completar o que falta. O CEOF é APAC e não passa por aqui.
 */
@Controller
@RequestMapping("/atendimento/bpa")
public class BpaControlador {

    /** Mais que isto a tela não lista (o relatório lista tudo). */
    private static final int LINHAS_NA_TELA = 500;

    private final ContextoWeb contexto;
    private final PortaDoBpa porta;
    private final BpaServico servico;
    private final BpaRepo repo;
    private final AmbienteDoServidor ambiente;

    public BpaControlador(ContextoWeb contexto, BpaServico servico, BpaRepo repo, AmbienteDoServidor ambiente) {
        this.contexto = contexto;
        this.porta = new PortaDoBpa(contexto);
        this.servico = servico;
        this.repo = repo;
        this.ambiente = ambiente;
    }

    private String pagina(ContextoWeb.Tela tela, YearMonth mes, String erro, HttpServletRequest pedido, Model modelo) {
        modelo.addAttribute("usaBpa", PortaDoBpa.usaBpa(tela));
        modelo.addAttribute("mes", mes.toString());
        modelo.addAttribute("fatura", tela.acesso().gereUsuarios());
        modelo.addAttribute("erro", erro);
        modelo.addAttribute("gerada", pedido.getParameter("gerada"));
        modelo.addAttribute("corte", RecebidosRepo.DATA_DE_CORTE);
        modelo.addAttribute("antesDoCorte", mes.atEndOfMonth().isBefore(RecebidosRepo.DATA_DE_CORTE));
        if (PortaDoBpa.usaBpa(tela)) {
            Conferencia c = servico.conferir(tela.escopo(), mes);
            modelo.addAttribute("c", c);
            modelo.addAttribute("pendentes", c.pendentes().stream().limit(LINHAS_NA_TELA).toList());
            modelo.addAttribute("prontos", c.prontos().stream().limit(LINHAS_NA_TELA).toList());
            modelo.addAttribute("remessas", repo.remessas(tela.escopo(), mes.format(PortaDoBpa.AAAAMM)));
        }
        contexto.preencher(modelo, tela, "bpa");
        return "atendimento/bpa";
    }

    @GetMapping
    public String conferencia(@RequestParam(name = "mes", required = false) String mes, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, false);
        return tela.seguir() ? pagina(tela, PortaDoBpa.mes(mes), null, pedido, modelo) : tela.desvio();
    }

    @PostMapping("/gerar")
    public String gerar(@RequestParam("mes") String mes, @RequestParam(name = "apresentacao", defaultValue = "") String apresentacao,
            @RequestParam(name = "parte", defaultValue = "") String parte, HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        PortaDoBpa.exigirSetor(tela);
        YearMonth m = PortaDoBpa.mes(mes);
        try {
            int id = servico.gerar(tela.acesso(), tela.escopo(), m, apresentacao.isBlank() ? m : PortaDoBpa.mes(apresentacao),
                    parte);
            return "redirect:/atendimento/bpa?mes=" + m + "&gerada=" + id;
        } catch (ErroUsuario e) {
            return pagina(tela, m, e.getMessage(), pedido, modelo);
        }
    }

    @GetMapping("/remessas/{id}/arquivo")
    public ResponseEntity<byte[]> arquivo(@PathVariable("id") int id, HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.Tela tela = porta.entrarSemPagina(pedido, resposta, true);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"BPA-" + id + ".TXT\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(servico.arquivo(tela.escopo(), id));
    }

    @PostMapping("/remessas/{id}/desfazer")
    public String desfazer(@PathVariable("id") int id, @RequestParam("mes") String mes, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        servico.desfazer(tela.acesso(), tela.escopo(), id);
        return "redirect:/atendimento/bpa?mes=" + PortaDoBpa.mes(mes);
    }

    private String aberta(ContextoWeb.Tela tela, int id, String erro, Model modelo) {
        BpaServico.RemessaAberta r = servico.abrir(tela.escopo(), id);
        modelo.addAttribute("r", r);
        modelo.addAttribute("linhas", r.linhas().stream().limit(LINHAS_NA_TELA).toList());
        modelo.addAttribute("erro", erro);
        contexto.preencher(modelo, tela, "bpa");
        return "atendimento/bpa-remessa";
    }

    /** As linhas de um arquivo, para marcar o que o SIA recusou. */
    @GetMapping("/remessas/{id}")
    public String remessa(@PathVariable("id") int id, HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        return tela.seguir() ? aberta(tela, id, null, modelo) : tela.desvio();
    }

    @PostMapping("/remessas/{id}/recusar")
    public String recusar(@PathVariable("id") int id, @RequestParam("folha") int folha, @RequestParam("sequencia") int sequencia,
            @RequestParam(name = "motivo", defaultValue = "") String motivo, HttpServletRequest pedido, HttpServletResponse resposta,
            Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        try {
            servico.recusar(tela.acesso(), tela.escopo(), id, folha, sequencia, motivo);
        } catch (ErroUsuario e) {
            return aberta(tela, id, e.getMessage(), modelo);
        }
        return "redirect:/atendimento/bpa/remessas/" + id;
    }

    /** O recibo de entrega do arquivo, para imprimir e assinar. */
    @GetMapping("/remessas/{id}/termo")
    public String termo(@PathVariable("id") int id, HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        modelo.addAttribute("r", servico.abrir(tela.escopo(), id));
        modelo.addAttribute("orgao", repo.orgao(tela.escopo()));
        return "atendimento/bpa-termo";
    }

    /** "Já corrigi": o que o SIA recusou volta a poder ir no arquivo. */
    @PostMapping("/corrigido")
    public String corrigido(@RequestParam(name = "atendimento", required = false) Integer atendimento,
            @RequestParam(name = "lancamento", required = false) Integer lancamento, @RequestParam("mes") String mes,
            HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        servico.corrigido(tela.escopo(), atendimento, lancamento);
        return "redirect:/atendimento/bpa?mes=" + PortaDoBpa.mes(mes);
    }

    // ------------------------------------------------------------------ relatórios

    private static RelatorioBpa.Filtro filtro(String valor) {
        try {
            return RelatorioBpa.Filtro.valueOf(valor);
        } catch (IllegalArgumentException e) {
            return RelatorioBpa.Filtro.TUDO;
        }
    }

    @GetMapping("/relatorio")
    public String relatorio(@RequestParam(name = "mes", required = false) String mes,
            @RequestParam(name = "tipo", defaultValue = "") String tipo, @RequestParam(name = "cnes", defaultValue = "") String cnes,
            @RequestParam(name = "filtro", defaultValue = "TUDO") String filtro,
            @RequestParam(name = "valores", required = false) String valores, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, false);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        PortaDoBpa.exigirSetor(tela);
        java.time.YearMonth m = PortaDoBpa.mes(mes);
        modelo.addAttribute("rel", RelatorioBpa.montar(servico, tela.escopo(), m, tipo, cnes.strip(), filtro(filtro)));
        modelo.addAttribute("mes", m.toString());
        modelo.addAttribute("competencia", BpaServico.rotulo(m.format(PortaDoBpa.AAAAMM)));
        modelo.addAttribute("tipo", tipo);
        modelo.addAttribute("cnes", cnes.strip());
        modelo.addAttribute("filtro", filtro(filtro).name());
        modelo.addAttribute("valores", valores != null);
        modelo.addAttribute("setor", tela.setor().orElseThrow().nome());
        modelo.addAttribute("emitido", java.time.LocalDateTime.now());
        return "atendimento/bpa-relatorio";
    }

    @GetMapping("/relatorio/csv")
    public ResponseEntity<byte[]> relatorioCsv(@RequestParam(name = "mes", required = false) String mes,
            @RequestParam(name = "tipo", defaultValue = "") String tipo, @RequestParam(name = "cnes", defaultValue = "") String cnes,
            @RequestParam(name = "filtro", defaultValue = "TUDO") String filtro, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.Tela tela = porta.entrarSemPagina(pedido, resposta, false);
        PortaDoBpa.exigirSetor(tela);
        java.time.YearMonth m = PortaDoBpa.mes(mes);
        StringBuilder csv = new StringBuilder("\uFEFFTipo;CNES;Data;Paciente;CPF;CNS;Idade;Profissional;CNS do profissional;CBO;"
                + "Procedimento;Nome do procedimento;CID;Quantidade;Valor previsto;Situação\r\n");
        for (RelatorioBpa.Linha l : RelatorioBpa.montar(servico, tela.escopo(), m, tipo, cnes.strip(), filtro(filtro)).linhas()) {
            String situacao = l.p().remessaId() != null ? "Arquivo " + l.p().remessaId()
                    : l.erros().isEmpty() ? "Pronto" : String.join(" / ", l.erros());
            csv.append(java.util.stream.Stream.of(l.p().individual() ? "Individualizado" : "Consolidado", l.p().c("cnes"),
                    l.p().c("dia"), l.p().c("nome"), l.p().c("cpf"), l.p().c("cns"), l.p().c("idade"), l.p().c("prof_nome"),
                    l.p().c("prof_cns"), l.p().c("cbo"), l.p().c("procedimento"), l.procedimento(), l.p().c("cid"),
                    l.p().c("quantidade"), RelatorioBpa.reais(l.centavos()), situacao).map(RecebidosControlador::celula)
                    .collect(java.util.stream.Collectors.joining(";"))).append("\r\n");
        }
        return ResponseEntity.ok().contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"producao-bpa-" + m + ".csv\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** Baixa do DATASUS a tabela do SUS do mês. */
    @PostMapping("/tabela")
    public String tabela(@RequestParam("mes") String mes, HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        YearMonth m = PortaDoBpa.mes(mes);
        if (ambiente.baixarSigtap(m.format(PortaDoBpa.AAAAMM)).isEmpty()) {
            return pagina(tela, m, "Não consegui baixar a tabela do SUS de " + BpaServico.rotulo(m.format(PortaDoBpa.AAAAMM))
                    + ": o DATASUS pode não ter publicado ainda, ou o servidor está sem internet.", pedido, modelo);
        }
        return "redirect:/atendimento/bpa?mes=" + m;
    }

    // ------------------------------------------------------------------ códigos

    private String codigos(ContextoWeb.Tela tela, String erro, boolean salvo, Map<String, String> digitado, Model modelo) {
        modelo.addAttribute("usaBpa", PortaDoBpa.usaBpa(tela));
        modelo.addAttribute("erro", erro);
        modelo.addAttribute("salvo", salvo);
        modelo.addAttribute("digitado", digitado);
        if (PortaDoBpa.usaBpa(tela)) {
            modelo.addAttribute("cnes", repo.cnes(tela.escopo()));
            modelo.addAttribute("orgao", repo.orgao(tela.escopo()));
            modelo.addAttribute("tratamentos", repo.tratamentos(tela.escopo()));
            modelo.addAttribute("indicacoes", repo.indicacoes(tela.escopo()));
        }
        contexto.preencher(modelo, tela, "bpa");
        return "atendimento/bpa-codigos";
    }

    @GetMapping("/codigos")
    public String codigos(HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        return tela.seguir() ? codigos(tela, null, pedido.getParameter("salvo") != null, Map.of(), modelo) : tela.desvio();
    }

    @PostMapping("/codigos")
    public String salvarCodigos(@RequestParam Map<String, String> form, HttpServletRequest pedido, HttpServletResponse resposta,
            Model modelo) {
        ContextoWeb.Tela tela = porta.entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        PortaDoBpa.exigirSetor(tela);
        try {
            servico.configurar(tela.acesso(), tela.escopo(), form);
        } catch (ErroUsuario e) {
            return codigos(tela, e.getMessage(), false, form, modelo);
        }
        return "redirect:/atendimento/bpa/codigos?salvo";
    }
}
