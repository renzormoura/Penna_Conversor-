package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.SetoresRepo;
import br.com.penna.web.atendimento.dados.SetoresRepo.Setor;
import br.com.penna.web.atendimento.servicos.Acesso;
import br.com.penna.web.atendimento.servicos.Acessos;
import br.com.penna.web.ponte.PonteDaSessao;
import br.com.penna.web.servicos.Usuario;
import br.com.penna.web.web.ConfiguracaoWeb;
import br.com.penna.web.web.ErroHttp;
import br.com.penna.web.web.Sessoes;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

/**
 * O que toda tela do Atendimento precisa saber do pedido: quem é a pessoa (sessão do Penna), o que ela pode (perfil) e o
 * escopo de setor da operação. Só aqui o escopo nasce; as telas o passam adiante, sempre de forma explícita.
 */
@Component
public class ContextoWeb {

    static final String COOKIE_DO_SETOR = "atd_setor";
    static final String TODOS = "todos";
    private static final Formatos FORMATOS = new Formatos();
    static final String COOKIE_DA_SESSAO = "penna_sessao";

    /**
     * A situação do pedido. Se {@code desvio} não é nulo, a tela deve devolvê-lo (entrar de novo ou "sem acesso");
     * senão {@code acesso}, {@code escopo} e {@code setor} valem.
     */
    public record Tela(Acesso acesso, Escopo escopo, Optional<Setor> setor, String desvio) {

        public boolean seguir() {
            return desvio == null;
        }
    }

    private final Sessoes sessoes;
    private final Acessos acessos;
    private final SetoresRepo setores;
    private final ConfiguracaoWeb configuracao;

    public ContextoWeb(Sessoes sessoes, Acessos acessos, SetoresRepo setores, ConfiguracaoWeb configuracao) {
        this.sessoes = sessoes;
        this.acessos = acessos;
        this.setores = setores;
        this.configuracao = configuracao;
    }

    static String cookieDe(HttpServletRequest pedido, String nome) {
        String valor = null;
        Cookie[] cookies = pedido.getCookies();
        if (cookies != null) {
            for (Cookie c : cookies) {
                if (nome.equals(c.getName())) {
                    valor = c.getValue();
                }
            }
        }
        return valor;
    }

    ResponseCookie cookie(String nome, String valor) {
        return ResponseCookie.from(nome, valor).httpOnly(true).sameSite("Strict").secure(configuracao.cookieSeguro())
                .path("/").build();
    }

    /** A sessão do pedido (criando uma, se for o caso, e mandando o cookie). */
    Sessoes.Obtida sessao(HttpServletRequest pedido, HttpServletResponse resposta) {
        String codigo = cookieDe(pedido, COOKIE_DA_SESSAO);
        Sessoes.Obtida obtida = sessoes.obter(codigo);
        if (!obtida.codigo().equals(codigo)) {
            resposta.addHeader(HttpHeaders.SET_COOKIE, cookie(COOKIE_DA_SESSAO, obtida.codigo()).toString());
        }
        return obtida;
    }

    Sessoes sessoes() {
        return sessoes;
    }

    Optional<Acesso> acessoDe(PonteDaSessao ponte) {
        Optional<Usuario> usuario = ponte.usuarioLogado();
        return usuario.isEmpty() ? Optional.empty() : acessos.de(usuario.get());
    }

    /** O setor que o administrador escolheu (cookie), se ainda existir e estiver ativo. */
    Optional<Setor> setorEscolhido(HttpServletRequest pedido) {
        String valor = cookieDe(pedido, COOKIE_DO_SETOR);
        if (valor == null || TODOS.equals(valor)) {
            return Optional.empty();
        }
        try {
            return setores.porId(Integer.parseInt(valor)).filter(Setor::ativo);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** Quem é, o que pode e em que setor trabalha neste pedido. */
    public Tela tela(HttpServletRequest pedido, HttpServletResponse resposta) {
        PonteDaSessao ponte = sessao(pedido, resposta).sessao().ponte();
        if (!ponte.entrou()) {
            return new Tela(null, null, Optional.empty(), "redirect:/atendimento/entrar");
        }
        Optional<Acesso> acesso = acessoDe(ponte);
        if (acesso.isEmpty()) {
            resposta.setStatus(HttpServletResponse.SC_FORBIDDEN);
            return new Tela(null, null, Optional.empty(), "atendimento/sem-acesso");
        }
        if (acesso.get().deveTrocarSenha() && !pedido.getRequestURI().startsWith("/atendimento/senha")
                && !pedido.getRequestURI().startsWith("/atendimento/estatico")) {
            return new Tela(null, null, Optional.empty(), "redirect:/atendimento/senha");
        }
        Optional<Setor> setor;
        if (acesso.get().veTudo()) {
            setor = setorEscolhido(pedido);
        } else {
            setor = acesso.get().setorId() == null ? Optional.empty() : setores.porId(acesso.get().setorId());
        }
        Escopo escopo = acesso.get().escopo(acesso.get().veTudo() ? setor.map(Setor::id).orElse(null) : null);
        return new Tela(acesso.get(), escopo, setor, null);
    }

    /** Põe no modelo o que o layout usa (marca, menu, seletor de setor, quem entrou). */
    void preencher(Model modelo, Tela tela, String atual) {
        Acesso acesso = tela.acesso();
        if (acesso.veTudo()) {
            modelo.addAttribute("setores", setores.listar().stream().filter(Setor::ativo).toList());
        }
        modelo.addAttribute("acesso", acesso);
        // o Penna (fichas APAC) é do faturamento e do CEOF
        modelo.addAttribute("temPenna", acesso.veTudo() || tela.setor().map(s -> "ceof".equals(s.slug())).orElse(false));
        modelo.addAttribute("setorAtual", tela.setor().orElse(null));
        modelo.addAttribute("marca", tela.setor().map(s -> "Penna " + s.nome()).orElse("Penna"));
        modelo.addAttribute("menu", Menu.para(acesso, tela.setor()));
        modelo.addAttribute("itemAtual", atual);
        modelo.addAttribute("iniciais", iniciais(acesso.nome()));
        modelo.addAttribute("fmt", FORMATOS);
    }

    private static String autoridade(String origem) {
        try {
            return URI.create(origem).getAuthority();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static String iniciais(String nome) {
        String[] partes = nome.strip().split("\\s+");
        if (partes.length == 0 || partes[0].isEmpty()) {
            return "?";
        }
        String primeira = partes[0].substring(0, 1);
        return (partes.length == 1 ? primeira : primeira + partes[partes.length - 1].substring(0, 1)).toUpperCase();
    }

    /**
     * Escritas só da própria página: o navegador diz que o pedido é do mesmo site ({@code Sec-Fetch-Site}), ou a origem é a
     * do servidor, ou vem o cabeçalho que só a página manda. (Com {@code Referrer-Policy: no-referrer} o navegador manda
     * {@code Origin: null} nos formulários; por isso a origem sozinha não basta.) O cookie também é {@code SameSite=Strict}.
     */
    static void exigirOrigemPropria(HttpServletRequest pedido) {
        if ("1".equals(pedido.getHeader("x-penna")) || "same-origin".equals(pedido.getHeader("Sec-Fetch-Site"))) {
            return;
        }
        String origem = pedido.getHeader("Origin");
        String host = pedido.getHeader("Host");
        if (origem != null && host != null && !"null".equals(origem) && host.equals(autoridade(origem))) {
            return;
        }
        throw new ErroHttp(403, "Chamada recusada.");
    }
}
