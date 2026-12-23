package br.com.penna.web.servicos;

/** Quem entrou: perfil e setor definem o que ele vê (D-35). */
public record Usuario(int id, String login, String nome, String perfil, String setor) {

    /** O digitador vê só o próprio setor. */
    /** O "setor" no Penna de quem só usa o Atendimento (fisioterapia, CI): não tem fichas APAC. */
    public static final String SO_ATENDIMENTO = "ATENDIMENTO";

    public boolean semPenna() {
        return perfil.equals("digitador") && setor.equals(SO_ATENDIMENTO);
    }

    public boolean veTodosOsSetores() {
        return perfil.equals("analista") || perfil.equals("administrador");
    }

    public boolean administra() {
        return perfil.equals("administrador");
    }

    public boolean reabreFichas() {
        return perfil.equals("analista") || perfil.equals("administrador");
    }

    /** O master só recebe os totais: nunca vê ficha, paciente nem setor. */
    public boolean somenteTotais() {
        return perfil.equals("master");
    }
}
