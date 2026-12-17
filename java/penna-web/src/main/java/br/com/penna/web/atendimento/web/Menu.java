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

    static List<Item> para(Acesso acesso) {
        List<Item> itens = new java.util.ArrayList<>(List.of(new Item("inicio", "Início", "/atendimento", "bi-house"),
                new Item("agenda", "Agenda", "/atendimento/agenda", "bi-calendar3"),
                new Item("fila", "Fila de espera", "/atendimento/fila", "bi-hourglass-split"),
                new Item("encaminhamento", "Novo encaminhamento", "/atendimento/encaminhamentos/novo", "bi-file-earmark-plus"),
                new Item("pacientes", "Pacientes", "/atendimento/pacientes", "bi-people")));
        itens.add(new Item("dashboard", "Dashboard", "/atendimento/dashboard", "bi-bar-chart-line"));
        itens.add(new Item("relatorios", "Relatórios", "/atendimento/relatorios", "bi-file-earmark-pdf"));
        if (acesso.coordena()) {
            itens.add(new Item("configuracoes", "Configurações", "/atendimento/configuracoes", "bi-gear"));
            itens.add(new Item("auditoria", "Auditoria", "/atendimento/auditoria", "bi-clipboard-check"));
            itens.add(new Item("recebidos", "Atendimentos recebidos", "/atendimento/recebidos", "bi-receipt"));
        }
        itens.add(new Item("ajuda", "Ajuda", "/atendimento/ajuda", "bi-question-circle"));
        return itens;
    }
}
