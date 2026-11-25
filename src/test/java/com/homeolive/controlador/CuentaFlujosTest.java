package com.homeolive.controlador;

import com.homeolive.acceso.CsrfFiltro;
import com.homeolive.acceso.Rol;
import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.acceso.Vista;
import com.homeolive.correo.MensajeCorreo;
import com.homeolive.correo.ResultadoEnvio;
import com.homeolive.correo.ServicioCorreo;
import com.homeolive.cuenta.CuentaServicio;
import com.homeolive.dao.UsuarioDao;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.MvcResult;

import static com.homeolive.controlador.PeticionesConCsrf.post;
import static com.homeolive.cuenta.CuentaServicio.Proposito.VERIFICAR_CORREO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:flujos_cuenta;DB_CLOSE_DELAY=-1",
        "homeolive.demo.datos=false", "homeolive.otp.max-intentos=3"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class CuentaFlujosTest {

    private static final String CLAVE = "prueba-cuenta";
    private static final String NUEVA = "otra-clave-de-prueba";
    private static final String CUENTA = "/mi-cuenta";
    private static final String RECUPERAR = "/recuperar-clave";
    private static final String VERIFICAR = CUENTA + "/verificar";
    private static final String CAMBIO = CUENTA + "/correo";
    private static final Pattern CODIGO = Pattern.compile("Código: ([0-9]{6})");

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UsuarioDao usuarios;
    @Autowired private PasswordEncoder encoder;
    @Autowired private CuentaServicio cuentas;
    @Autowired private RelojPrueba reloj;
    @Autowired private com.homeolive.cuenta.LimpiezaCuenta limpieza;
    @MockitoBean private ServicioCorreo correo;
    @Value("${homeolive.demo.password}") private String claveDemo;

    private final BlockingQueue<MensajeCorreo> enviados = new LinkedBlockingQueue<>();
    private Cuenta prueba;
    private Cuenta otra;
    private String ip;

    @BeforeEach
    void preparar() {
        prueba = crearCuenta();
        otra = crearCuenta();
        ip = "192.0.2." + (prueba.id() % 250 + 1);
        when(correo.enviar(any())).thenAnswer(llamada -> {
            enviados.add(llamada.getArgument(0));
            return new ResultadoEnvio(true, "simulado");
        });
    }

    @AfterEach
    void limpiarCuentasCreadasParaLaPrueba() {
        for (Cuenta cuenta : new Cuenta[]{prueba, otra}) {
            if (cuenta == null) {
                continue;
            }
            jdbc.update("DELETE FROM autorizacion_clave WHERE id_usuario = ?", cuenta.id());
            jdbc.update("DELETE FROM otp_desafio WHERE id_usuario = ?", cuenta.id());
            jdbc.update("DELETE FROM limite_solicitud WHERE clave = ?", "otp:usuario:" + cuenta.id());
            jdbc.update("DELETE FROM usuario WHERE id_usuario = ?", cuenta.id());
            jdbc.update("DELETE FROM empleado WHERE id_empleado = ?", cuenta.empleado());
        }
    }

    @Test
    void verificaTrasUnErrorYElCodigoNoSePuedeReutilizar() throws Exception {
        MockHttpSession sesion = entrar(prueba.usuario(), CLAVE);
        mvc.perform(get(CUENTA).session(sesion)).andExpect(content().string(containsString("Sin verificar")));
        String codigo = emitirVerificacion(sesion);
        mvc.perform(get(CUENTA).session(sesion)).andExpect(content().string(containsString("Verificación pendiente")))
                .andExpect(content().string(containsString("Código de 6 dígitos")))
                .andExpect(content().string(containsString("autocomplete=\"one-time-code\"")));
        confirmar(VERIFICAR, sesion, incorrecto(codigo)).andExpect(flash().attributeExists("error"));
        confirmar(VERIFICAR, sesion, codigo).andExpect(flash().attributeExists("exito"));
        confirmar(VERIFICAR, sesion, codigo).andExpect(flash().attributeExists("error"));
        mvc.perform(get(CUENTA).session(sesion)).andExpect(content().string(containsString("Verificado")));
    }

    @Test
    void elTopeDeIntentosPersisteEntrePeticiones() throws Exception {
        MockHttpSession sesion = entrar(prueba.usuario(), CLAVE);
        String codigo = emitirVerificacion(sesion);
        for (int i = 0; i < 3; i++) {
            confirmar(VERIFICAR, sesion, incorrecto(codigo)).andExpect(flash().attributeExists("error"));
        }
        confirmar(VERIFICAR, sesion, codigo).andExpect(flash().attributeExists("error"));
        assertThat(jdbc.queryForObject("SELECT intentos FROM otp_desafio WHERE id_usuario = ?", Integer.class, prueba.id()))
                .isEqualTo(3);
    }

    @Test
    void elCodigoVenceYElReenvioTieneEspera() throws Exception {
        MockHttpSession sesion = entrar(prueba.usuario(), CLAVE);
        String codigo = emitirVerificacion(sesion);
        mvc.perform(post(VERIFICAR + "/enviar").session(sesion))
                .andExpect(flash().attribute("error", containsString("60 segundos")));
        reloj.avanzar(60);
        String reemplazo = emitirVerificacion(sesion);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM otp_desafio WHERE id_usuario = ? AND invalidado_en IS NOT NULL
                """, Integer.class, prueba.id())).isEqualTo(1);
        reloj.avanzar(300);
        confirmar(VERIFICAR, sesion, reemplazo).andExpect(flash().attributeExists("error"));
        assertThat(codigo).matches("[0-9]{6}");
    }

    @Test
    void elPropositoYLaCuentaSeAislan() throws Exception {
        MockHttpSession sesion = entrar(prueba.usuario(), CLAVE);
        String codigo = emitirVerificacion(sesion);
        confirmar(CAMBIO, sesion, codigo).andExpect(flash().attributeExists("error"));
        MockHttpSession ajena = entrar(otra.usuario(), CLAVE);
        mvc.perform(post(VERIFICAR + "/confirmar").session(ajena).param("idUsuario", Long.toString(prueba.id()))
                        .param("codigo", codigo))
                .andExpect(flash().attributeExists("error"));
        confirmar(VERIFICAR, sesion, codigo).andExpect(flash().attributeExists("exito"));
        assertThat(verificacion(otra)).isNull();
    }

    @Test
    void rechazaUnCorreoDuplicadoYUnAliasDeOtraCuenta() throws Exception {
        MockHttpSession sesion = entrar(prueba.usuario(), CLAVE);
        for (String destino : new String[]{otra.correo().toUpperCase(), "  " + otra.usuario().toUpperCase() + "  "}) {
            enviarCambio(sesion, destino).andExpect(flash().attribute("error", CuentaServicio.ERROR_CORREO));
        }
        assertThat(enviados).isEmpty();
        assertThat(correoActual(prueba)).isEqualTo(prueba.correo());
    }

    @Test
    void cambiaCorreoSoloAlConfirmarYNotificaAElAnterior() throws Exception {
        MockHttpSession sesion = entrar(prueba.usuario(), CLAVE);
        String nuevo = "nuevo-" + prueba.correo();
        enviarCambio(sesion, " " + nuevo.toUpperCase() + " ").andExpect(flash().attributeExists("exito"));
        MensajeCorreo desafio = mensaje();
        assertThat(desafio.destinatario()).isEqualTo(nuevo);
        assertThat(correoActual(prueba)).isEqualTo(prueba.correo());
        confirmar(CAMBIO, sesion, codigo(desafio)).andExpect(flash().attributeExists("exito"));
        assertThat(correoActual(prueba)).isEqualTo(nuevo);
        assertThat(verificacion(prueba)).isNotNull();
        assertThat(mensaje().destinatario()).isEqualTo(prueba.correo());
        mvc.perform(get(CUENTA).session(sesion)).andExpect(status().isOk());
    }

    @Test
    void brevoFallidoMuestraErrorGenericoSinDejarElDesafioActivo() throws Exception {
        doReturn(ResultadoEnvio.fallo()).when(correo).enviar(any());
        MockHttpSession sesion = entrar(prueba.usuario(), CLAVE);
        mvc.perform(post(VERIFICAR + "/enviar").session(sesion))
                .andExpect(flash().attribute("error", containsString("No se pudo enviar el código")))
                .andExpect(flash().attributeCount(1));
        assertThat(cuentas.estado(UsuarioSesion.de(sesion)).verificacionPendiente()).isFalse();
    }

    @Test
    void inexistenteNoVerificadoYLimitadoRecibenLaMismaRespuesta() throws Exception {
        MockHttpSession sesion = anonima();
        MvcResult inexistente = solicitar(sesion, "nadie-" + prueba.correo());
        for (int i = 0; i < 6; i++) {
            MvcResult noVerificado = solicitar(sesion, prueba.correo());
            assertThat(Map.copyOf(noVerificado.getFlashMap())).isEqualTo(inexistente.getFlashMap());
        }
        assertThat(enviados.poll(350, TimeUnit.MILLISECONDS)).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM otp_desafio WHERE id_usuario = ?", Integer.class, prueba.id()))
                .isZero();
    }

    @Test
    void recuperaConElCodigoYLaAutorizacionNoSeReutiliza() throws Exception {
        MockHttpSession anterior = entrar(prueba.usuario(), CLAVE);
        MockHttpSession anonima = autorizarRecuperacion();
        String token = (String) anonima.getAttribute("recuperacion.token");
        mvc.perform(get(RECUPERAR + "/nueva").session(anonima)).andExpect(status().isOk());
        guardarClave(anonima).andExpect(redirectedUrl("/login")).andExpect(flash().attributeExists("exito"));
        assertThat(anonima.isInvalid()).isTrue();
        assertThat(cuentas.puedeRecuperar(token)).isFalse();
        assertThat(mensaje().destinatario()).isEqualTo(prueba.correo());
        mvc.perform(get(CUENTA).session(anterior)).andExpect(redirectedUrl("/login"));
        entrar(prueba.usuario(), NUEVA);
    }

    @Test
    void laAutorizacionEsObligatoriaYVence() throws Exception {
        MockHttpSession anonima = anonima();
        guardarClave(anonima).andExpect(redirectedUrl(RECUPERAR));
        mvc.perform(get(RECUPERAR + "/nueva").session(anonima)).andExpect(redirectedUrl(RECUPERAR));
        MockHttpSession autorizada = autorizarRecuperacion();
        reloj.avanzar(300);
        guardarClave(autorizada).andExpect(redirectedUrl(RECUPERAR));
        entrar(prueba.usuario(), CLAVE);
    }

    @Test
    void cambiarClaveRevocaLasOtrasSesionesYConservaLaActual() throws Exception {
        MockHttpSession vigente = entrar(prueba.usuario(), CLAVE);
        MockHttpSession obsoleta = entrar(prueba.usuario(), CLAVE);
        mvc.perform(post(CUENTA + "/clave").session(vigente).param("actual", CLAVE)
                        .param("nueva", NUEVA).param("confirmacion", NUEVA).param("idUsuario", Long.toString(otra.id())))
                .andExpect(flash().attributeExists("exito"));
        mvc.perform(get(CUENTA).session(vigente)).andExpect(status().isOk());
        mvc.perform(get(CUENTA).session(obsoleta)).andExpect(redirectedUrl("/login"));
        assertThat(obsoleta.isInvalid()).isTrue();
        entrar(prueba.usuario(), NUEVA);
        entrar(otra.usuario(), CLAVE);
    }

    @Test
    void dosConfirmacionesConcurrentesSoloConsumenUnaVez() throws Exception {
        MockHttpSession sesion = entrar(prueba.usuario(), CLAVE);
        String codigo = emitirVerificacion(sesion);
        UsuarioSesion usuario = UsuarioSesion.de(sesion);
        var preparados = new CountDownLatch(2);
        var iniciar = new CountDownLatch(1);
        var ejecutor = Executors.newFixedThreadPool(2);
        var siguiente = new java.util.concurrent.atomic.AtomicInteger();
        try {
            Callable<Boolean> confirmar = () -> {
                preparados.countDown();
                assertThat(iniciar.await(5, TimeUnit.SECONDS)).isTrue();
                String origen = "198.51.100." + (10 + siguiente.incrementAndGet());
                return cuentas.confirmarCuenta(usuario, VERIFICAR_CORREO, codigo, origen).error() == null;
            };
            var primero = ejecutor.submit(confirmar);
            var segundo = ejecutor.submit(confirmar);
            assertThat(preparados.await(5, TimeUnit.SECONDS)).isTrue();
            iniciar.countDown();
            assertThat(primero.get(5, TimeUnit.SECONDS)).isNotEqualTo(segundo.get(5, TimeUnit.SECONDS));
            assertThat(verificacion(prueba)).isNotNull();
        } finally {
            ejecutor.shutdownNow();
        }
    }

    @Test
    void miCuentaEstaDisponibleParaLosCincoRolesYNoEsUnAccesoRapido() throws Exception {
        for (Rol rol : Rol.values()) {
            assertThat(rol.accesosRapidos()).doesNotContain(Vista.MI_CUENTA);
            String usuario = switch (rol) {
                case VENDEDOR -> "vendedor";
                case AGENTE_FINANZAS -> "finanzas";
                case QUIMICO_FARMACEUTICO -> "quimico";
                case GESTOR_ENVIOS -> "gestor";
                case ADMINISTRADOR -> "admin";
            };
            mvc.perform(get(CUENTA).session(entrar(usuario, claveDemo))).andExpect(status().isOk())
                    .andExpect(content().string(containsString(rol.etiqueta())));
        }
    }

    @Test
    void csrfDeLoginSeRotaYElEncabezadoProtegeLasEscrituras() throws Exception {
        MockHttpSession anonima = anonima();
        String token = CsrfFiltro.token(anonima);
        var sinCsrf = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(RECUPERAR);
        // Sin usuario autenticado, un token ausente se trata como sesión expirada: redirige sin ejecutar nada.
        mvc.perform(sinCsrf.session(anonima).param("correo", prueba.correo()))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl(RECUPERAR + "?expirada"));
        assertThat(enviados.poll(500, TimeUnit.MILLISECONDS)).isNull();
        var login = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/login")
                        .session(anonima).header("X-CSRF-TOKEN", token).param("usuario", prueba.usuario()).param("clave", CLAVE))
                .andExpect(redirectedUrl("/inicio")).andReturn();
        var autenticada = (MockHttpSession) login.getRequest().getSession(false);
        assertThat(anonima.isInvalid()).isTrue();
        assertThat(CsrfFiltro.token(autenticada)).isNotEqualTo(token);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/logout")
                        .session(autenticada).header("X-CSRF-TOKEN", token)).andExpect(status().isForbidden());
    }

    @Test
    void loginConSesionExpiradaRedirigeConAvisoYNoAutentica() throws Exception {
        var sinToken = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/login")
                .param("usuario", prueba.usuario()).param("clave", CLAVE);
        var resultado = mvc.perform(sinToken).andExpect(status().isSeeOther())
                .andExpect(redirectedUrl("/login?expirada")).andReturn();
        var sesion = resultado.getRequest().getSession(false);
        assertThat(sesion == null || UsuarioSesion.de(sesion) == null).isTrue();
        mvc.perform(get("/login").param("expirada", ""))
                .andExpect(status().isOk()).andExpect(content().string(containsString(AuthController.MENSAJE_EXPIRADA)));
        mvc.perform(get(RECUPERAR).param("expirada", ""))
                .andExpect(status().isOk()).andExpect(content().string(containsString(AuthController.MENSAJE_EXPIRADA)));
    }

    @Test
    void laContrasenaActualSeBloqueaTrasCincoFallosSinAfectarElLogin() throws Exception {
        MockHttpSession sesion = entrar(prueba.usuario(), CLAVE);
        for (int i = 0; i < 5; i++) {
            mvc.perform(post(CUENTA + "/clave").session(sesion).param("actual", "incorrecta-" + i)
                            .param("nueva", NUEVA).param("confirmacion", NUEVA))
                    .andExpect(flash().attribute("error", "La contraseña actual es incorrecta."));
        }
        // Con la contraseña correcta sigue bloqueado, tanto para cambiar la clave como el correo.
        mvc.perform(post(CUENTA + "/clave").session(sesion).param("actual", CLAVE)
                        .param("nueva", NUEVA).param("confirmacion", NUEVA))
                .andExpect(flash().attribute("error", containsString("Demasiados intentos")));
        enviarCambio(sesion, "nuevo-" + prueba.correo()).andExpect(flash().attribute("error", containsString("Demasiados intentos")));
        assertThat(encoder.matches(CLAVE, jdbc.queryForObject(
                "SELECT password FROM usuario WHERE id_usuario = ?", String.class, prueba.id()))).isTrue();
        // El tope es propio: el inicio de sesión con la clave correcta sigue funcionando.
        entrar(prueba.usuario(), CLAVE);
        // Al vencer la ventana de 15 minutos se puede volver a intentar.
        reloj.avanzar(15 * 60 + 1);
        mvc.perform(post(CUENTA + "/clave").session(sesion).param("actual", CLAVE)
                        .param("nueva", NUEVA).param("confirmacion", NUEVA))
                .andExpect(flash().attributeExists("exito"));
    }

    @Test
    void laLimpiezaBorraSoloFilasVencidasDeLasTablasNuevas() {
        Instant ahora = reloj.instant();
        Timestamp viejo = Timestamp.from(ahora.minus(Duration.ofDays(2)));
        Timestamp vigente = Timestamp.from(ahora.plus(Duration.ofMinutes(5)));
        String sql = """
                INSERT INTO otp_desafio (id_usuario, proposito, correo_destino, codigo_hmac, version_credenciales,
                    creado_en, vence_en, max_intentos) VALUES (?, 'VERIFICAR_CORREO', ?, 'x', 0, ?, ?, 5)
                """;
        jdbc.update(sql, prueba.id(), prueba.correo(), viejo, viejo);
        jdbc.update(sql, prueba.id(), prueba.correo(), Timestamp.from(ahora), vigente);
        String claveVieja = "prueba:limpieza:" + prueba.id();
        String claveVigente = "prueba:vigente:" + prueba.id();
        jdbc.update("INSERT INTO limite_solicitud VALUES (?, ?, 3)", claveVieja, viejo);
        jdbc.update("INSERT INTO limite_solicitud VALUES (?, ?, 3)", claveVigente, Timestamp.from(ahora));
        long usuariosAntes = jdbc.queryForObject("SELECT count(*) FROM usuario", Long.class);

        limpieza.limpiar();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM otp_desafio WHERE id_usuario = ?", Integer.class, prueba.id()))
                .isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT clave FROM limite_solicitud WHERE clave IN (?, ?)", String.class,
                claveVieja, claveVigente)).containsExactly(claveVigente);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM usuario", Long.class)).isEqualTo(usuariosAntes);
        jdbc.update("DELETE FROM limite_solicitud WHERE clave = ?", claveVigente);
    }

    private Cuenta crearCuenta() {
        String sufijo = UUID.randomUUID().toString().replace("-", "");
        String dni = sufijo.substring(0, 11);
        jdbc.update("INSERT INTO empleado (dni_empleado, nombre_empleado, cargo) VALUES (?, ?, 'vendedor')",
                dni, "Persona de Prueba");
        long empleado = jdbc.queryForObject("SELECT id_empleado FROM empleado WHERE dni_empleado = ?", Long.class, dni);
        String usuario = "prueba-" + sufijo + "@a.test";
        String direccion = sufijo + "@example.test";
        long id = usuarios.insertar(usuario, direccion, encoder.encode(CLAVE), Rol.VENDEDOR, empleado);
        return new Cuenta(id, empleado, usuario, direccion);
    }

    private String correoActual(Cuenta cuenta) {
        return jdbc.queryForObject("SELECT correo_user FROM usuario WHERE id_usuario = ?", String.class, cuenta.id());
    }

    private Timestamp verificacion(Cuenta cuenta) {
        return jdbc.queryForObject("SELECT correo_verificado_en FROM usuario WHERE id_usuario = ?", Timestamp.class, cuenta.id());
    }

    private MockHttpSession anonima() throws Exception {
        return (MockHttpSession) mvc.perform(get(RECUPERAR)).andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }

    private MockHttpSession entrar(String usuario, String clave) throws Exception {
        return (MockHttpSession) mvc.perform(post("/login").param("usuario", usuario).param("clave", clave))
                .andExpect(redirectedUrl("/inicio")).andReturn().getRequest().getSession(false);
    }

    private String emitirVerificacion(MockHttpSession sesion) throws Exception {
        mvc.perform(post(VERIFICAR + "/enviar").session(sesion)).andExpect(flash().attributeExists("exito"));
        return codigo(mensaje());
    }

    private MvcResult solicitar(MockHttpSession sesion, String direccion) throws Exception {
        return mvc.perform(post(RECUPERAR).session(sesion).param("correo", direccion).with(req -> {
                    req.setRemoteAddr(ip);
                    return req;
                })).andExpect(redirectedUrl(RECUPERAR + "/codigo"))
                .andExpect(flash().attribute("exito", RecuperacionController.MENSAJE)).andReturn();
    }

    private MockHttpSession autorizarRecuperacion() throws Exception {
        jdbc.update("UPDATE usuario SET correo_verificado_en = ? WHERE id_usuario = ?", Timestamp.from(reloj.instant()), prueba.id());
        MockHttpSession sesion = anonima();
        solicitar(sesion, prueba.correo());
        mvc.perform(get(RECUPERAR + "/codigo").session(sesion)).andExpect(status().isOk());
        String codigo = codigo(mensaje());
        mvc.perform(post(RECUPERAR + "/codigo").session(sesion).param("codigo", codigo))
                .andExpect(redirectedUrl(RECUPERAR + "/nueva"));
        return sesion;
    }

    private ResultActions enviarCambio(MockHttpSession sesion, String destino) throws Exception {
        return mvc.perform(post(CAMBIO + "/enviar").session(sesion).param("actual", CLAVE).param("correo", destino));
    }

    private ResultActions confirmar(String ruta, MockHttpSession sesion, String codigo) throws Exception {
        return mvc.perform(post(ruta + "/confirmar").session(sesion).param("codigo", codigo))
                .andExpect(redirectedUrl(CUENTA));
    }

    private ResultActions guardarClave(MockHttpSession sesion) throws Exception {
        return mvc.perform(post(RECUPERAR + "/nueva").session(sesion).param("nueva", NUEVA).param("confirmacion", NUEVA));
    }

    private MensajeCorreo mensaje() throws InterruptedException {
        MensajeCorreo mensaje = enviados.poll(5, TimeUnit.SECONDS);
        assertThat(mensaje).isNotNull();
        return mensaje;
    }

    private String codigo(MensajeCorreo mensaje) {
        var resultado = CODIGO.matcher(mensaje.texto());
        assertThat(resultado.find()).isTrue();
        String codigo = resultado.group(1);
        assertThat(mensaje.html()).contains(codigo);
        return codigo;
    }

    private String incorrecto(String codigo) {
        return codigo.equals("000000") ? "000001" : "000000";
    }

    private record Cuenta(long id, long empleado, String usuario, String correo) {}

    @TestConfiguration
    static class TiempoConfig {
        @Bean
        @Primary
        RelojPrueba relojPrueba() {
            return new RelojPrueba();
        }
    }

    static class RelojPrueba extends Clock {
        private volatile Instant instante = Instant.parse("2026-01-01T00:00:00Z");

        void avanzar(long segundos) {
            instante = instante.plus(Duration.ofSeconds(segundos));
        }

        @Override public ZoneId getZone() { return ZoneId.of("America/Lima"); }
        @Override public Clock withZone(ZoneId zona) { return Clock.fixed(instante, zona); }
        @Override public Instant instant() { return instante; }
    }
}
