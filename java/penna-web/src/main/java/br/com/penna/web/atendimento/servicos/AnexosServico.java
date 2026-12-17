package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.EncaminhamentosRepo;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo.Anexo;
import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.EventosRepo;
import br.com.penna.web.atendimento.dados.NaoEncontrado;
import br.com.penna.web.dados.Escrita;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.UUID;

/**
 * Foto ou PDF do encaminhamento. O arquivo fica numa pasta do servidor (fora de qualquer endereço público), com nome
 * sorteado; só abre por uma rota que confere o setor. O tipo vem do conteúdo (PDF, JPEG ou PNG), não do nome enviado.
 */
public final class AnexosServico {

    /** Tamanho máximo de um anexo. */
    public static final int MAXIMO_BYTES = 10 * 1024 * 1024;

    /** O resultado de guardar: o paciente do encaminhamento e o código do erro ({@code null} = deu certo). */
    public record Resultado(int pacienteId, String erro) {
    }

    /** Um anexo para mostrar: onde está e o tipo. */
    public record Arquivo(Path caminho, String tipo) {
    }

    private final Escrita escrita;
    private final EncaminhamentosRepo encaminhamentos;
    private final EventosRepo eventos;
    private final Path pasta;

    public AnexosServico(Escrita escrita, EncaminhamentosRepo encaminhamentos, EventosRepo eventos, Path pasta) {
        this.escrita = escrita;
        this.encaminhamentos = encaminhamentos;
        this.eventos = eventos;
        this.pasta = pasta.toAbsolutePath().normalize();
    }

    /** {extensão, tipo} pelo conteúdo (PDF, JPEG ou PNG); {@code null} para qualquer outra coisa. */
    public static String[] tipoPeloConteudo(byte[] b) {
        if (b.length >= 5 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F' && b[4] == '-') {
            return new String[] {"pdf", "application/pdf"};
        }
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return new String[] {"jpg", "image/jpeg"};
        }
        if (b.length >= 8 && Arrays.equals(Arrays.copyOf(b, 8), new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A})) {
            return new String[] {"png", "image/png"};
        }
        return null;
    }

    /** Guarda (ou troca) o anexo. Códigos de erro: vazio, grande, tipo, disco. */
    public Resultado guardar(Acesso acesso, Escopo escopo, int encaminhamentoId, byte[] conteudo) {
        Anexo atual = encaminhamentos.anexo(escopo, encaminhamentoId).orElseThrow(() -> new NaoEncontrado("Encaminhamento"));
        if (conteudo == null || conteudo.length == 0) {
            return new Resultado(atual.pacienteId(), "vazio");
        }
        if (conteudo.length > MAXIMO_BYTES) {
            return new Resultado(atual.pacienteId(), "grande");
        }
        String[] tipo = tipoPeloConteudo(conteudo);
        if (tipo == null) {
            return new Resultado(atual.pacienteId(), "tipo");
        }
        String nome = UUID.randomUUID() + "." + tipo[0];
        try {
            Files.createDirectories(pasta);
            Files.write(pasta.resolve(nome), conteudo);
        } catch (IOException e) {
            return new Resultado(atual.pacienteId(), "disco");
        }
        escrita.rodar(c -> {
            encaminhamentos.definirAnexo(escopo, encaminhamentoId, nome);
            eventos.registrar(escopo, atual.pacienteId(), encaminhamentoId, null, "OUTRO",
                    atual.arquivo().isEmpty() ? "Foto/PDF do encaminhamento anexado" : "Foto/PDF do encaminhamento trocado",
                    LocalDate.now(), acesso.usuarioId());
        });
        if (!atual.arquivo().isEmpty()) {
            apagar(atual.arquivo());
        }
        return new Resultado(atual.pacienteId(), null);
    }

    private void apagar(String nome) {
        try {
            Files.deleteIfExists(pasta.resolve(nome).normalize());
        } catch (IOException e) {
            // sobra um arquivo solto no servidor; não atrapalha quem usa
            return;
        }
    }

    /** O anexo, se o encaminhamento é do escopo e tem um; senão {@link NaoEncontrado}. */
    public Arquivo abrir(Escopo escopo, int encaminhamentoId) {
        Anexo a = encaminhamentos.anexo(escopo, encaminhamentoId).orElseThrow(() -> new NaoEncontrado("Encaminhamento"));
        if (a.arquivo().isEmpty()) {
            throw new NaoEncontrado("Anexo");
        }
        Path caminho = pasta.resolve(a.arquivo()).normalize();
        if (!caminho.startsWith(pasta) || !Files.isRegularFile(caminho)) {
            throw new NaoEncontrado("Anexo");
        }
        String nome = a.arquivo().toLowerCase(java.util.Locale.ROOT);
        String tipo = nome.endsWith(".pdf") ? "application/pdf" : nome.endsWith(".png") ? "image/png" : "image/jpeg";
        return new Arquivo(caminho, tipo);
    }
}
