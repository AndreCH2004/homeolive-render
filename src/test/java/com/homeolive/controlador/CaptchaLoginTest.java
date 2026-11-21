package com.homeolive.controlador;

import com.homeolive.acceso.CaptchaServicio;
import com.homeolive.acceso.Rol;
import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.modelo.AutenticacionModelo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * reCAPTCHA en el login. Solo se carga la capa web (AuthController + plantilla login.html) con el captcha y
 * la autenticación simulados, así que no se llama a Google ni se toca la base de datos.
 */
@WebMvcTest(AuthController.class)
class CaptchaLoginTest {

    @Autowired private MockMvc mvc;
    @MockitoBean private AutenticacionModelo autenticacion;
    @MockitoBean private CaptchaServicio captcha;

    @BeforeEach
    void preparar() {
        when(captcha.activo()).thenReturn(true);
        when(captcha.claveSitio()).thenReturn("clave-de-sitio-123");
    }

    @Test
    void conCaptchaActivoElLoginMuestraElWidgetConLaClaveDelSitio() throws Exception {
        mvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("g-recaptcha")))
                .andExpect(content().string(containsString("data-sitekey=\"clave-de-sitio-123\"")))
                .andExpect(content().string(containsString("recaptcha/api.js")));
    }

    @Test
    void sinCaptchaActivoElLoginNoCargaNadaDeGoogle() throws Exception {
        when(captcha.activo()).thenReturn(false);
        when(captcha.claveSitio()).thenReturn("");
        mvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("g-recaptcha"))))
                .andExpect(content().string(not(containsString("recaptcha/api.js"))));
    }

    @Test
    void conCaptchaIncorrectoNoSeIntentaAutenticarYSeConservaElUsuario() throws Exception {
        when(captcha.verificar(anyString(), any())).thenReturn(false);
        mvc.perform(post("/login").param("usuario", "HomeoGer").param("clave", "x"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("no eres un robot")))
                .andExpect(content().string(containsString("g-recaptcha")))
                .andExpect(content().string(containsString("value=\"HomeoGer\"")));
        verify(autenticacion, never()).autenticar(anyString(), anyString());
    }

    @Test
    void conCaptchaCorrectoSigueElLoginNormal() throws Exception {
        when(captcha.verificar(eq("token-valido"), any())).thenReturn(true);
        when(autenticacion.autenticar("HomeoGer", "clave"))
                .thenReturn(new UsuarioSesion(1, 1, "Gerhard Hernandez", "HomeoGer", Rol.ADMINISTRADOR));
        mvc.perform(post("/login").param("usuario", "HomeoGer").param("clave", "clave")
                        .param("g-recaptcha-response", "token-valido"))
                .andExpect(redirectedUrl("/inicio"));
    }
}
