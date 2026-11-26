package com.homeolive.cuenta;

import com.homeolive.acceso.Rol;
import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.correo.MensajeCorreo;
import com.homeolive.correo.ResultadoEnvio;
import com.homeolive.correo.ServicioCorreo;
import com.homeolive.dao.CatalogoDao;
import com.homeolive.dao.PedidoDao;
import com.homeolive.dao.UsuarioDao;
import com.homeolive.modelo.PedidoModelo;
import com.homeolive.modelo.SolicitudPedido;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static com.homeolive.cuenta.CuentaServicio.Proposito.CAMBIO_CORREO;
import static com.homeolive.cuenta.CuentaServicio.Proposito.VERIFICAR_CORREO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/postgres",
        "spring.datasource.username=homeolive_app",
        "spring.datasource.password=" + SavepointsPgIT.CLAVE_BD_PRUEBA,
        "spring.datasource.hikari.maximum-pool-size=8",
        "homeolive.correo.brevo-api-key=",
        "homeolive.otp.hmac-secret=secreto-exclusivo-de-pruebas-postgresql",
        "homeolive.otp.limite-usuario=3"
})
@Import(SavepointsPgIT.EsquemaLocal.class)
@ActiveProfiles("postgres")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SavepointsPgIT {

    static final String CLAVE_BD_PRUEBA = "clave-local-de-prueba-pg";
    private static final String ACTUAL = "clave-inicial-de-prueba";
    private static final String NUEVA = "clave-nueva-de-prueba";
    private static final String IP = "192.0.2.10";
    private static final Pattern CODIGO = Pattern.compile("C\u00f3digo: ([0-9]{6})");
    private static final int LIMITE = 3;
    private static final int HILOS = 8;

    @Autowired private HikariDataSource datos;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager gestor;
    @Autowired private Clock reloj;
    @Autowired private LimitesCuenta limites;
    @Autowired private CuentaServicio cuentas;
    @Autowired private UsuarioDao usuarios;
    @Autowired private PasswordEncoder encoder;
    @Autowired private CatalogoDao catalogo;
    @Autowired private PedidoModelo pedidos;
    @MockitoBean(enforceOverride = true) private ServicioCorreo correo;
    @MockitoSpyBean private NamedParameterJdbcTemplate jdbcConNombres;
    @MockitoSpyBean private PedidoDao pedidoDao;

    @BeforeEach
    void simularCorreo() {
        when(correo.enviar(any())).thenReturn(new ResultadoEnvio(true, "simulado"));
    }

    @Test
    void laMigracionDeCatalogoSePuedeAplicarDosVecesSobreLaInstalacionLimpia() {
        assertThat(jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'movimiento_inventario'
                """, String.class)).containsExactlyInAnyOrder("id", "id_medicina_talonario", "tipo", "cantidad",
                "stock_resultante", "motivo", "id_pedido", "id_usuario", "creado_en");
        assertThat(jdbc.queryForObject("""
                SELECT delete_rule FROM information_schema.referential_constraints
                WHERE constraint_name = 'movimiento_inventario_id_pedido_fkey'
                """, String.class)).isEqualTo("SET NULL");
        assertThat(jdbc.queryForObject("""
                SELECT has_table_privilege('homeolive_app', 'movimiento_inventario', 'INSERT')
                """, Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movimiento_inventario", Long.class)).isZero();
    }

    @Test
    void laMigracionDeEmpleadosSePuedeAplicarDosVecesSobreLaInstalacionLimpia() {
        assertThat(jdbc.queryForList("""
                SELECT table_name FROM information_schema.columns
                WHERE table_schema = 'public' AND column_name = 'activo'
                  AND table_name IN ('empleado', 'usuario')
                  AND is_nullable = 'NO' AND column_default = 'true'
                """, String.class)).containsExactlyInAnyOrder("empleado", "usuario");
        assertThat(jdbc.queryForList("""
                SELECT indexname FROM pg_indexes WHERE schemaname = 'public'
                """, String.class)).contains("uq_usuario_username_normalizado", "idx_medicina_presentacion",
                "idx_detalle_medicina", "idx_empaquetado_empleado", "idx_consume_empaquetado",
                "idx_consume_insumo", "idx_empaquetado_ultimo", "idx_auditoria_empleado", "idx_auditoria_actor");
        assertThat(jdbc.queryForObject("""
                SELECT indexdef FROM pg_indexes WHERE schemaname = 'public'
                  AND indexname = 'idx_empaquetado_ultimo'
                """, String.class)).contains("(id_pedido, id_empaquetado DESC)");
        var actor = crearUsuario("actor_migracion", "12345680", "actor-migracion@example.test");
        assertThat(jdbc.queryForObject("""
                SELECT u.activo AND e.activo FROM usuario u JOIN empleado e USING (id_empleado)
                WHERE id_usuario = ?
                """, Boolean.class, actor.idUsuario())).isTrue();
        assertThat(jdbc.update("""
                INSERT INTO auditoria_empleado (id_empleado, id_actor, accion) VALUES (?, ?, 'CREAR')
                """, actor.idEmpleado(), actor.idUsuario())).isEqualTo(1);
    }

    @Test
    void reproduceLaPerdidaDelSavepointConCleanupActivado() {
        assertThat(datos.getDataSourceProperties()).containsEntry("autosave", "always")
                .containsEntry("cleanupSavepoints", "false");
        var anterior = new HikariConfig();
        anterior.setJdbcUrl(datos.getJdbcUrl());
        anterior.setUsername(datos.getUsername());
        anterior.setPassword(datos.getPassword());
        anterior.setDataSourceProperties(datos.getDataSourceProperties());
        anterior.addDataSourceProperty("cleanupSavepoints", "true");
        try (var origen = new HikariDataSource(anterior)) {
            var transacciones = new DataSourceTransactionManager(origen);
            var exterior = new TransactionTemplate(transacciones);
            var interior = new TransactionTemplate(transacciones);
            interior.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
            var consultas = new JdbcTemplate(origen);
            // RELEASE PGJDBC_AUTOSAVE elimina también el SAVEPOINT_1 posterior de Spring.
            Throwable error = catchThrowable(() -> exterior.executeWithoutResult(
                    fuera -> interior.executeWithoutResult(dentro ->
                            assertThat(consultas.queryForObject("SELECT 1", Integer.class)).isEqualTo(1))));
            assertThat(error).hasRootCauseInstanceOf(PSQLException.class)
                    .hasStackTraceContaining("savepoint \"SAVEPOINT_1\" does not exist");
            var causa = (PSQLException) NestedExceptionUtils.getMostSpecificCause(error);
            assertThat(causa.getSQLState()).isEqualTo("3B001");
        }
    }

    @Test
    void verificaCambiaCorreoYClaveConCommitsReales() {
        String direccion = "cuenta@example.test";
        String destino = "nuevo@example.test";
        var sesion = crearUsuario("cuenta", "12345678", direccion);

        var verificacion = cuentas.emitirCuenta(sesion, VERIFICAR_CORREO, null, null, IP);
        assertThat(verificacion.error()).isNull();
        assertThat(cuentas.confirmarCuenta(sesion, VERIFICAR_CORREO, verificacion.codigo(), IP).error()).isNull();
        assertThat(jdbc.queryForObject("SELECT correo_verificado_en FROM usuario WHERE id_usuario = ?",
                Timestamp.class, sesion.idUsuario())).isNotNull();
        assertThat(cuentas.confirmarCuenta(sesion, VERIFICAR_CORREO, verificacion.codigo(), IP).error()).isNotNull();

        var cambio = cuentas.emitirCuenta(sesion, CAMBIO_CORREO, ACTUAL, destino, IP);
        assertThat(cambio.error()).isNull();
        assertThat(correoActual(sesion)).isEqualTo(direccion);
        var confirmado = cuentas.confirmarCuenta(sesion, CAMBIO_CORREO, cambio.codigo(), IP);
        assertThat(confirmado.error()).isNull();
        assertThat(confirmado.version()).isEqualTo(1L);
        assertThat(correoActual(sesion)).isEqualTo(destino);
        assertThat(cuentas.cambiarClave(sesion.conVersion(confirmado.version()), ACTUAL, NUEVA, NUEVA).error())
                .isNull();
        comprobarClave(sesion, 2);
    }

    @Test
    void emiteRecuperacionTrasElCommitYConsumeLaAutorizacion() throws InterruptedException {
        String direccion = "recuperar@example.test";
        var sesion = crearUsuario("recuperar", "12345679", direccion);
        jdbc.update("UPDATE usuario SET correo_verificado_en = CURRENT_TIMESTAMP WHERE id_usuario = ?", sesion.idUsuario());
        var enviados = new LinkedBlockingQueue<MensajeCorreo>();
        when(correo.enviar(any())).thenAnswer(llamada -> {
            enviados.add(llamada.getArgument(0));
            return new ResultadoEnvio(true, "simulado");
        });

        assertThat(cuentas.aceptarSolicitudRecuperacion(direccion, IP)).isTrue();
        cuentas.emitirRecuperacion(direccion);
        MensajeCorreo mensaje = enviados.poll(10, TimeUnit.SECONDS);
        assertThat(mensaje).isNotNull();
        assertThat(mensaje.destinatario()).isEqualTo(direccion);
        var codigo = CODIGO.matcher(mensaje.texto());
        assertThat(codigo.find()).isTrue();
        String token = cuentas.confirmarRecuperacion(direccion, codigo.group(1), IP);
        assertThat(token).isNotBlank();
        assertThat(cuentas.puedeRecuperar(token)).isTrue();
        assertThat(cuentas.recuperar(token, NUEVA, NUEVA).error()).isNull();
        assertThat(cuentas.puedeRecuperar(token)).isFalse();
        comprobarClave(sesion, 1);
        assertThat(enviados.poll(10, TimeUnit.SECONDS)).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void respetaElTopeConcurrenteEnVentanaNuevaOVencida(boolean vencida) throws Exception {
        long id = vencida ? 100001 : 100002;
        String clave = "otp:usuario:" + id;
        if (vencida) {
            jdbc.update("INSERT INTO limite_solicitud VALUES (?, ?, ?)", clave,
                    Timestamp.from(reloj.instant().minus(Duration.ofHours(2))), LIMITE);
        }
        var listos = new CountDownLatch(HILOS);
        var iniciar = new CountDownLatch(1);
        var ejecutor = Executors.newFixedThreadPool(HILOS);
        record Intento(int backend, boolean aceptado) {}
        List<Future<Intento>> resultados = new ArrayList<>();
        var transaccion = new TransactionTemplate(gestor);
        try {
            for (int i = 0; i < HILOS; i++) {
                resultados.add(ejecutor.submit(() -> transaccion.execute(estado -> {
                    int backend = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                    listos.countDown();
                    esperar(iniciar);
                    return new Intento(backend, limites.emisionUsuario(id));
                })));
            }
            esperar(listos);
            iniciar.countDown();
            List<Intento> intentos = new ArrayList<>();
            for (var resultado : resultados) {
                intentos.add(resultado.get(15, TimeUnit.SECONDS));
            }
            assertThat(intentos).extracting(Intento::backend).doesNotHaveDuplicates();
            assertThat(intentos.stream().filter(Intento::aceptado).count()).isEqualTo(LIMITE);
            assertThat(jdbc.queryForObject("SELECT contador FROM limite_solicitud WHERE clave = ?", Integer.class,
                    clave)).isEqualTo(LIMITE);
        } finally {
            iniciar.countDown();
            ejecutor.shutdownNow();
        }
    }

    @Test
    void catalogoRecuperaUnDuplicadoDentroDeLaTransaccion() {
        long presentacion = crearPresentacion("Catalogo");
        long existente = catalogo.obtenerOCrearMedicina("Producto unico", presentacion);
        clearInvocations(jdbcConNombres);
        // La primera lectura simula una consulta anterior al commit de otro escritor.
        doReturn(List.of()).doCallRealMethod().when(jdbcConNombres).queryForList(
                eq("SELECT id_producto FROM producto WHERE LOWER(nombre_producto) = LOWER(:nombre)"),
                any(MapSqlParameterSource.class), eq(Long.class));
        new TransactionTemplate(gestor).executeWithoutResult(estado -> {
            assertThat(catalogo.obtenerOCrearMedicina("Producto unico", presentacion)).isEqualTo(existente);
            jdbc.update("UPDATE categoria_presentacion SET precio_unitario = 12 WHERE id_presentacion = ?", presentacion);
        });
        verify(jdbcConNombres).update(eq("INSERT INTO producto (nombre_producto) VALUES (:nombre)"),
                any(MapSqlParameterSource.class), any(KeyHolder.class));
        assertThat(jdbc.queryForObject("SELECT precio_unitario FROM categoria_presentacion WHERE id_presentacion = ?",
                Integer.class, presentacion)).isEqualTo(12);
    }

    @Test
    void pedidoReintentaConOtroNumeroTrasUnDuplicadoReal() {
        long presentacion = crearPresentacion("Pedidos");
        var solicitud = new SolicitudPedido("Rosa Martinez", "72541863", "987654321", "Lima", "Motorizado",
                true, List.of(new SolicitudPedido.Linea(presentacion, "Pedidos", 1)));
        var primero = pedidos.registrar(solicitud);
        clearInvocations(pedidoDao);
        // Se fuerza una lectura obsoleta una sola vez y se conserva el INSERT real.
        doReturn(primero.codigo()).doCallRealMethod().when(pedidoDao).siguienteCodigoPedido();
        var segundo = pedidos.registrar(solicitud);
        verify(pedidoDao, times(2)).siguienteCodigoPedido();
        assertThat(segundo.codigo()).isNotEqualTo(primero.codigo());
        assertThat(pedidos.obtener(segundo.id()).codigo()).isEqualTo(segundo.codigo());
    }

    private UsuarioSesion crearUsuario(String nombre, String dni, String direccion) {
        long empleado = jdbc.queryForObject("""
                INSERT INTO empleado (dni_empleado, nombre_empleado, cargo) VALUES (?, ?, 'vendedor')
                RETURNING id_empleado
                """, Long.class, dni, nombre);
        long id = usuarios.insertar(nombre, direccion, encoder.encode(ACTUAL), Rol.VENDEDOR, empleado);
        return new UsuarioSesion(id, empleado, nombre, nombre, Rol.VENDEDOR);
    }

    private String correoActual(UsuarioSesion sesion) {
        return jdbc.queryForObject("SELECT correo_user FROM usuario WHERE id_usuario = ?", String.class, sesion.idUsuario());
    }

    private void comprobarClave(UsuarioSesion sesion, long version) {
        assertThat(encoder.matches(NUEVA, jdbc.queryForObject("SELECT password FROM usuario WHERE id_usuario = ?",
                String.class, sesion.idUsuario()))).isTrue();
        assertThat(jdbc.queryForObject("SELECT version_sesion FROM usuario WHERE id_usuario = ?",
                Long.class, sesion.idUsuario())).isEqualTo(version);
    }

    private long crearPresentacion(String nombre) {
        return jdbc.queryForObject("""
                WITH categoria AS (
                    INSERT INTO categoria_producto (nombre_categoria) VALUES (?) RETURNING id_categoria
                )
                INSERT INTO categoria_presentacion (id_categoria, presentacion, unidad_medida, precio_unitario)
                SELECT id_categoria, 10, 'ml', 10 FROM categoria RETURNING id_presentacion
                """, Long.class, nombre);
    }

    private static void esperar(CountDownLatch barrera) {
        try {
            assertThat(barrera.await(15, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class EsquemaLocal {
        @Bean
        DynamicPropertyRegistrar urlLocal(EmbeddedPostgres postgres) {
            return propiedades -> propiedades.add("spring.datasource.url",
                    () -> "jdbc:postgresql://127.0.0.1:" + postgres.getPort() + "/postgres");
        }

        @Bean(destroyMethod = "close")
        EmbeddedPostgres postgres() throws IOException, SQLException {
            var postgres = EmbeddedPostgres.builder()
                    .setServerConfig("listen_addresses", "127.0.0.1")
                    .setServerConfig("lc_messages", "C")
                    .start();
            try (var conexion = postgres.getPostgresDatabase().getConnection();
                 var sentencia = conexion.createStatement()) {
                sentencia.execute("CREATE ROLE homeolive_app LOGIN PASSWORD '" + CLAVE_BD_PRUEBA + "'");
                // JDBC conserva BEGIN/COMMIT y los bloques DO. ON_ERROR_STOP equivale a propagar SQLException.
                for (String archivo : List.of("02-esquema.sql", "05-cuenta.psql",
                        "06-empleados-usuarios.psql", "06-empleados-usuarios.psql",
                        "07-catalogo-inventario.psql", "07-catalogo-inventario.psql")) {
                    String sql = Files.readString(Path.of("despliegue", "sql", archivo))
                            .replaceFirst("(?m)^\\\\set ON_ERROR_STOP on\\R", "");
                    sentencia.execute(sql);
                }
                return postgres;
            } catch (IOException | SQLException | RuntimeException e) {
                try {
                    postgres.close();
                } catch (IOException cierre) {
                    e.addSuppressed(cierre);
                }
                throw e;
            }
        }
    }
}
