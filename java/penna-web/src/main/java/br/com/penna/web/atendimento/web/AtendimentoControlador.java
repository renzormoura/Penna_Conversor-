package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.PerfisRepo.Perfil;
import br.com.penna.web.atendimento.dados.SetoresRepo;
import br.com.penna.web.atendimento.dados.SetoresRepo.Setor;
import br.com.penna.web.atendimento.servicos.AgendaServico;
import br.com.penna.web.atendimento.servicos.DashboardServico;
import br.com.penna.web.atendimento.servicos.InicioServico;
import br.com.penna.web.ponte.PonteDaSessao;
import br.com.penna.web.web.Sessoes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * As telas do Atendimento, em {@code /atendimento}. Usa a MESMA sessão do resto do Penna (cookie {@code penna_sessao}):
 * quem entrou no Penna já está dentro, e quem entra aqui também entra no Penna.
 *
 * <p>Toda escrita (POST) só passa de uma origem igual à do servidor ou com o cabeçalho {@code x-penna: 1}, como a API.
 */
@Controller
@RequestMapping("/atendimento")
public class AtendimentoControlador {

    private final ContextoWeb contexto;
    private final SetoresRepo setores;

    private final InicioServico inicio;
    private final AgendaServico agenda;
    private final DashboardServico dashboard;

    public AtendimentoControlador(ContextoWeb contexto, SetoresRepo setores, InicioServico inicio, AgendaServico agenda,
            DashboardServico dashboard) {
        this.contexto = contexto;
        this.setores = setores;
        this.inicio = inicio;
        this.agenda = agenda;
        this.dashboard = dashboard;
    }

    private static LocalDate data(String valor) {
        try {
            return valor == null || valor.isBlank() ? null : LocalDate.parse(valor.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    @GetMapping({"", "/"})
    public String inicio(@RequestParam(name = "data", required = false) String dia,
            @RequestParam(name = "mes", required = false) String mes, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        LocalDateTime agora = LocalDateTime.now();
        dashboard.registrarRetratoHoje(agora.toLocalDate());
        LocalDate mesPedido = data(mes);
        InicioServico.Inicio i = inicio.montar(tela.escopo(), agenda.visibilidade(tela.acesso()), data(dia),
                mesPedido == null ? null : YearMonth.from(mesPedido), agora);
        modelo.addAttribute("i", i);
        modelo.addAttribute("origem", "/atendimento/?data=" + i.dia() + "&mes=" + i.mes());
        contexto.preencher(modelo, tela, "inicio");
        return "atendimento/inicio";
    }

    @GetMapping("/entrar")
    public String formularioDeEntrada(HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        PonteDaSessao ponte = contexto.sessao(pedido, resposta).sessao().ponte();
        if (ponte.entrou()) {
            return "redirect:/atendimento";
        }
        modelo.addAttribute("erro", null);
        return "atendimento/entrar";
    }

    @PostMapping("/entrar")
    public String entrar(@RequestParam("login") String login, @RequestParam("senha") String senha,
            HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.exigirOrigemPropria(pedido);
        Sessoes.Obtida obtida = contexto.sessao(pedido, resposta);
        Map<String, Object> resultado = obtida.sessao().ponte().chamar("entrar", List.of(login, senha));
        if (!Boolean.TRUE.equals(resultado.get("ok"))) {
            modelo.addAttribute("erro", String.valueOf(resultado.get("erro")));
            return "atendimento/entrar";
        }
        String novo = contexto.sessoes().trocarCodigo(obtida.codigo());
        resposta.addHeader(HttpHeaders.SET_COOKIE, contexto.cookie(ContextoWeb.COOKIE_DA_SESSAO, novo).toString());
        // o faturamento trabalha no Penna e vai direto para lá
        boolean faturamento = contexto.acessoDe(contexto.sessoes().obter(novo).sessao().ponte())
                .map(a -> a.perfil() == Perfil.FATURAMENTO).orElse(true);
        return faturamento ? "redirect:/?penna" : "redirect:/atendimento";
    }

    /** O administrador escolhe o setor que está vendo (ou todos). Os demais perfis nunca saem do próprio setor. */
    @PostMapping("/setor")
    public String trocarSetor(@RequestParam("setor") String setor, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio().startsWith("redirect:") ? tela.desvio() : "redirect:/atendimento";
        }
        if (tela.acesso().veTudo()) {
            String valor;
            try {
                valor = setores.porId(Integer.parseInt(setor)).filter(Setor::ativo).map(s -> String.valueOf(s.id()))
                        .orElse(ContextoWeb.TODOS);
            } catch (NumberFormatException e) {
                valor = ContextoWeb.TODOS;
            }
            resposta.addHeader(HttpHeaders.SET_COOKIE, contexto.cookie(ContextoWeb.COOKIE_DO_SETOR, valor).toString());
        }
        return "redirect:/atendimento";
    }
}
