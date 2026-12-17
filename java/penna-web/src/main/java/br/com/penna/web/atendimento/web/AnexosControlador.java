package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.servicos.AnexosServico;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.file.Files;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

/** A foto ou o PDF do encaminhamento: enviar, trocar e abrir (só para quem é do setor). */
@Controller
@RequestMapping("/atendimento/encaminhamentos")
public class AnexosControlador {

    private final ContextoWeb contexto;
    private final AnexosServico servico;

    public AnexosControlador(ContextoWeb contexto, AnexosServico servico) {
        this.contexto = contexto;
        this.servico = servico;
    }

    @PostMapping("/{id}/arquivo")
    public String enviar(@PathVariable int id, @RequestParam("arquivo") MultipartFile arquivo, HttpServletRequest pedido,
            HttpServletResponse resposta) throws IOException {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        AnexosServico.Resultado r = servico.guardar(tela.acesso(), tela.escopo(), id, arquivo.getBytes());
        return "redirect:/atendimento/pacientes/" + r.pacienteId()
                + (r.erro() == null ? "?aviso=anexado" : "?erro=anexo-" + r.erro());
    }

    @GetMapping("/{id}/arquivo")
    public ResponseEntity<byte[]> abrir(@PathVariable int id, HttpServletRequest pedido, HttpServletResponse resposta)
            throws IOException {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return ResponseEntity.status(302).header(HttpHeaders.LOCATION, "/atendimento/entrar").build();
        }
        AnexosServico.Arquivo a = servico.abrir(tela.escopo(), id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(a.tipo()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"encaminhamento\"")
                .header("X-Content-Type-Options", "nosniff").header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(Files.readAllBytes(a.caminho()));
    }
}
