package br.com.penna.web.servicos;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.numeracao.ArquivoNumeros;
import br.com.penna.nucleo.numeracao.ListaNumeros;
import br.com.penna.nucleo.numeracao.Tipos;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Estoque de números de APAC ({@code ficha/servicos/estoque.py}): o analista importa os TXT da Secretaria e os setores
 * recebem os números por demanda, separados por mês. A reserva roda na transação de escrita (a mesma trava do Python):
 * duas pessoas nunca recebem o mesmo número. Número <b>enviado</b> nunca volta.
 */
public final class Estoque {

    /** Os dois últimos só quando o digitador escolhe o programa de pagamento. */
    public static final List<String> ENTREGAVEIS = List.of("comum", "oci", "cirurgia", "creditos");
    public static final int LIMITE_MINIMO = 20;
    public static final double LIMITE_PERCENTUAL = 0.15;

    private static final Pattern RE_MES = Pattern.compile("^(20\\d{2})(0[1-9]|1[0-2])$");

    private final Escrita escrita;
    private final Supplier<LocalDateTime> relogio;

    public Estoque(Escrita escrita, Supplier<LocalDateTime> relogio) {
        this.escrita = escrita;
        this.relogio = relogio;
    }

    /** {@code mes_br}: {@code 202606} vira {@code 06/2026}. */
    public static String mesBr(String competencia) {
        return competencia.codePointCount(0, competencia.length()) == 6
                ? competencia.substring(4, 6) + "/" + competencia.substring(0, 4) : competencia;
    }

    private static boolean temMes(String competencia) {
        return competencia != null && RE_MES.matcher(competencia).find();
    }

    private static Map<String, Object> mapa(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    // ---- importação ----

    private record Lida(Path caminho, ListaNumeros lista) {
    }

    private static Lida ler(Map<String, ?> item) {
        Object c = item.get("caminho");
        String texto = Profissionais.texto(c);
        Path caminho = Path.of(texto);
        if (texto.isEmpty() || !Files.isRegularFile(caminho)) {
            Path nome = caminho.getFileName();
            String mostrar = nome == null || nome.toString().isEmpty() ? String.valueOf(c) : nome.toString();
            throw new ErroEstoque("Arquivo não encontrado: " + mostrar);
        }
        try {
            return new Lida(caminho, ListaNumeros.lerArquivo(caminho));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private Map<String, Object> analisar(Map<String, ?> item) {
        Lida lida = ler(item);
        ListaNumeros lista = lida.lista();
        ArquivoNumeros info = lista.arquivos().get(0);
        String escolhido = Normalizacao.soDigitos(Profissionais.texto(item.get("mes")));
        String mes = "";
        String origem = "";
        String motivo = "";
        String comp = info.competencia() == null ? "" : info.competencia();
        if (!comp.isEmpty() && !escolhido.isEmpty() && !escolhido.equals(comp)) {
            motivo = "O arquivo é de " + mesBr(comp) + ", não de " + mesBr(escolhido) + ". Importe no mês dele.";
            mes = comp;
            origem = "cabecalho";
        } else if (!comp.isEmpty()) {
            mes = comp;
            origem = "cabecalho";
        } else if (!escolhido.isEmpty()) {
            mes = escolhido;
            origem = "escolhido";
        }
        if (!mes.isEmpty() && !temMes(mes)) {
            motivo = "Mês inválido: " + mes + ".";
            mes = "";
        }
        if (mes.isEmpty() && motivo.isEmpty()) {
            motivo = "O arquivo não diz o mês: escolha o mês dos números.";
        }
        if (lista.numeros().isEmpty() && motivo.isEmpty()) {
            motivo = "O arquivo não tem nenhum número válido.";
        }
        Set<String> existentes = lista.numeros().isEmpty() ? Set.of()
                : Set.copyOf(escrita.jdbc().sql("SELECT numero FROM numero").query(String.class).list());
        List<String> aproveitaveis = lista.numeros().stream().filter(n -> !Tipos.daNumeracao(n).equals("desconhecido"))
                .toList();
        List<String> novos = aproveitaveis.stream().filter(n -> !existentes.contains(n)).toList();
        List<String> avisos = new ArrayList<>(lista.avisos());
        String ano = mes.isEmpty() ? "" : ComoPython.fatia(mes, 2, 4);
        if (!mes.isEmpty() && aproveitaveis.stream().anyMatch(n -> !ComoPython.fatia(n, 2, 4).equals(ano))) {
            avisos.add("Há números de ano diferente do mês " + mesBr(mes) + ".");
        }
        Map<String, Integer> porTipo = new TreeMap<>(ComoPython::comparar);
        novos.forEach(n -> porTipo.merge(Tipos.daNumeracao(n), 1, Integer::sum));
        List<Object> tipos = new ArrayList<>();
        porTipo.forEach((t, n) -> tipos.add(mapa("tipo", t, "rotulo", Tipos.rotulo(t), "total", n)));
        Map<String, Object> r = mapa("arquivo", lida.caminho().getFileName().toString(), "caminho",
                lida.caminho().toString(), "titulo", info.titulo(), "mes", mes, "mes_origem", origem, "lidos",
                lista.numeros().size(), "novos", novos.size(), "existentes", aproveitaveis.size() - novos.size(),
                "ja_utilizado", info.jaUtilizado(), "por_tipo", tipos, "avisos", avisos, "importavel",
                motivo.isEmpty() && !novos.isEmpty(), "motivo", motivo);
        r.put("_novos", novos);
        return r;
    }

    /** {@code previa}: o que cada arquivo faria, sem gravar nada. */
    public List<Map<String, Object>> previa(List<? extends Map<String, ?>> itens) {
        List<Map<String, Object>> saida = new ArrayList<>();
        for (Map<String, ?> item : itens) {
            Map<String, Object> a = analisar(item);
            a.remove("_novos");
            saida.add(a);
        }
        return saida;
    }

    /** {@code importar}: grava os números de cada arquivo importável, no mês dele. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> importar(String por, List<? extends Map<String, ?>> itens) {
        if (itens.isEmpty()) {
            throw new ErroEstoque("Nenhum arquivo para importar.");
        }
        List<Map<String, Object>> analises = itens.stream().map(this::analisar).toList();
        List<String> erros = analises.stream().filter(a -> !((String) a.get("motivo")).isEmpty())
                .map(a -> a.get("arquivo") + ": " + a.get("motivo")).toList();
        if (!erros.isEmpty()) {
            throw new ErroEstoque("Nada foi importado. " + String.join(" ", erros));
        }
        List<Object> gravados = new ArrayList<>();
        int[] total = {0};
        escrita.rodar(jdbc -> {
            LocalDateTime agora = relogio.get();
            String carimbo = Auditoria.carimbo(agora);
            for (Map<String, Object> a : analises) {
                List<String> novos = (List<String>) a.get("_novos");
                if (!(Boolean) a.get("importavel")) {
                    gravados.add(mapa("arquivo", a.get("arquivo"), "mes", a.get("mes"), "inseridos", 0, "existentes",
                            a.get("existentes")));
                    continue;
                }
                boolean jaUtilizado = (Boolean) a.get("ja_utilizado");
                String estado = jaUtilizado ? "usado_fora" : "livre";
                int importacao = jdbc.sql("INSERT INTO importacao_numeros (arquivo, titulo, competencia, total, "
                        + "existentes, ja_utilizado, criado_em, criado_por) VALUES (?, ?, ?, ?, ?, ?, ?, ?) "
                        + "RETURNING id").params(a.get("arquivo"), a.get("titulo"), a.get("mes"), novos.size(),
                        a.get("existentes"), jaUtilizado ? 1 : 0, carimbo, por).query(Integer.class).single();
                List<Object[]> linhas = new ArrayList<>();
                for (String n : novos) {
                    linhas.add(new Object[] {n, Tipos.daNumeracao(n), a.get("mes"), importacao, estado, carimbo});
                }
                escrita.lote("INSERT INTO numero (numero, tipo, competencia, importacao_id, estado, setor, "
                        + "atualizado_em) VALUES (?, ?, ?, ?, ?, '', ?)", linhas);
                Auditoria.registrar(jdbc, agora, por, "numeros", importacao, "importar", null,
                        mapa("arquivo", a.get("arquivo"), "mes", a.get("mes"), "total", novos.size(), "estado",
                                estado));
                gravados.add(mapa("arquivo", a.get("arquivo"), "mes", a.get("mes"), "inseridos", novos.size(),
                        "existentes", a.get("existentes")));
                total[0] += novos.size();
            }
        });
        return mapa("importacoes", gravados, "total", total[0]);
    }

    // ---- reserva, devolução e envio ----

    /** {@code livres}. */
    public long livres(String competencia, String tipo) {
        return escrita.jdbc().sql("SELECT COUNT(*) FROM numero WHERE competencia = ? AND tipo = ? "
                + "AND estado = 'livre'").params(competencia, tipo).query(Long.class).single();
    }

    /** Livres que o setor pode usar: os entregues a ele e os de qualquer setor. */
    public long livres(String competencia, String tipo, String setor) {
        return escrita.jdbc().sql("SELECT COUNT(*) FROM numero n LEFT JOIN atendimento.numero_destino d ON d.numero = n.numero "
                + "WHERE n.competencia = ? AND n.tipo = ? AND n.estado = 'livre' AND (d.numero IS NULL OR d.setor = ?)")
                .params(competencia, tipo, setor.toUpperCase(Locale.ROOT)).query(Long.class).single();
    }

    /** O resultado de {@link #entregar}. */
    public record Entrega(int novos, int jaExistiam, Map<String, Integer> porTipo) {
    }

    private static final Pattern MES_AAAAMM = Pattern.compile("(20\\d{2})(0[1-9]|1[0-2])");

    /**
     * O faturamento entrega números (um por linha) a um setor, para um mês. Se alguma linha não for um número
     * válido, nada é gravado e o erro diz quais linhas.
     */
    public Entrega entregar(String por, String setor, String competencia, String texto) {
        String destino = ComoPython.strip(setor == null ? "" : setor).toUpperCase(Locale.ROOT);
        if (destino.isEmpty()) {
            throw new ErroEstoque("Escolha o setor.");
        }
        if (!MES_AAAAMM.matcher(competencia == null ? "" : competencia).matches()) {
            throw new ErroEstoque("Escolha o mês dos números.");
        }
        List<String> numeros = new ArrayList<>();
        List<String> erros = new ArrayList<>();
        java.util.Set<String> vistos = new java.util.HashSet<>();
        int n = 0;
        for (String bruta : (texto == null ? "" : texto).split("\\R", -1)) {
            n++;
            String linha = bruta.strip();
            if (linha.isEmpty()) {
                continue;
            }
            String digitos = linha.replaceAll("[\\s.\\-]", "");
            if (!digitos.matches("[0-9]{13}")) {
                erros.add("linha " + n + " (não tem 13 dígitos)");
            } else if (!ListaNumeros.dvConfere(digitos)) {
                erros.add("linha " + n + " (dígito verificador não confere)");
            } else if (Tipos.daNumeracao(digitos).equals(Tipos.DESCONHECIDO)
                    || !ENTREGAVEIS.contains(Tipos.daNumeracao(digitos))) {
                erros.add("linha " + n + " (tipo de número que não é entregue a ficha)");
            } else if (vistos.add(digitos)) {
                numeros.add(digitos);
            }
        }
        if (!erros.isEmpty()) {
            throw new ErroEstoque("Nada foi gravado. Confira: " + String.join("; ", erros) + ".");
        }
        if (numeros.isEmpty()) {
            throw new ErroEstoque("Escreva os números, um por linha.");
        }
        Entrega[] saida = new Entrega[1];
        escrita.rodar(jdbc -> {
            LocalDateTime agora = relogio.get();
            String carimbo = Auditoria.carimbo(agora);
            Set<String> existentes = Set.copyOf(jdbc.sql("SELECT numero FROM numero").query(String.class).list());
            List<String> novos = numeros.stream().filter(x -> !existentes.contains(x)).toList();
            Map<String, Integer> porTipo = new TreeMap<>(ComoPython::comparar);
            novos.forEach(x -> porTipo.merge(Tipos.daNumeracao(x), 1, Integer::sum));
            if (!novos.isEmpty()) {
                int importacao = jdbc.sql("INSERT INTO importacao_numeros (arquivo, titulo, competencia, total, "
                        + "existentes, ja_utilizado, criado_em, criado_por) VALUES (?, ?, ?, ?, ?, 0, ?, ?) "
                        + "RETURNING id").params("Digitados para " + destino, "Numeração entregue ao setor",
                        competencia, novos.size(), numeros.size() - novos.size(), carimbo, por)
                        .query(Integer.class).single();
                List<Object[]> linhas = new ArrayList<>();
                for (String x : novos) {
                    linhas.add(new Object[] {x, Tipos.daNumeracao(x), competencia, importacao, carimbo});
                }
                escrita.lote("INSERT INTO numero (numero, tipo, competencia, importacao_id, estado, setor, "
                        + "atualizado_em) VALUES (?, ?, ?, ?, 'livre', '', ?)", linhas);
                escrita.lote("INSERT INTO atendimento.numero_destino (numero, setor) VALUES (?, ?)",
                        novos.stream().map(x -> new Object[] {x, destino}).toList());
                Auditoria.registrar(jdbc, agora, por, "numeros", importacao, "entregar", null,
                        mapa("setor", destino, "mes", competencia, "total", novos.size()));
            }
            saida[0] = new Entrega(novos.size(), numeros.size() - novos.size(), porTipo);
        });
        return saida[0];
    }

    /** Uma linha do quadro: números por setor de destino, mês e tipo. */
    public record Quadro(String setor, String competencia, String tipo, long livres, long reservados, long enviados) {
    }

    /** Os números que o faturamento entregou a cada setor (e os de qualquer setor, com setor vazio). */
    public List<Quadro> quadro() {
        return escrita.jdbc().sql("SELECT COALESCE(d.setor, '') AS setor_destino, n.competencia, n.tipo, "
                + "COUNT(*) FILTER (WHERE n.estado = 'livre') AS livres, "
                + "COUNT(*) FILTER (WHERE n.estado = 'reservado') AS reservados, "
                + "COUNT(*) FILTER (WHERE n.estado = 'enviado') AS enviados FROM numero n "
                + "LEFT JOIN atendimento.numero_destino d ON d.numero = n.numero "
                + "WHERE n.estado IN ('livre', 'reservado', 'enviado') GROUP BY 1, n.competencia, n.tipo "
                + "ORDER BY n.competencia DESC, 1, n.tipo").query((r, i) -> new Quadro(
                r.getString("setor_destino"), r.getString("competencia"), r.getString("tipo"), r.getLong("livres"),
                r.getLong("reservados"), r.getLong("enviados"))).list();
    }

    /** {@code reservar}: o próximo número livre do tipo e do mês da ficha (na ordem em que foi importado). */
    public String reservar(Integer fichaId, String setor, String competencia, String tipo, String por) {
        validarTipo(tipo);
        return escrita.executar(jdbc -> reservarCom(jdbc, fichaId, setor, competencia, tipo, por));
    }

    private static void validarTipo(String tipo) {
        if (tipo == null || !ENTREGAVEIS.contains(tipo)) {
            throw new ErroEstoque("Este tipo de número não é entregue a uma ficha.");
        }
    }

    /**
     * O {@link #reservar} dentro de uma transação que já existe (a da ficha): não abre outra, para um {@link SemNumero}
     * capturado por quem chamou não marcar a transação de fora para desfazer.
     */
    String reservarCom(JdbcClient jdbc, Integer fichaId, String setor, String competencia, String tipo, String por) {
        validarTipo(tipo);
        String s = ComoPython.strip(setor == null ? "" : setor).toUpperCase(Locale.ROOT);
        LocalDateTime agora = relogio.get();
        String numero = br.com.penna.web.dados.Numeros.reservarProximo(jdbc, competencia, tipo, s, fichaId, agora)
                .orElseThrow(() -> new SemNumero("Faltam números de " + Tipos.rotulo(tipo) + " de "
                        + mesBr(competencia) + ". Peça ao analista para importar o TXT desse mês."));
        Auditoria.registrar(jdbc, agora, por, "numero_apac", numero, "reservar", null,
                mapa("ficha", fichaId, "setor", s));
        return numero;
    }

    /** O número que o atendimento deste paciente já reservou, ligado agora à ficha; só o CEOF tem atendimento APAC. */
    Optional<String> doAtendimentoCom(JdbcClient jdbc, int fichaId, int pacienteId, String setor, String competencia,
            String tipo, String por) {
        if (!"CEOF".equalsIgnoreCase(ComoPython.strip(setor == null ? "" : setor))) {
            return Optional.empty();
        }
        LocalDateTime agora = relogio.get();
        Optional<String> numero = br.com.penna.web.dados.Numeros.tomarDoAtendimento(jdbc, competencia, tipo,
                pacienteId, fichaId, agora);
        numero.ifPresent(n -> Auditoria.registrar(jdbc, agora, por, "numero_apac", n, "vincular", null,
                mapa("ficha", fichaId, "setor", "CEOF")));
        return numero;
    }

    /** O número da ficha está no atendimento de outra pessoa (o paciente da ficha foi trocado)? */
    boolean noAtendimentoDeOutro(String numero, int pacienteId) {
        return br.com.penna.web.dados.Numeros.noAtendimentoDeOutro(escrita.jdbc(), numero, pacienteId);
    }

    /** O "Atendido" foi desfeito: o número só volta ao estoque se nenhuma ficha o usa. */
    public void liberarDoAtendimento(String numero, String por) {
        escrita.rodar(jdbc -> {
            if (!br.com.penna.web.dados.Numeros.temFicha(jdbc, numero)
                    && !br.com.penna.web.dados.Numeros.noAtendimento(jdbc, numero)) {
                liberarCom(jdbc, numero, por);
            }
        });
    }

    /** {@code estado_do_numero}. */
    public java.util.Optional<String> estadoDoNumero(String numero) {
        return br.com.penna.web.dados.Numeros.estado(escrita.jdbc(), numero);
    }

    /** {@code liberar}: devolve ao estoque o número de uma ficha descartada. Número enviado nunca volta. */
    public void liberar(String numero, String por) {
        escrita.rodar(jdbc -> liberarCom(jdbc, numero, por));
    }

    /** O {@link #liberar} dentro de uma transação que já existe. */
    void liberarCom(JdbcClient jdbc, String numero, String por) {
        java.util.Optional<String> estado = br.com.penna.web.dados.Numeros.estado(jdbc, numero);
        if (estado.isEmpty()) {
            return;
        }
        if (estado.get().equals("enviado")) {
            throw new ErroEstoque("Esse número já foi enviado e não pode ser reaproveitado.");
        }
        if (!estado.get().equals("reservado")) {
            return;
        }
        LocalDateTime agora = relogio.get();
        if (br.com.penna.web.dados.Numeros.noAtendimento(jdbc, numero)) {
            br.com.penna.web.dados.Numeros.soltarDaFicha(jdbc, numero, agora);
            return;
        }
        br.com.penna.web.dados.Numeros.liberar(jdbc, numero, agora);
        Auditoria.registrar(jdbc, agora, por, "numero_apac", numero, "liberar", null, null);
    }

    /** {@code marcar_enviado}: trava o número para sempre (a ficha foi enviada). */
    public void marcarEnviado(String numero, String por) {
        if (estadoDoNumero(numero).isEmpty()) {
            return;
        }
        escrita.rodar(jdbc -> {
            LocalDateTime agora = relogio.get();
            if (br.com.penna.web.dados.Numeros.marcarEnviado(jdbc, numero, agora)) {
                Auditoria.registrar(jdbc, agora, por, "numero_apac", numero, "enviar", null, null);
            }
        });
    }

    /** O {@link #marcarEnviado} dentro de uma transação que já existe (a do lote). */
    void marcarEnviadoCom(JdbcClient jdbc, String numero, String por) {
        if (br.com.penna.web.dados.Numeros.estado(jdbc, numero).isEmpty()) {
            return;
        }
        LocalDateTime agora = relogio.get();
        if (br.com.penna.web.dados.Numeros.marcarEnviado(jdbc, numero, agora)) {
            Auditoria.registrar(jdbc, agora, por, "numero_apac", numero, "enviar", null, null);
        }
    }

    /** {@code confere}: o número reservado ainda serve (mesmo mês e tipo)? Número fora do estoque conta como certo. */
    public boolean confere(String numero, String competencia, String tipo) {
        var linha = escrita.jdbc().sql("SELECT competencia, tipo FROM numero WHERE numero = ?").param(numero).query()
                .listOfRows().stream().findFirst();
        return linha.isEmpty() || (linha.get().get("competencia").equals(competencia)
                && (tipo == null || linha.get().get("tipo").equals(tipo)));
    }

    // ---- consulta ----

    /** {@code meses}. */
    public List<Map<String, Object>> meses() {
        return escrita.jdbc().sql("SELECT competencia, COUNT(*) AS total, "
                + "SUM(CASE WHEN estado = 'livre' THEN 1 ELSE 0 END) AS livres FROM numero GROUP BY competencia "
                + "ORDER BY competencia DESC").query().listOfRows().stream().map(r -> mapa("competencia",
                        r.get("competencia"), "rotulo", mesBr((String) r.get("competencia")), "total", r.get("total"),
                        "livres", r.get("livres") == null ? 0 : r.get("livres"))).toList();
    }

    static long limite(long importados) {
        return Math.max(LIMITE_MINIMO, (long) Math.ceil(importados * LIMITE_PERCENTUAL));
    }

    /** {@code situacao}: por tipo, livres, reservados, enviados, usados fora; consumo por setor; avisos. */
    public Map<String, Object> situacao(String competencia) {
        Map<String, Map<String, Long>> contagem = new TreeMap<>(ComoPython::comparar);
        escrita.jdbc().sql("SELECT tipo, estado, COUNT(*) AS n FROM numero WHERE competencia = ? "
                + "GROUP BY tipo, estado").param(competencia).query().listOfRows().forEach(l -> contagem
                        .computeIfAbsent((String) l.get("tipo"), k -> new LinkedHashMap<>())
                        .put((String) l.get("estado"), (Long) l.get("n")));
        List<String> ordem = new ArrayList<>(contagem.keySet());
        ordem.sort((a, b) -> {
            boolean ea = !ENTREGAVEIS.contains(a);
            boolean eb = !ENTREGAVEIS.contains(b);
            return ea != eb ? Boolean.compare(ea, eb) : ComoPython.comparar(a, b);
        });
        List<Map<String, Object>> tipos = new ArrayList<>();
        for (String tipo : ordem) {
            Map<String, Long> c = contagem.get(tipo);
            long total = c.values().stream().mapToLong(Long::longValue).sum();
            long importados = total - c.getOrDefault("usado_fora", 0L);
            long limite = limite(importados);
            boolean entregue = ENTREGAVEIS.contains(tipo);
            tipos.add(mapa("tipo", tipo, "rotulo", Tipos.rotulo(tipo), "entregue", entregue, "total", total,
                    "importados", importados, "livres", c.getOrDefault("livre", 0L), "reservados",
                    c.getOrDefault("reservado", 0L), "enviados", c.getOrDefault("enviado", 0L), "usados_fora",
                    c.getOrDefault("usado_fora", 0L), "bloqueados", c.getOrDefault("bloqueado", 0L), "limite", limite,
                    "alerta", entregue && importados > 0 && c.getOrDefault("livre", 0L) < limite));
        }
        List<Map<String, Object>> setores = escrita.jdbc().sql("SELECT setor, SUM(CASE WHEN estado = 'reservado' "
                + "THEN 1 ELSE 0 END) AS reservados, SUM(CASE WHEN estado = 'enviado' THEN 1 ELSE 0 END) AS enviados "
                + "FROM numero WHERE competencia = ? AND setor != '' AND estado IN ('reservado', 'enviado') "
                + "GROUP BY setor ORDER BY setor").param(competencia).query().listOfRows().stream()
                .map(r -> mapa("setor", r.get("setor"), "reservados", r.get("reservados"), "enviados", r.get("enviados"),
                        "total", (Long) r.get("reservados") + (Long) r.get("enviados"))).toList();
        return mapa("competencia", competencia, "rotulo", mesBr(competencia), "tipos", tipos, "setores", setores,
                "mensagens", mensagens(competencia, tipos));
    }

    /** {@code mensagens}: estoque baixo (e mês sem nenhum número) para o analista. */
    @SuppressWarnings("unchecked")
    public List<String> mensagens(String competencia, List<Map<String, Object>> tipos) {
        List<Map<String, Object>> t = tipos != null ? tipos : (List<Map<String, Object>>) situacao(competencia)
                .get("tipos");
        List<String> saida = new ArrayList<>();
        if (t.stream().noneMatch(x -> (Boolean) x.get("entregue"))) {
            saida.add("Nenhum número de APAC de " + mesBr(competencia) + " foi importado. As fichas desse mês ficam "
                    + "como rascunho até a importação.");
        }
        for (Map<String, Object> x : t) {
            if ((Boolean) x.get("alerta")) {
                saida.add("Estoque baixo de " + x.get("rotulo") + " em " + mesBr(competencia) + ": restam "
                        + x.get("livres") + " (aviso abaixo de " + x.get("limite") + ").");
            }
        }
        return saida;
    }

    /** {@code resumo_do_mes}: {@code livres} e {@code total} dos tipos que a ficha entrega. */
    public Map<String, Long> resumoDoMes(String competencia) {
        String marcas = String.join(",", ENTREGAVEIS.stream().map(x -> "?").toList());
        List<Object> params = new ArrayList<>();
        params.add(competencia);
        params.addAll(ENTREGAVEIS);
        var l = escrita.jdbc().sql("SELECT COUNT(*) AS total, SUM(CASE WHEN estado = 'livre' THEN 1 ELSE 0 END) AS "
                + "livres FROM numero WHERE competencia = ? AND tipo IN (" + marcas + ") AND estado != 'usado_fora'")
                .params(params).query().singleRow();
        Map<String, Long> r = new LinkedHashMap<>();
        r.put("livres", l.get("livres") == null ? 0L : (Long) l.get("livres"));
        r.put("total", l.get("total") == null ? 0L : (Long) l.get("total"));
        return r;
    }

    /** {@code numeros_para_baixar}: {@code sobras} (livres) ou {@code usados}, na ordem em que entraram. */
    public List<String> numerosParaBaixar(String competencia, String quais) {
        List<String> estados;
        if ("sobras".equals(quais)) {
            estados = List.of("livre");
        } else if ("usados".equals(quais)) {
            estados = List.of("reservado", "enviado", "usado_fora", "bloqueado");
        } else {
            throw new ErroEstoque("Escolha entre as sobras e os usados.");
        }
        List<Object> params = new ArrayList<>();
        params.add(competencia);
        params.addAll(estados);
        return escrita.jdbc().sql("SELECT numero FROM numero WHERE competencia = ? AND estado IN ("
                + String.join(",", estados.stream().map(x -> "?").toList()) + ") ORDER BY ordem").params(params)
                .query(String.class).list();
    }
}
