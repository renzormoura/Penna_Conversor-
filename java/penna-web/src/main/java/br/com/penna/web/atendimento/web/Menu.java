package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.servicos.Acesso;
import java.util.List;

/** Os itens do menu lateral do Atendimento, conforme o perfil. Cada fase nova acrescenta os seus. */
final class Menu {

    /** Um item: chave (para marcar o ativo), texto, endereço e ícone do Bootstrap Icons. */
    record Item(String chave, String rotulo, String url, String icone) {
    }

    private Menu() {
    }

    static List<Item> para(Acesso acesso, java.util.Optional<br.com.penna.web.atendimento.dados.SetoresRepo.Setor> setor) {
        List<Item> itens = new java.util.ArrayList<>(List.of(new Item("inicio", "Início", "/atendimento", "bi-house"),
                new Item("agenda", "Agenda", "/atendimento/agenda", "bi-calendar3"),
                new Item("fila", "Fila de espera", "/atendimento/fila", "bi-hourglass-split")));
        if (!acesso.somenteLeitura()) {
            itens.add(new Item("encaminhamento", "Novo encaminhamento", "/atendimento/encaminhamentos/novo",
                    "bi-file-earmark-plus"));
        }
        itens.add(new Item("pacientes", "Pacientes", "/atendimento/pacientes", "bi-people"));
        if (setor.map(s -> "ci".equals(s.slug())).orElse(false)) {
            itens.add(new Item("rota", "Rota", "/atendimento/rota", "bi-truck"));
        }
        itens.add(new Item("dashboard", "Dashboard", "/atendimento/dashboard", "bi-bar-chart-line"));
        itens.add(new Item("relatorios", "Relatórios", "/atendimento/relatorios", "bi-file-earmark-pdf"));
        itens.add(new Item("recebidos", "Faturamento", "/atendimento/recebidos", "bi-receipt"));
        if (acesso.gereUsuarios() || (acesso.coordena() && setor.map(s -> !"ceof".equals(s.slug())).orElse(false))) {
            itens.add(new Item("bpa", "BPA", "/atendimento/bpa", "bi-file-earmark-medical"));
        }
        if (acesso.perfil() == br.com.penna.web.atendimento.dados.PerfisRepo.Perfil.COORDENACAO) {
            itens.add(new Item("equipe", "Equipe", "/atendimento/configuracoes?aba=equipe", "bi-person-plus"));
        }
        if (acesso.configura()) {
            itens.add(new Item("configuracoes", "Configurações", "/atendimento/configuracoes", "bi-gear"));
        }
        if (acesso.veTudo()) {
            itens.add(new Item("numeracao", "Numeração APAC", "/atendimento/numeracao", "bi-123"));
            itens.add(new Item("usuarios", "Usuários", "/atendimento/usuarios", "bi-person-badge"));
            itens.add(new Item("auditoria", "Auditoria", "/atendimento/auditoria", "bi-clipboard-check"));
        }
        itens.add(new Item("ajuda", "Ajuda", "/atendimento/ajuda", "bi-question-circle"));
        return itens;
    }
}
