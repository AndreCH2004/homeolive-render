package com.homeolive.pruebas;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;
import org.springframework.test.context.transaction.TransactionalTestExecutionListener;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.stream.Collectors;

import static java.nio.charset.StandardCharsets.UTF_8;

public final class PostgresDePrueba {

    private static final String CLAVE_BD = "clave-local-de-prueba-pg";
    private static final BCryptPasswordEncoder CODIFICADOR = new BCryptPasswordEncoder(4);
    private static EmbeddedPostgres servidor;
    private static IllegalStateException errorDeArranque;

    private PostgresDePrueba() {
    }

    private static synchronized EmbeddedPostgres servidor() {
        if (errorDeArranque != null) {
            throw errorDeArranque;
        }
        if (servidor == null) {
            try {
                servidor = arrancar();
            } catch (IOException | SQLException | RuntimeException error) {
                errorDeArranque = new IllegalStateException("No se pudo preparar el PostgreSQL de pruebas", error);
                throw errorDeArranque;
            }
        }
        return servidor;
    }

    private static EmbeddedPostgres arrancar() throws IOException, SQLException {
        var postgres = EmbeddedPostgres.builder()
                .setServerConfig("listen_addresses", "127.0.0.1")
                .setServerConfig("lc_messages", "C")
                .start();
        try (var conexion = postgres.getPostgresDatabase().getConnection();
             var sentencia = conexion.createStatement()) {
            sentencia.execute("CREATE ROLE homeolive_app LOGIN PASSWORD '" + CLAVE_BD + "'");
            sentencia.execute(recurso("schema.sql"));
            sentencia.execute(scriptDespliegue("02-esquema.sql"));
        } catch (IOException | SQLException | RuntimeException error) {
            try {
                postgres.close();
            } catch (IOException cierre) {
                error.addSuppressed(cierre);
            }
            throw error;
        }
        return postgres;
    }

    public static void aplicarMigracion(String archivo) throws IOException, SQLException {
        try (var conexion = servidor().getPostgresDatabase().getConnection();
             var sentencia = conexion.createStatement()) {
            sentencia.execute(scriptDespliegue(archivo));
        }
    }

    private static String scriptDespliegue(String archivo) throws IOException {
        // JDBC propaga los errores y conserva las transacciones y los bloques DO.
        return Files.readString(Path.of("despliegue", "sql", archivo))
                .lines().filter(linea -> !linea.startsWith("\\"))
                .collect(Collectors.joining("\n"));
    }

    private static String recurso(String archivo) throws IOException {
        return new ClassPathResource(archivo).getContentAsString(UTF_8);
    }

    public static final class Configurar implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext contexto) {
            var postgres = servidor();
            TestPropertyValues.of(
                    "spring.datasource.url=jdbc:postgresql://127.0.0.1:" + postgres.getPort() + "/postgres",
                    "spring.datasource.username=homeolive_app",
                    "spring.datasource.password=" + CLAVE_BD,
                    "spring.test.database.replace=none"
            ).applyTo(contexto);
        }
    }

    public static final class Restaurar extends AbstractTestExecutionListener {
        @Override
        public int getOrder() {
            return TransactionalTestExecutionListener.ORDER - 1;
        }

        @Override
        public void beforeTestMethod(TestContext prueba) throws IOException, SQLException {
            String clave = prueba.getApplicationContext().getEnvironment()
                    .getRequiredProperty("homeolive.pruebas.password");
            try (var conexion = servidor().getPostgresDatabase().getConnection();
                 var sentencia = conexion.createStatement();
                 var parametro = conexion.prepareStatement("SELECT set_config('homeolive.pruebas.hash', ?, true)")) {
                // El propietario reinicia las tablas antes de abrir la transacción de la prueba.
                conexion.setAutoCommit(false);
                sentencia.execute("""
                        DO $reinicio$
                        BEGIN
                            EXECUTE 'TRUNCATE ' || (
                                SELECT string_agg(format('%I.%I', schemaname, tablename), ', ' ORDER BY tablename)
                                FROM pg_tables WHERE schemaname = 'public'
                            ) || ' RESTART IDENTITY CASCADE';
                        END;
                        $reinicio$;
                        """);
                parametro.setString(1, CODIFICADOR.encode(clave));
                parametro.execute();
                sentencia.execute(recurso("fixtures.sql"));
                conexion.commit();
            }
        }
    }
}
