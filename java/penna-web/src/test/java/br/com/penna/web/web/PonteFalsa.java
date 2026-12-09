package br.com.penna.web.web;

import br.com.penna.web.ponte.FabricaDePontes;
import br.com.penna.web.ponte.PonteDaSessao;
import br.com.penna.web.servicos.AcessoRecusado;
import br.com.penna.web.servicos.ErroUsuario;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Uma ponte de mentira para testar a camada HTTP sem banco: {@code entrar(login, senha)} aceita a senha
 * {@value #SENHA}; {@code estado} diz quem entrou; {@code gerar} cria um arquivo para baixar; {@code explodir} lança.
 */
final class PonteFalsa implements PonteDaSessao {

    static final String SENHA = "senha-segura-1";

    final Path pasta;
    final Map<String, List<Double>> errosDeLogin;
    final List<String> chamadas = new CopyOnWriteArrayList<>();
    volatile long ultimoLimite = -1;
    volatile boolean encerrada;
    private volatile String usuario;
    private final Map<String, Path> saidas = new HashMap<>();
    private final AtomicInteger contador = new AtomicInteger();

    PonteFalsa(Path pasta, Map<String, List<Double>> errosDeLogin) {
        this.pasta = pasta;
        this.errosDeLogin = errosDeLogin;
    }

    /** Uma fábrica que guarda as pontes criadas. */
    static FabricaDePontes fabrica(List<PonteFalsa> criadas) {
        return (pasta, erros) -> {
            PonteFalsa p = new PonteFalsa(pasta, erros);
            criadas.add(p);
            return p;
        };
    }

    @Override
    public synchronized Map<String, Object> chamar(String metodo, List<Object> argumentos) {
        chamadas.add(metodo + argumentos);
        Map<String, Object> r = new LinkedHashMap<>();
        switch (metodo) {
            case "entrar", "criar_administrador" -> {
                boolean ok = argumentos.size() >= 2 && SENHA.equals(argumentos.get(1));
                if (ok) {
                    usuario = String.valueOf(argumentos.get(0));
                }
                r.put("ok", ok);
                if (!ok) {
                    r.put("erro", "Login ou senha incorretos.");
                }
            }
            case "estado" -> {
                r.put("ok", true);
                r.put("usuario", usuario);
                r.put("args", new ArrayList<>(argumentos));
            }
            case "sair" -> {
                usuario = null;
                r.put("ok", true);
            }
            case "gerar" -> {
                try {
                    Path dir = Files.createDirectories(pasta.resolve("saidas"));
                    Path arquivo = dir.resolve(argumentos.isEmpty() ? "relatório.xlsx" : (String) argumentos.get(0));
                    Files.writeString(arquivo, "conteudo gerado", StandardCharsets.UTF_8);
                    String codigo = "c" + contador.incrementAndGet();
                    saidas.put(codigo, arquivo);
                    r.put("ok", true);
                    r.put("url", "/api/arquivo/" + codigo + "/" + arquivo.getFileName());
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
            case "explodir" -> throw new IllegalStateException("falha interna com detalhe que não pode vazar");
            default -> r.put("ok", true);
        }
        return r;
    }

    @Override
    public boolean entrou() {
        return usuario != null;
    }

    @Override
    public Map<String, Object> receber(String nome, InputStream origem, long limite) throws IOException {
        ultimoLimite = limite;
        if (usuario == null) {
            throw new AcessoRecusado("Entre com o seu login primeiro.");
        }
        if (nome.startsWith("explode")) {
            throw new IllegalStateException("detalhe interno");
        }
        if (nome.startsWith("recusa")) {
            throw new ErroUsuario("Arquivo recusado pela ponte.");
        }
        byte[] dados = origem.readAllBytes();
        if (dados.length > limite) {
            throw new ErroUsuario("Arquivo grande demais (o limite é " + limite / (1024 * 1024) + " MB).");
        }
        Path dir = Files.createDirectories(pasta.resolve("enviados"));
        Files.write(dir.resolve(nome), dados);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("codigo", "e" + contador.incrementAndGet());
        r.put("nome", nome);
        return r;
    }

    @Override
    public synchronized Optional<Path> arquivoGerado(String codigo) {
        Path p = saidas.get(codigo);
        return p != null && Files.isRegularFile(p) ? Optional.of(p) : Optional.empty();
    }

    @Override
    public void encerrar() {
        encerrada = true;
    }
}
