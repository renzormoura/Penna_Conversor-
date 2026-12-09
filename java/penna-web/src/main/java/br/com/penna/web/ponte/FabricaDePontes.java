package br.com.penna.web.ponte;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Cria a ponte de uma sessão nova. A camada HTTP recebe uma fábrica; os testes dela usam uma ponte de mentira. */
@FunctionalInterface
public interface FabricaDePontes {

    /**
     * @param pastaDaSessao a pasta temporária da sessão (os envios e as saídas ficam debaixo dela)
     * @param errosDeLogin {@code login → instantes (segundos monotônicos) dos erros}: compartilhado entre as sessões,
     *     porque a trava de senha errada vale para todas
     */
    PonteDaSessao nova(Path pastaDaSessao, Map<String, List<Double>> errosDeLogin);
}
