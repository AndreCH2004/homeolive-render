package com.homeolive.acceso;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class CabecerasSeguridadFiltroTest {

    @Test
    void aplicaLasCabecerasYPermiteLasFuentesDelSitio() throws Exception {
        var respuesta = filtrar("local", true);
        assertThat(respuesta.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(respuesta.getHeader("Referrer-Policy")).isEqualTo("same-origin");
        assertThat(respuesta.getHeader("X-Frame-Options")).isEqualTo("DENY");
        assertThat(respuesta.getHeader("Content-Security-Policy"))
                .contains("frame-ancestors 'none'", "script-src 'self'", "form-action 'self'",
                        "https://fonts.googleapis.com", "https://fonts.gstatic.com")
                .doesNotContain("unsafe-inline", "unsafe-eval");
        assertThat(respuesta.getHeader("Strict-Transport-Security")).isNull();
    }

    @Test
    void hstsSoloSeEnviaEnProduccionConHttps() throws Exception {
        assertThat(filtrar("prod", true).getHeader("Strict-Transport-Security"))
                .isEqualTo("max-age=31536000");
        assertThat(filtrar("prod", false).getHeader("Strict-Transport-Security")).isNull();
    }

    private MockHttpServletResponse filtrar(String perfil, boolean https) throws Exception {
        var entorno = new MockEnvironment();
        entorno.setActiveProfiles(perfil);
        var solicitud = new MockHttpServletRequest();
        solicitud.setSecure(https);
        var respuesta = new MockHttpServletResponse();
        new CabecerasSeguridadFiltro(entorno).doFilter(solicitud, respuesta, new MockFilterChain());
        return respuesta;
    }
}
