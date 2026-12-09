package br.com.penna.web.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.MultipartConfigElement;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A leitura das variáveis de ambiente ({@code Configuracao.do_ambiente} e {@code provedor_do_ambiente} do Python). */
class ConfiguracaoWebTest {

    private static ConfiguracaoWeb de(Map<String, String> ambiente) {
        return ConfiguracaoWeb.doAmbiente(ambiente::get);
    }

    @Test
    void padroesDoPython() {
        ConfiguracaoWeb c = ConfiguracaoWeb.padrao();
        assertThat(c.cookieSeguro()).isTrue();
        assertThat(c.sessaoMinutos()).isEqualTo(120);
        assertThat(c.limiteEnvioMb()).isEqualTo(50);
        assertThat(c.permitirPrimeiroAcesso()).isFalse();
        assertThat(c.pastaTemp()).isEqualTo(Path.of(System.getProperty("java.io.tmpdir"), "penna_web"));
        assertThat(c.banco()).isEmpty();
        assertThat(c.limiteEnvioBytes()).isEqualTo(50L * 1024 * 1024);
    }

    @Test
    void valoresComStripESoOZeroDesligaOCookieSeguroESoOUmLigaOPrimeiroAcesso() {
        ConfiguracaoWeb c = de(Map.of("PENNA_COOKIE_SEGURO", " 0 ", "PENNA_SESSAO_MINUTOS", " 30 ",
                "PENNA_LIMITE_ENVIO_MB", "5", "PENNA_PERMITIR_PRIMEIRO_ACESSO", "1", "PENNA_TEMP", " /srv/penna/tmp "));
        assertThat(c.cookieSeguro()).isFalse();
        assertThat(c.sessaoMinutos()).isEqualTo(30);
        assertThat(c.limiteEnvioMb()).isEqualTo(5);
        assertThat(c.permitirPrimeiroAcesso()).isTrue();
        assertThat(c.pastaTemp()).isEqualTo(Path.of("/srv/penna/tmp"));
        assertThat(de(Map.of("PENNA_COOKIE_SEGURO", "false")).cookieSeguro()).as("só 0 desliga").isTrue();
        assertThat(de(Map.of("PENNA_PERMITIR_PRIMEIRO_ACESSO", "true")).permitirPrimeiroAcesso()).isFalse();
    }

    @Test
    void numeroInvalidoImpedeAPartida() {
        assertThatThrownBy(() -> de(Map.of("PENNA_SESSAO_MINUTOS", "duas horas")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("PENNA_SESSAO_MINUTOS");
    }

    @Test
    void semBancoAMensagemDoPython() {
        assertThatThrownBy(() -> ConfiguracaoWeb.padrao().exigirBanco())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Defina PENNA_DATABASE_URL (postgresql://...) para o banco do Penna Web.");
        assertThat(de(Map.of("PENNA_DATABASE_URL", "   ")).banco()).isEmpty();
    }

    @Test
    void urlDoPythonViraJdbc() {
        ConfiguracaoWeb.UrlDoBanco u = de(Map.of("PENNA_DATABASE_URL", "postgresql://penna:s3nh%40forte@db:5432/penna"))
                .exigirBanco();
        assertThat(u.jdbc()).isEqualTo("jdbc:postgresql://db:5432/penna");
        assertThat(u.usuario()).isEqualTo("penna");
        assertThat(u.senha()).isEqualTo("s3nh@forte");
        assertThat(u.toString()).doesNotContain("s3nh");

        ConfiguracaoWeb.UrlDoBanco semPorta = ConfiguracaoWeb.UrlDoBanco.de(
                "postgres://usuario@localhost/banco?options=-csearch_path%3Dpublic");
        assertThat(semPorta.jdbc()).isEqualTo("jdbc:postgresql://localhost/banco?options=-csearch_path%3Dpublic");
        assertThat(semPorta.usuario()).isEqualTo("usuario");
        assertThat(semPorta.senha()).isNull();
        assertThat(ConfiguracaoWeb.UrlDoBanco.de("postgresql://u:a+b@h/b").senha()).as("+ não vira espaço").isEqualTo("a+b");
    }

    @Test
    void urlInvalidaRecusadaSemMostrarASenha() {
        for (String url : new String[] {"mysql://u:segredo@h/b", "isto não é url", "postgresql:/sem-host"}) {
            assertThatThrownBy(() -> ConfiguracaoWeb.UrlDoBanco.de(url)).as(url)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("PENNA_DATABASE_URL")
                    .hasMessageNotContaining("segredo");
        }
    }

    @Test
    void multipartComFolgaSobreOLimite() {
        MultipartConfigElement m = de(Map.of("PENNA_LIMITE_ENVIO_MB", "2")).multipart();
        long mega = 1024L * 1024L;
        assertThat(m.getMaxFileSize()).isEqualTo(3 * mega);
        assertThat(m.getMaxRequestSize()).isEqualTo(4 * mega);
    }
}
