package com.homeolive.controlador;

import com.homeolive.acceso.Rol;
import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.controlador.PruebaIntegracion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.resource.ResourceUrlProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static com.homeolive.controlador.PeticionesConCsrf.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LoginTest extends PruebaIntegracion {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ResourceUrlProvider recursos;
    @Value("${homeolive.pruebas.password}") private String clavePrueba;

    @Test
    void laPantallaDeLoginPideUsuarioYContrasenaSinElegirRol() throws Exception {
        mvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Referrer-Policy", "same-origin"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().doesNotExist("Strict-Transport-Security"))
                .andExpect(content().string(containsString("name=\"usuario\"")))
                .andExpect(content().string(containsString("name=\"clave\"")))
                .andExpect(content().string(not(containsString("name=\"rol\""))))
                .andExpect(content().string(not(containsString("recaptcha"))))
                .andExpect(content().string(not(matchesPattern(
                        "(?is).*<script\\b[^>]*\\bsrc\\s*=\\s*['\"][^'\"]*google[^'\"]*['\"][^>]*>.*"))));
    }

    @Test
    void losRecursosVersionadosYLasImagenesTienenCachePublicaConPlazosDistintos() throws Exception {
        for (String ruta : new String[]{"/css/homeolive.css", "/js/app.js"}) {
            String versionada = recursos.getForLookupPath(ruta);
            assertThat(versionada).isNotNull().isNotEqualTo(ruta);
            mvc.perform(get(versionada)).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "max-age=31536000, public"));
        }
        mvc.perform(get("/img/curenci-logo.jpg")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=604800, public"));
    }

    @Test
    void unaCuentaConCoste12SeRecifraAlEntrarSinCerrarSesionesNiCambiarLaClave() throws Exception {
        String coste12 = new BCryptPasswordEncoder(12).encode(clavePrueba);
        jdbc.update("UPDATE usuario SET password = ? WHERE username = 'gestor'", coste12);
        long version = jdbc.queryForObject("SELECT version_sesion FROM usuario WHERE username = 'gestor'", Long.class);

        mvc.perform(post("/login").param("usuario", "gestor").param("clave", clavePrueba))
                .andExpect(redirectedUrl("/inicio"));

        String guardado = jdbc.queryForObject("SELECT password FROM usuario WHERE username = 'gestor'", String.class);
        assertThat(guardado).startsWith("$2a$10$").isNotEqualTo(coste12);
        assertThat(jdbc.queryForObject("SELECT version_sesion FROM usuario WHERE username = 'gestor'", Long.class))
                .isEqualTo(version);
        // La misma contraseña sigue funcionando y ya no se vuelve a recifrar.
        mvc.perform(post("/login").param("usuario", "gestor").param("clave", clavePrueba))
                .andExpect(redirectedUrl("/inicio"));
        assertThat(jdbc.queryForObject("SELECT password FROM usuario WHERE username = 'gestor'", String.class))
                .isEqualTo(guardado);
    }

    @Test
    void conCredencialesCorrectasEntraConElRolDeSuCuenta() throws Exception {
        MvcResult r = mvc.perform(post("/login").param("usuario", "gestor").param("clave", clavePrueba))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/inicio"))
                .andReturn();
        UsuarioSesion usuario = UsuarioSesion.de(r.getRequest().getSession(false));
        assertThat(usuario.rol()).isEqualTo(Rol.GESTOR_ENVIOS);
        assertThat(usuario.nombre()).isEqualTo("Gestor de Prueba");
    }

    @Test
    void tambienSePuedeEntrarConElCorreo() throws Exception {
        mvc.perform(post("/login").param("usuario", "ADMIN@example.test").param("clave", clavePrueba))
                .andExpect(redirectedUrl("/inicio"));
    }

    @Test
    void conClaveIncorrectaNoEntraYElMensajeNoRevelaQueFallo() throws Exception {
        MvcResult r = mvc.perform(post("/login").param("usuario", "admin").param("clave", "incorrecta"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Usuario o contraseña incorrectos")))
                .andReturn();
        assertThat(UsuarioSesion.de(r.getRequest().getSession(false))).isNull();

        mvc.perform(post("/login").param("usuario", "no.existe").param("clave", clavePrueba))
                .andExpect(content().string(containsString("Usuario o contraseña incorrectos")));
    }

    @Test
    void tras5FallosSeBloqueaElUsuario() throws Exception {
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/login").param("usuario", "intruso").param("clave", "x" + i));
        }
        mvc.perform(post("/login").param("usuario", "intruso").param("clave", "otra"))
                .andExpect(content().string(containsString("Demasiados intentos")));
    }

    @Test
    void lasContrasenasSeGuardanConHashBcrypt() {
        java.util.List<String> claves = jdbc.queryForList("SELECT password FROM usuario", String.class);
        assertThat(claves).hasSize(5).allSatisfy(c -> assertThat(c).startsWith("$2").isNotEqualTo(clavePrueba));
    }

    @Test
    void alCerrarSesionYaNoSePuedeEntrarALasVistas() throws Exception {
        MockHttpSession sesion = entrarComo(Rol.ADMINISTRADOR);
        mvc.perform(get("/admin-clientes").session(sesion)).andExpect(status().isOk());
        mvc.perform(get("/logout").session(sesion)).andExpect(redirectedUrl("/inicio"));
        mvc.perform(get("/admin-clientes").session(sesion)).andExpect(status().isOk());
        mvc.perform(post("/logout").session(sesion)).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/admin-clientes").session(sesion)).andExpect(redirectedUrl("/login"));
    }

    @Test
    void sinSesionTodoRedirigeAlLogin() throws Exception {
        mvc.perform(get("/inicio")).andExpect(redirectedUrl("/login"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/admin-clientes").param("nombre", "X")).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl("/login?expirada"));
        mvc.perform(post("/admin-clientes").param("nombre", "X")).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/catalogo")).andExpect(redirectedUrl("/login"));
    }
}
