package br.com.penna.web.servicos;

import br.com.penna.nucleo.referencia.Tabelas;
import br.com.penna.nucleo.validacao.Contexto;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.dados.PostgresDeTeste;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

/**
 * O cenário comum dos testes de ficha ({@code tests_ficha/base.py}): banco novo, usuários dos três perfis, 100 números
 * de OCI em junho de 2026, um profissional e a validação com bases vazias (só o CEP de exemplo existe). Dados
 * inventados.
 */
abstract class BaseFicha {

    static final String COMPETENCIA = "202606";
    static final LocalDateTime AGORA = LocalDateTime.of(2026, 6, 20, 10, 0, 0);

    @TempDir
    Path pasta;

    Escrita escrita;
    Usuarios usuarios;
    Pacientes pacientes;
    Profissionais profissionais;
    Estoque estoque;
    Validacao validacao;
    Fichas fichas;
    Usuario adm;
    Usuario ana;
    Usuario bia;
    Usuario ceci;
    int profissionalId;

    @BeforeEach
    void montarCenario() throws IOException {
        escrita = new Escrita(PostgresDeTeste.novoBanco());
        usuarios = new Usuarios(escrita, () -> AGORA);
        pacientes = new Pacientes(escrita, () -> AGORA);
        estoque = new Estoque(escrita, () -> AGORA);
        profissionais = new Profissionais(escrita, () -> AGORA);
        br.com.penna.nucleo.config.Configuracao config = br.com.penna.nucleo.config.Configuracao
                .ler(raiz().resolve("penna_config.example.json"));
        Contexto.Bases vazias = new Contexto.Bases(Set.of("26700000"), Map.of(), Map.of(), Map.of(), Set.of(), null,
                List.of(), Map.of(), Set.of());
        Contexto.Fontes fontes = new Contexto.Fontes(Tabelas.naPasta(pasta), null, pasta, pasta, Set::of);
        validacao = new Validacao(s -> new Contexto.Opcoes(vazias, fontes, config, true, false), Set::of);
        fichas = new Fichas(escrita, () -> AGORA, pacientes, profissionais, new Configuracao(escrita, () -> AGORA),
                estoque, validacao);
        adm = usuarios.criar("adm", "Administrador", "senha-segura-1", "administrador", "", "sistema");
        ana = usuarios.criar("ana", "Ana", "senha-segura-1", "digitador", "FATURAMENTO", "adm");
        bia = usuarios.criar("bia", "Bia", "senha-segura-1", "digitador", "SAMU", "adm");
        ceci = usuarios.criar("ceci", "Ceci", "senha-segura-1", "analista", "", "adm");
        importar("7", 1, 100, COMPETENCIA);
        Map<String, Object> prof = new HashMap<>();
        prof.put("nome", "Dr Teste");
        prof.put("cbo", "225265");
        prof.put("cnes", "1234567");
        profissionalId = profissionais.salvar(prof, "adm", null);
    }

    static Path raiz() {
        Path r = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(r.resolve("paridade"))) {
            r = r.getParent();
        }
        return r;
    }

    void importar(String quinto, int de, int ate, String mes) throws IOException {
        List<String> numeros = new ArrayList<>();
        for (int s = de; s <= ate; s++) {
            numeros.add(EstoqueTest.numero(quinto, s, mes));
        }
        Path arquivo = pasta.resolve("APAC OCI - " + mes + ".txt");
        Files.writeString(arquivo, EstoqueTest.textoDaSecretaria("APAC OCI", mes, numeros));
        estoque.importar("adm", List.of(Map.of("caminho", arquivo.toString())));
    }

    String num(int sequencia) {
        return EstoqueTest.numero("7", sequencia, COMPETENCIA);
    }

    int paciente(String... mudancas) {
        Map<String, Object> d = Amostras.paciente("nascimento", "19800101", "sexo", "F");
        for (int i = 0; i < mudancas.length; i += 2) {
            d.put(mudancas[i], mudancas[i + 1]);
        }
        return pacientes.salvar(d, "ana").id();
    }

    Map<String, Object> entrada(int pacienteId, Object... mudancas) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("paciente_id", pacienteId);
        e.put("procedimento", "0905010035");
        e.put("data", "20260610");
        e.put("competencia", COMPETENCIA);
        e.put("profissional_id", profissionalId);
        List<Object> sec = new ArrayList<>();
        for (String c : List.of("0301010072", "0211060020", "0211060029")) {
            sec.add(new LinkedHashMap<>(Map.of("codigo", c, "quantidade", 1, "marcado", true)));
        }
        e.put("secundarios", sec);
        for (int i = 0; i < mudancas.length; i += 2) {
            e.put((String) mudancas[i], mudancas[i + 1]);
        }
        return e;
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> salvarPronta(Usuario u, Map<String, Object> e) {
        return (Map<String, Object>) fichas.salvar(u, e, null, true).get("ficha");
    }
}
