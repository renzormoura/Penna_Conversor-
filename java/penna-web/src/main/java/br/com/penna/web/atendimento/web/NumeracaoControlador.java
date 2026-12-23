package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.SetoresRepo;
import br.com.penna.web.atendimento.dados.SetoresRepo.Setor;
import br.com.penna.web.servicos.ErroEstoque;
import br.com.penna.web.servicos.Estoque;
import br.com.penna.web.servicos.Usuarios;
import br.com.penna.nucleo.numeracao.Tipos;
import br.com.penna.web.web.ErroHttp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.YearMonth;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * A aba "Numeração APAC": o faturamento escreve os números (um por linha) e escolhe o setor que vai usá-los. Quem só
 * consulta (master) vê o quadro.
 */
@Controller
@RequestMapping("/atendimento/numeracao")
public class NumeracaoControlador {

    private final ContextoWeb contexto;
    private final SetoresRepo setores;
    private final Estoque estoque;
    private final Usuarios usuarios;

    public NumeracaoControlador(ContextoWeb contexto, SetoresRepo setores, Estoque estoque, Usuarios usuarios) {
        this.contexto = contexto;
        this.setores = setores;
        this.estoque = estoque;
        this.usuarios = usuarios;
    }

    private ContextoWeb.Tela entrar(HttpServletRequest pedido, HttpServletResponse resposta, boolean gravando) {
        if (gravando) {
            ContextoWeb.exigirOrigemPropria(pedido);
        }
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (tela.seguir() && !(gravando ? tela.acesso().gereUsuarios() : tela.acesso().veTudo())) {
            throw new ErroHttp(403, "Só o faturamento entrega a numeração de APAC.");
        }
        return tela;
    }

    private String pagina(ContextoWeb.Tela tela, Model modelo, String aviso, String erro, String setor, String mes,
            String numeros) {
        modelo.addAttribute("setoresAtivos", setores.listar().stream().filter(Setor::ativo).toList());
        modelo.addAttribute("quadro", estoque.quadro().stream().map(q -> new Linha(q.setor().isEmpty() ? "Qualquer setor"
                : q.setor(), q.competencia().substring(4) + "/" + q.competencia().substring(0, 4),
                Tipos.rotulo(q.tipo()), q.livres(), q.reservados(), q.enviados())).toList());
        modelo.addAttribute("aviso", aviso);
        modelo.addAttribute("erro", erro);
        modelo.addAttribute("setorEscolhido", setor);
        modelo.addAttribute("mes", mes);
        modelo.addAttribute("numeros", numeros);
        contexto.preencher(modelo, tela, "numeracao");
        return "atendimento/numeracao";
    }

    /** Uma linha do quadro, já com os rótulos. */
    public record Linha(String setor, String mes, String tipo, long livres, long reservados, long enviados) {
    }

    @GetMapping
    public String tela(HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta, false);
        return tela.seguir() ? pagina(tela, modelo, null, null, "", YearMonth.now().toString(), "") : tela.desvio();
    }

    @PostMapping
    public String entregar(@RequestParam("setor") String setor, @RequestParam("mes") String mes,
            @RequestParam("numeros") String numeros, HttpServletRequest pedido, HttpServletResponse resposta,
            Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Setor escolhido = setores.listar().stream().filter(s -> s.ativo() && String.valueOf(s.id()).equals(setor))
                .findFirst().orElse(null);
        if (escolhido == null) {
            return pagina(tela, modelo, null, "Escolha o setor.", setor, mes, numeros);
        }
        try {
            Estoque.Entrega e = estoque.entregar(usuarios.loginDe(tela.acesso().usuarioId()), escolhido.nome(),
                    mes.replace("-", ""), numeros);
            String aviso = e.novos() + " número(s) entregue(s) a " + escolhido.nome() + "."
                    + (e.jaExistiam() > 0 ? " " + e.jaExistiam() + " já existia(m) e foi(ram) ignorado(s)." : "");
            return pagina(tela, modelo, aviso, null, "", mes, "");
        } catch (ErroEstoque erro) {
            return pagina(tela, modelo, null, erro.getMessage(), setor, mes, numeros);
        }
    }
}
