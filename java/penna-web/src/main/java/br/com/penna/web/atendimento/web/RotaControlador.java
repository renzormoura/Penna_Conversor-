package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.RotaRepo;
import br.com.penna.web.atendimento.dados.RotaRepo.Dados;
import br.com.penna.web.atendimento.servicos.RotaServico;
import br.com.penna.web.servicos.Usuarios;
import br.com.penna.web.web.ErroHttp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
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
 * A aba "Rota" do Centro Integrado: quem é buscado e levado, em que dia, em que veículo e a que horas. Edita quem
 * trabalha no setor (e o administrador que escolheu o Centro Integrado); o faturamento e o master só olham. Baixa em
 * PDF ou CSV (Excel) e imprime.
 */
@Controller
@RequestMapping("/atendimento/rota")
public class RotaControlador {

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final ContextoWeb contexto;
    private final RotaRepo repo;
    private final RotaServico servico;
    private final Usuarios usuarios;

    public RotaControlador(ContextoWeb contexto, RotaRepo repo, RotaServico servico, Usuarios usuarios) {
        this.contexto = contexto;
        this.repo = repo;
        this.servico = servico;
        this.usuarios = usuarios;
    }

    /** Só o Centro Integrado tem rota; quem vê tudo precisa ter escolhido o setor. */
    private ContextoWeb.Tela entrar(HttpServletRequest pedido, HttpServletResponse resposta, boolean gravando) {
        if (gravando) {
            ContextoWeb.exigirOrigemPropria(pedido);
        }
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (tela.seguir() && !tela.setor().map(s -> "ci".equals(s.slug())).orElse(false)) {
            throw new ErroHttp(403, "A rota é do Centro Integrado. Quem vê todos os setores escolhe o Centro Integrado "
                    + "no seletor de setor.");
        }
        return tela;
    }

    private static int dia(String texto) {
        try {
            int d = Integer.parseInt(texto == null ? "0" : texto.strip());
            return d >= 0 && d <= 7 ? d : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String pagina(ContextoWeb.Tela tela, Model modelo, String aviso, String erro, RotaRepo.Parada editando,
            Dados digitado, String dia) {
        modelo.addAttribute("dias", servico.dias(tela.escopo(), 0));
        modelo.addAttribute("acoes", RotaServico.ACOES);
        modelo.addAttribute("nomesDosDias", RotaServico.DIAS);
        modelo.addAttribute("veiculos", repo.veiculos(tela.escopo()));
        modelo.addAttribute("podeEditar", !tela.acesso().somenteLeitura());
        modelo.addAttribute("editando", editando);
        modelo.addAttribute("digitado", digitado);
        modelo.addAttribute("diaEscolhido", dia);
        modelo.addAttribute("aviso", aviso);
        modelo.addAttribute("erro", erro);
        contexto.preencher(modelo, tela, "rota");
        return "atendimento/rota";
    }

    @GetMapping
    public String tela(@RequestParam(name = "editar", required = false) Integer editar, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta, false);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        RotaRepo.Parada p = editar == null ? null : repo.obter(tela.escopo(), editar).orElse(null);
        Dados d = p == null ? null : new Dados(p.dia(), p.saida(), p.veiculo(), p.passageiros(), p.horario(), p.local(),
                p.acao(), p.observacao());
        return pagina(tela, modelo, null, null, p, d, p == null ? "" : String.valueOf(p.dia()));
    }

    private String gravar(Integer id, String dia, String saida, String veiculo, String passageiros, String horario,
            String local, String acao, String observacao, HttpServletRequest pedido, HttpServletResponse resposta,
            Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        try {
            Dados d = RotaServico.dados(dia, saida, veiculo, passageiros, horario, local, acao, observacao);
            if (id == null) {
                repo.criar(tela.escopo(), tela.acesso().usuarioId(), d);
            } else {
                repo.atualizar(tela.escopo(), tela.acesso().usuarioId(), id, d);
            }
            return "redirect:/atendimento/rota?salvo=1";
        } catch (IllegalArgumentException e) {
            Dados digitado = new Dados(dia == null || dia.isBlank() ? 1 : dia(dia), null, veiculo == null ? "" : veiculo,
                    passageiros == null ? "" : passageiros, horario == null ? "" : horario, local == null ? "" : local,
                    acao == null ? "BUSCAR_LEVAR" : acao, observacao == null ? "" : observacao);
            return pagina(tela, modelo, null, e.getMessage(), id == null ? null : repo.obter(tela.escopo(), id).orElse(null),
                    digitado, dia);
        }
    }

    @PostMapping
    public String criar(@RequestParam("dia") String dia, @RequestParam(name = "saida", defaultValue = "") String saida,
            @RequestParam(name = "veiculo", defaultValue = "") String veiculo, @RequestParam("passageiros") String passageiros,
            @RequestParam(name = "horario", defaultValue = "") String horario,
            @RequestParam(name = "local", defaultValue = "") String local, @RequestParam("acao") String acao,
            @RequestParam(name = "observacao", defaultValue = "") String observacao, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        return gravar(null, dia, saida, veiculo, passageiros, horario, local, acao, observacao, pedido, resposta, modelo);
    }

    @PostMapping("/{id}")
    public String atualizar(@PathVariable("id") int id, @RequestParam("dia") String dia,
            @RequestParam(name = "saida", defaultValue = "") String saida,
            @RequestParam(name = "veiculo", defaultValue = "") String veiculo, @RequestParam("passageiros") String passageiros,
            @RequestParam(name = "horario", defaultValue = "") String horario,
            @RequestParam(name = "local", defaultValue = "") String local, @RequestParam("acao") String acao,
            @RequestParam(name = "observacao", defaultValue = "") String observacao, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        return gravar(id, dia, saida, veiculo, passageiros, horario, local, acao, observacao, pedido, resposta, modelo);
    }

    @PostMapping("/{id}/suspensa")
    public String suspensa(@PathVariable("id") int id, @RequestParam("suspensa") boolean suspensa,
            HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.Tela tela = entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        repo.definirSuspensa(tela.escopo(), tela.acesso().usuarioId(), id, suspensa);
        return "redirect:/atendimento/rota";
    }

    @PostMapping("/{id}/excluir")
    public String excluir(@PathVariable("id") int id, HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.Tela tela = entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        repo.excluir(tela.escopo(), id);
        return "redirect:/atendimento/rota";
    }

    /** A rota pronta para a impressora (um dia ou a semana toda). */
    @GetMapping("/imprimir")
    public String imprimir(@RequestParam(name = "dia", defaultValue = "0") String dia, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta, false);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        modelo.addAttribute("dias", servico.dias(tela.escopo(), dia(dia)));
        modelo.addAttribute("acoes", RotaServico.ACOES);
        modelo.addAttribute("setor", tela.setor().get().nome());
        modelo.addAttribute("hoje", LocalDate.now().format(DATA));
        return "atendimento/rota-imprimir";
    }

    @GetMapping("/pdf")
    public ResponseEntity<byte[]> pdf(@RequestParam(name = "dia", defaultValue = "0") String dia, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.Tela tela = entrar(pedido, resposta, false);
        if (!tela.seguir()) {
            throw new ErroHttp(401, "Entre de novo.");
        }
        String autor = tela.acesso().administrador() ? "Penna" : tela.acesso().nome();
        byte[] bytes = servico.pdf(tela.escopo(), dia(dia), "Penna " + tela.setor().get().nome(),
                tela.setor().get().nome(), autor);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"rota.pdf\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(bytes);
    }

    @GetMapping("/csv")
    public ResponseEntity<byte[]> csv(@RequestParam(name = "dia", defaultValue = "0") String dia, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.Tela tela = entrar(pedido, resposta, false);
        if (!tela.seguir()) {
            throw new ErroHttp(401, "Entre de novo.");
        }
        return ResponseEntity.ok().contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"rota.csv\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(servico.csv(tela.escopo(), dia(dia)));
    }
}
