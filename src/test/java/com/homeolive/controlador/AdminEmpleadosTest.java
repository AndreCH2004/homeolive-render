package com.homeolive.controlador;

import com.homeolive.acceso.Rol;
import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.cuenta.CuentaServicio;
import com.homeolive.dao.UsuarioDao;
import com.homeolive.modelo.EmpleadoModelo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static com.homeolive.controlador.PeticionesConCsrf.post;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AdminEmpleadosTest extends PruebaIntegracion {

    private static final String RUTA = "/admin-empleados";
    private static final String CLAVE = "Clave-inicial-123";
    private static final String DNI = "61000001";
    private static final String ROL_VENDEDOR = "vendedor";
    @Autowired private EmpleadoModelo empleados;
    @Autowired private UsuarioDao usuarios;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder encoder;
    @Autowired private CuentaServicio cuentas;
    @Value("${homeolive.pruebas.password}") private String clavePrueba;

    @Test
    void creaListaEditaDesactivaYReactivaConAuditoria() throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        crear(admin, ROL_VENDEDOR);
        var ficha = fichaNueva();
        assertThat(ficha.cargo()).isEqualTo(ROL_VENDEDOR);
        assertThat(ficha.rol()).isEqualTo(Rol.VENDEDOR);
        assertThat(ficha.correo()).isEqualTo("sara@example.test");
        assertThat(ficha.telefono()).isEqualTo("955 111 222");
        assertThat(ficha.activo()).isTrue();
        var creada = usuarios.buscarPorUsernameOCorreo("sara").orElseThrow();
        assertThat(encoder.matches(CLAVE, creada.passwordHash())).isTrue();

        mvc.perform(get(RUTA).session(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Sara Pérez")))
                .andExpect(content().string(containsString("sara@example.test")));
        mvc.perform(datos(RUTA + "/" + ficha.id() + "/editar", admin, " Sara.Nueva ", " Nuevo@Example.Test ",
                "agente_finanzas", ROL_VENDEDOR)).andExpect(flash().attributeExists("mensaje"));
        var editada = fichaNueva();
        assertThat(editada.username()).isEqualTo("sara.nueva");
        assertThat(editada.correo()).isEqualTo("nuevo@example.test");
        assertThat(editada.rol()).as("el rol enviado se ignora").isEqualTo(Rol.VENDEDOR);
        assertThat(editada.cargo()).isEqualTo(ROL_VENDEDOR);
        assertThat(version(ficha.idUsuario())).isEqualTo(1);

        estado(admin, ficha.id(), false);
        assertThat(fichaNueva().empleadoActivo()).isFalse();
        assertThat(fichaNueva().usuarioActivo()).isFalse();
        estado(admin, ficha.id(), true);
        assertThat(fichaNueva().activo()).isTrue();
        assertThat(version(ficha.idUsuario())).isEqualTo(2);
        assertThat(usuarios.buscarPorUsernameOCorreo("sara.nueva").orElseThrow().passwordHash())
                .isEqualTo(creada.passwordHash());
        assertThat(jdbc.queryForList("SELECT accion FROM auditoria_empleado WHERE id_empleado = ? AND id_actor = ? ORDER BY id",
                String.class, ficha.id(), UsuarioSesion.de(admin).idUsuario()))
                .containsExactly("CREAR", "EDITAR", "DESACTIVAR", "ACTIVAR");
    }

    @ParameterizedTest
    @ValueSource(strings = {"corta", "ááááááááááááááááááááááááááááááááááááá"})
    void rechazaClavesFueraDelLimite(String clave) throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        mvc.perform(datos(RUTA, admin, "sara", "sara@example.test", "", ROL_VENDEDOR).param("clave", clave))
                .andExpect(flash().attribute("error", containsString("72 bytes")));
        assertThat(empleados.listar()).noneMatch(f -> f.dni().equals(DNI));
    }

    @Test
    void rechazaIdentificadoresCruzadosNormalizadosYDatosInvalidos() throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        var vendedor = usuarios.buscarPorUsernameOCorreo("vendedor").orElseThrow();
        for (String username : new String[]{" VENDEDOR ", " " + vendedor.correo().toUpperCase(java.util.Locale.ROOT) + " "}) {
            mvc.perform(datos(RUTA, admin, username, "sara@example.test", "", ROL_VENDEDOR).param("clave", CLAVE))
                    .andExpect(flash().attribute("error", containsString("otra cuenta")));
        }
        jdbc.update("UPDATE usuario SET username = 'alias@example.test' WHERE id_usuario = ?", vendedor.id());
        mvc.perform(datos(RUTA, admin, "sara", " ALIAS@example.test ", "", ROL_VENDEDOR).param("clave", CLAVE))
                .andExpect(flash().attribute("error", containsString("otra cuenta")));
        mvc.perform(datos(RUTA, admin, "sara", "inválido", "", ROL_VENDEDOR).param("clave", CLAVE))
                .andExpect(flash().attribute("error", containsString("correo válido")));
        mvc.perform(datos(RUTA, admin, "sara", "sara@example.test", "administrador", "inventado").param("clave", CLAVE))
                .andExpect(flash().attribute("error", containsString("cargo válido")));
        mvc.perform(datos(RUTA, admin, "sara", "sara@example.test", "administrador", "").param("clave", CLAVE))
                .andExpect(flash().attribute("error", containsString("cargo válido")));
        assertThat(empleados.listar()).noneMatch(f -> f.dni().equals(DNI));
    }

    @Test
    void conservaAlUltimoAdministradorYProtegeLaCuentaPropiaAunqueHayaOtro() throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        long id = UsuarioSesion.de(admin).idEmpleado();
        mvc.perform(post(RUTA + "/" + id + "/estado").session(admin).param("activo", "false"))
                .andExpect(flash().attribute("error", containsString("al menos un administrador")));
        var ficha = empleados.listar().stream().filter(f -> f.id() == id).findFirst().orElseThrow();
        mvc.perform(edicionAdministrador(admin, ficha)).andExpect(flash().attributeExists("mensaje"));
        assertThat(empleados.listar().stream().filter(f -> f.id() == id).findFirst().orElseThrow().rol())
                .as("intentar enviar otro rol no lo cambia").isEqualTo(Rol.ADMINISTRADOR);
        crear(admin, "administracion");
        assertThat(fichaNueva().cargo()).isEqualTo("administracion");
        assertThat(fichaNueva().rol()).isEqualTo(Rol.ADMINISTRADOR);
        mvc.perform(post(RUTA + "/" + id + "/estado").session(admin).param("activo", "false"))
                .andExpect(flash().attribute("error", containsString("propia cuenta")));
        assertThat(version(ficha.idUsuario())).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"estado", "correo", "username"})
    void revocaLaSesionYLosCodigosAlCambiarCredencialesODesactivar(String cambio) throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        crear(admin, ROL_VENDEDOR);
        var ficha = fichaNueva();
        var usuario = iniciarSesion("sara", CLAVE);
        jdbc.update("""
                INSERT INTO otp_desafio (id_usuario, proposito, correo_destino, codigo_hmac,
                    version_credenciales, creado_en, vence_en, max_intentos)
                VALUES (?, 'RECUPERAR_CLAVE', ?, 'hmac', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 5)
                """, ficha.idUsuario(), ficha.correo());
        jdbc.update("""
                INSERT INTO autorizacion_clave (id_usuario, token_hash, correo, version_credenciales, creado_en, vence_en)
                VALUES (?, 'token', ?, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, ficha.idUsuario(), ficha.correo());

        if (cambio.equals("estado")) {
            estado(admin, ficha.id(), false);
        } else {
            mvc.perform(datos(RUTA + "/" + ficha.id() + "/editar", admin,
                            cambio.equals("username") ? "sara.nueva" : "sara",
                            cambio.equals("correo") ? "sara.nueva@example.test" : ficha.correo(),
                            ROL_VENDEDOR, ROL_VENDEDOR))
                    .andExpect(flash().attributeExists("mensaje"));
        }
        assertThat(version(ficha.idUsuario())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT invalidado_en IS NOT NULL FROM otp_desafio WHERE id_usuario = ?",
                Boolean.class, ficha.idUsuario())).isTrue();
        assertThat(jdbc.queryForObject("SELECT usado_en IS NOT NULL FROM autorizacion_clave WHERE id_usuario = ?",
                Boolean.class, ficha.idUsuario())).isTrue();
        mvc.perform(get("/inicio").session(usuario)).andExpect(redirectedUrl("/login"));
        assertThat(usuario.isInvalid()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"usuario", "empleado"})
    void ambasBanderasProtegenLoginSesionYCuenta(String tabla) throws Exception {
        var sesion = entrarComo(Rol.VENDEDOR);
        var vendedor = UsuarioSesion.de(sesion);
        var cuenta = usuarios.buscarPorUsernameOCorreo(vendedor.username()).orElseThrow();
        jdbc.update("UPDATE usuario SET correo_verificado_en = CURRENT_TIMESTAMP WHERE id_usuario = ?", cuenta.id());
        if (tabla.equals("usuario")) {
            jdbc.update("UPDATE usuario SET activo = FALSE WHERE id_usuario = ?", cuenta.id());
        } else {
            jdbc.update("UPDATE empleado SET activo = FALSE WHERE id_empleado = ?", cuenta.idEmpleado());
        }
        assertThat(cuentas.estado(vendedor)).isNull();
        assertThat(cuentas.cambiarClave(vendedor, clavePrueba, CLAVE, CLAVE).error()).isNotNull();
        cuentas.emitirRecuperacion(cuenta.correo());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM otp_desafio WHERE id_usuario = ?", Integer.class, cuenta.id()))
                .isZero();
        assertThat(cuentas.confirmarRecuperacion(cuenta.correo(), "123456", "192.0.2.16")).isNull();
        mvc.perform(post("/login").param("usuario", vendedor.username()).param("clave", clavePrueba))
                .andExpect(status().isOk()).andExpect(content().string(containsString("incorrectos")));
        mvc.perform(get("/mi-cuenta").session(sesion)).andExpect(redirectedUrl("/login"));
    }

    @ParameterizedTest
    @EnumSource(value = Rol.class, names = "ADMINISTRADOR", mode = EnumSource.Mode.EXCLUDE)
    void prohibeGetYPostDeTodasLasRutasAOtrosRoles(Rol rol) throws Exception {
        var sesion = entrarComo(rol);
        for (String ruta : rutas()) {
            mvc.perform(get(ruta).session(sesion)).andExpect(status().isForbidden());
            mvc.perform(post(ruta).session(sesion)).andExpect(status().isForbidden());
        }
    }

    @Test
    void exigeCsrfEnCadaEscritura() throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        for (String ruta : rutas()) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(ruta).session(admin))
                    .andExpect(status().isForbidden());
        }
    }

    private String[] rutas() {
        return new String[]{RUTA, RUTA + "/1/editar", RUTA + "/1/estado"};
    }

    private MockHttpServletRequestBuilder edicionAdministrador(MockHttpSession admin, EmpleadoModelo.Ficha ficha) {
        return post(RUTA + "/" + ficha.id() + "/editar").session(admin).param("nombre", ficha.nombre())
                .param("dni", ficha.dni()).param("cargo", ficha.cargo()).param("username", ficha.username())
                .param("correo", ficha.correo()).param("rol", ROL_VENDEDOR);
    }

    private MockHttpServletRequestBuilder datos(String ruta, MockHttpSession admin, String usuario, String correo,
                                                String rol, String cargo) {
        return post(ruta).session(admin).param("nombre", "Sara Pérez").param("dni", DNI).param("telefono", "955111222")
                .param("username", usuario).param("correo", correo).param("rol", rol).param("cargo", cargo);
    }

    private void crear(MockHttpSession admin, String cargo) throws Exception {
        mvc.perform(datos(RUTA, admin, " Sara ", " Sara@Example.Test ", "", cargo).param("clave", CLAVE))
                .andExpect(redirectedUrl(RUTA)).andExpect(flash().attributeExists("mensaje"));
    }

    private void estado(MockHttpSession admin, long id, boolean activo) throws Exception {
        mvc.perform(post(RUTA + "/" + id + "/estado").session(admin).param("activo", Boolean.toString(activo)))
                .andExpect(flash().attributeExists("mensaje"));
    }

    private EmpleadoModelo.Ficha fichaNueva() {
        return empleados.listar().stream().filter(f -> f.dni().equals(DNI)).findFirst().orElseThrow();
    }

    private long version(long id) {
        return jdbc.queryForObject("SELECT version_sesion FROM usuario WHERE id_usuario = ?", Long.class, id);
    }

    private MockHttpSession iniciarSesion(String username, String clave) throws Exception {
        return (MockHttpSession) mvc.perform(post("/login").param("usuario", username).param("clave", clave))
                .andExpect(redirectedUrl("/inicio")).andReturn().getRequest().getSession(false);
    }
}
