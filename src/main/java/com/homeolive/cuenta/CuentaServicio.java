package com.homeolive.cuenta;

import static com.homeolive.correo.NotificacionesCuenta.Plantilla.CLAVE_CAMBIADA;
import static com.homeolive.correo.NotificacionesCuenta.Plantilla.CORREO_CAMBIADO;
import static com.homeolive.correo.NotificacionesCuenta.Plantilla.RECUPERACION;
import static com.homeolive.correo.NotificacionesCuenta.Plantilla.VERIFICACION;
import static com.homeolive.cuenta.CuentaServicio.Proposito.CAMBIO_CORREO;
import static com.homeolive.cuenta.CuentaServicio.Proposito.RECUPERAR_CLAVE;
import static com.homeolive.cuenta.CuentaServicio.Proposito.VERIFICAR_CORREO;

import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.correo.NotificacionesCuenta;
import com.homeolive.correo.NotificacionesCuenta.Plantilla;
import com.homeolive.modelo.ControlIntentos;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CuentaServicio {

    public enum Proposito { VERIFICAR_CORREO, CAMBIO_CORREO, RECUPERAR_CLAVE }

    private static final String ERROR_CODIGO = "Código incorrecto o vencido. Solicita otro e inténtalo de nuevo.";
    private static final String ERROR_ENVIO = "No se pudo enviar el código. Inténtalo de nuevo más tarde.";
    private static final String ERROR_AUTORIZACION = "La autorización venció o ya se usó. Solicita un nuevo código.";
    private static final String ERROR_ACTUAL = "La contraseña actual es incorrecta.";
    private static final String ERROR_BLOQUEO =
            "Demasiados intentos con la contraseña actual. Espera unos minutos e inténtalo de nuevo.";
    public static final String ERROR_CORREO = "Ingresa un correo válido y disponible.";

    private final JdbcTemplate jdbc;
    private final Clock reloj;
    private final CodigosCuenta codigos;
    private final LimitesCuenta limites;
    private final PasswordEncoder claves;
    private final NotificacionesCuenta correo;
    private final ControlIntentos intentos;
    private final int minutos;
    private final int maxIntentos;
    private final int reenvio;
    private final int resetMinutos;

    public CuentaServicio(JdbcTemplate jdbc, Clock reloj, CodigosCuenta codigos, LimitesCuenta limites,
                          PasswordEncoder claves, NotificacionesCuenta correo, ControlIntentos intentos,
                          @Value("${homeolive.otp.expiracion-minutos}") int minutos,
                          @Value("${homeolive.otp.max-intentos}") int maxIntentos,
                          @Value("${homeolive.otp.reenvio-segundos}") int reenvio,
                          @Value("${homeolive.otp.reset-minutos}") int resetMinutos) {
        if (minutos < 1 || maxIntentos < 1 || reenvio < 0 || resetMinutos < 1) {
            throw new IllegalArgumentException("Revisa la configuración de los plazos e intentos de cuenta.");
        }
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.codigos = codigos;
        this.limites = limites;
        this.claves = claves;
        this.correo = correo;
        this.intentos = intentos;
        this.minutos = minutos;
        this.maxIntentos = maxIntentos;
        this.reenvio = reenvio;
        this.resetMinutos = resetMinutos;
    }

    public record Estado(String correo, String verificadoEn, boolean verificacionPendiente, boolean cambioPendiente,
                         long esperaVerificacion, long esperaCambio) {}

    public record Resultado(String error, Long version) {
        static Resultado error(String mensaje) { return new Resultado(mensaje, null); }
        static Resultado correcto() { return new Resultado(null, null); }
    }

    public record Emision(String error, long id, String destino, Plantilla plantilla, String codigo) {
        static Emision error(String mensaje) { return new Emision(mensaje, 0, null, null, null); }

        @Override
        public String toString() {
            return "Emision";
        }
    }

    private record Cuenta(long id, String correo, String password, long version, Timestamp verificado) {}
    private record Desafio(long id, String destino, String hmac, long version, Instant creado,
                           Instant vence, int intentos, int maximo, boolean cerrado) {}
    private record Autorizacion(long id, long usuario, String correo, long version, Instant vence, boolean usado) {}

    public Estado estado(UsuarioSesion sesion) {
        Cuenta cuenta = cuenta(sesion.idUsuario(), false);
        if (cuenta == null) {
            return null;
        }
        Instant ahora = ahora();
        Desafio verificacion = ultimo(cuenta.id, VERIFICAR_CORREO);
        Desafio cambio = ultimo(cuenta.id, CAMBIO_CORREO);
        String fecha = cuenta.verificado == null ? null : cuenta.verificado.toInstant().atZone(reloj.getZone())
                .format(DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm"));
        return new Estado(cuenta.correo, fecha, activo(verificacion, cuenta, ahora), activo(cambio, cuenta, ahora),
                espera(verificacion, ahora), espera(cambio, ahora));
    }

    public static String normalizar(String correo) {
        return correo.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean correoValido(String correo) {
        return correo.length() <= 200 && correo.matches("[^\\s@]+@[^\\s@.]+(?:\\.[^\\s@.]+)+");
    }

    public int segundosReenvio() {
        return reenvio;
    }

    @Transactional
    public boolean aceptarSolicitudRecuperacion(String destino, String ip) {
        return limites.emisionIp(ip) && limites.emisionCorreo(destino) && correoValido(destino);
    }

    @Transactional
    public void emitirRecuperacion(String destino) {
        Cuenta cuenta = cuentaVerificada(destino);
        if (cuenta == null || !limites.emisionUsuario(cuenta.id)) {
            return;
        }
        Emision emision = emitir(cuenta, RECUPERAR_CLAVE, destino);
        if (emision.error == null) {
            correo.despuesDeConfirmar(() -> entregar(emision));
        }
    }

    @Transactional
    public Emision emitirCuenta(UsuarioSesion sesion, Proposito proposito, String actual, String nuevo, String ip) {
        if (!limites.emisionIp(ip)) {
            return Emision.error(ERROR_ENVIO);
        }
        Cuenta cuenta = cuentaVigente(sesion);
        if (cuenta == null) {
            return Emision.error(ERROR_ENVIO);
        }
        String destino = normalizar(cuenta.correo);
        if (proposito == CAMBIO_CORREO) {
            destino = normalizar(nuevo);
            String errorActual = verificarActual(actual, cuenta);
            if (errorActual != null) {
                return Emision.error(errorActual);
            }
            if (!correoValido(destino) || destino.equals(normalizar(cuenta.correo)) || !disponible(destino, cuenta.id)) {
                return Emision.error(ERROR_CORREO);
            }
        } else if (proposito != VERIFICAR_CORREO || cuenta.verificado != null) {
            return Emision.error(ERROR_ENVIO);
        }
        if (!limites.emisionCorreo(destino) || !limites.emisionUsuario(cuenta.id)) {
            return Emision.error(ERROR_ENVIO);
        }
        return emitir(cuenta, proposito, destino);
    }

    public boolean entregar(Emision emision) {
        if (correo.enviar(emision.destino, emision.plantilla, emision.codigo, minutos)) {
            return true;
        }
        jdbc.update("UPDATE otp_desafio SET invalidado_en = ? WHERE id = ? AND invalidado_en IS NULL AND usado_en IS NULL",
                marca(ahora()), emision.id);
        return false;
    }

    private Emision emitir(Cuenta cuenta, Proposito proposito, String destino) {
        Instant ahora = ahora();
        long espera = espera(ultimo(cuenta.id, proposito), ahora);
        if (espera > 0) {
            return Emision.error("Espera " + espera + " segundos para solicitar otro código.");
        }
        jdbc.update("""
                UPDATE otp_desafio SET invalidado_en = ? WHERE id_usuario = ? AND proposito = ?
                AND usado_en IS NULL AND invalidado_en IS NULL
                """, marca(ahora), cuenta.id, proposito.name());
        String codigo = codigos.codigo();
        var clave = new GeneratedKeyHolder();
        jdbc.update(conexion -> {
            var sql = conexion.prepareStatement("""
                    INSERT INTO otp_desafio (id_usuario, proposito, correo_destino, codigo_hmac,
                        version_credenciales, creado_en, vence_en, max_intentos) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, new String[]{"id"});
            sql.setLong(1, cuenta.id);
            sql.setString(2, proposito.name());
            sql.setString(3, destino);
            sql.setString(4, "");
            sql.setLong(5, cuenta.version);
            sql.setTimestamp(6, marca(ahora));
            sql.setTimestamp(7, marca(ahora.plus(Duration.ofMinutes(minutos))));
            sql.setInt(8, maxIntentos);
            return sql;
        }, clave);
        long id = Objects.requireNonNull(clave.getKey()).longValue();
        jdbc.update("UPDATE otp_desafio SET codigo_hmac = ? WHERE id = ?",
                firma(id, cuenta.id, proposito, destino, codigo), id);
        Plantilla plantilla = switch (proposito) {
            case VERIFICAR_CORREO -> VERIFICACION;
            case CAMBIO_CORREO -> Plantilla.CAMBIO_CORREO;
            case RECUPERAR_CLAVE -> RECUPERACION;
        };
        return new Emision(null, id, destino, plantilla, codigo);
    }

    @Transactional
    public Resultado confirmarCuenta(UsuarioSesion sesion, Proposito proposito, String codigo, String ip) {
        if (!limites.validar(ip) || proposito == RECUPERAR_CLAVE) {
            return Resultado.error(ERROR_CODIGO);
        }
        Cuenta cuenta = cuentaVigente(sesion);
        if (cuenta == null) {
            return Resultado.error(ERROR_CODIGO);
        }
        Desafio desafio = comprobar(cuenta, proposito, codigo);
        if (desafio == null) {
            return Resultado.error(ERROR_CODIGO);
        }
        Instant ahora = ahora();
        if (proposito == VERIFICAR_CORREO) {
            if (!desafio.destino.equals(normalizar(cuenta.correo))) {
                return Resultado.error(ERROR_CODIGO);
            }
            consumir(desafio, ahora);
            jdbc.update("UPDATE usuario SET correo_verificado_en = ? WHERE id_usuario = ?", marca(ahora), cuenta.id);
            return Resultado.correcto();
        }
        if (!disponible(desafio.destino, cuenta.id)) {
            return Resultado.error(ERROR_CORREO);
        }
        consumir(desafio, ahora);
        jdbc.update("""
                UPDATE usuario SET correo_user = ?, correo_verificado_en = ?, version_sesion = version_sesion + 1
                 WHERE id_usuario = ?
                """, desafio.destino, marca(ahora), cuenta.id);
        revocar(cuenta.id, ahora);
        notificar(cuenta.correo, CORREO_CAMBIADO);
        return new Resultado(null, cuenta.version + 1);
    }

    @Transactional
    public String confirmarRecuperacion(String destino, String codigo, String ip) {
        if (!limites.validar(ip) || destino == null || !correoValido(destino)) {
            return null;
        }
        Cuenta cuenta = cuentaVerificada(destino);
        if (cuenta == null) {
            return null;
        }
        Desafio desafio = comprobar(cuenta, RECUPERAR_CLAVE, codigo);
        if (desafio == null || !destino.equals(desafio.destino)) {
            return null;
        }
        Instant ahora = ahora();
        consumir(desafio, ahora);
        String token = codigos.token();
        jdbc.update("""
                INSERT INTO autorizacion_clave (id_usuario, token_hash, correo, version_credenciales, creado_en, vence_en)
                VALUES (?, ?, ?, ?, ?, ?)
                """, cuenta.id, codigos.hashToken(token), destino, cuenta.version, marca(ahora),
                marca(ahora.plus(Duration.ofMinutes(resetMinutos))));
        return token;
    }

    public boolean puedeRecuperar(String token) {
        Autorizacion autorizacion = autorizacion(token);
        return autorizacion != null && autorizada(autorizacion, cuenta(autorizacion.usuario, false));
    }

    @Transactional
    public Resultado recuperar(String token, String nueva, String confirmacion) {
        Autorizacion inicial = autorizacion(token);
        if (inicial == null) {
            return Resultado.error(ERROR_AUTORIZACION);
        }
        Cuenta cuenta = cuenta(inicial.usuario, true);
        Autorizacion vigente = autorizacion(token);
        if (!autorizada(vigente, cuenta)) {
            return Resultado.error(ERROR_AUTORIZACION);
        }
        String error = validarClave(nueva, confirmacion);
        if (error != null) {
            return Resultado.error(error);
        }
        Instant ahora = ahora();
        jdbc.update("UPDATE autorizacion_clave SET usado_en = ? WHERE id = ?", marca(ahora), vigente.id);
        return actualizarClave(cuenta, nueva, ahora);
    }

    @Transactional
    public Resultado cambiarClave(UsuarioSesion sesion, String actual, String nueva, String confirmacion) {
        Cuenta cuenta = cuentaVigente(sesion);
        if (cuenta == null) {
            return Resultado.error(ERROR_ACTUAL);
        }
        String errorActual = verificarActual(actual, cuenta);
        if (errorActual != null) {
            return Resultado.error(errorActual);
        }
        String error = validarClave(nueva, confirmacion);
        return error == null ? actualizarClave(cuenta, nueva, ahora()) : Resultado.error(error);
    }

    private Resultado actualizarClave(Cuenta cuenta, String nueva, Instant ahora) {
        jdbc.update("UPDATE usuario SET password = ?, version_sesion = version_sesion + 1 WHERE id_usuario = ?",
                claves.encode(nueva), cuenta.id);
        revocar(cuenta.id, ahora);
        if (cuenta.verificado != null) {
            notificar(cuenta.correo, CLAVE_CAMBIADA);
        }
        return new Resultado(null, cuenta.version + 1);
    }

    private void revocar(long id, Instant ahora) {
        jdbc.update("""
                UPDATE otp_desafio SET invalidado_en = ?
                 WHERE id_usuario = ? AND invalidado_en IS NULL AND usado_en IS NULL
                """, marca(ahora), id);
        jdbc.update("UPDATE autorizacion_clave SET usado_en = ? WHERE id_usuario = ? AND usado_en IS NULL",
                marca(ahora), id);
    }

    private void notificar(String destino, Plantilla plantilla) {
        correo.despuesDeConfirmar(() -> correo.enviar(destino, plantilla, null, 0));
    }

    private boolean disponible(String destino, long id) {
        return !Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM usuario WHERE id_usuario <> ?
                    AND (lower(trim(correo_user)) = ? OR lower(trim(username)) = ?))
                """, Boolean.class, id, destino, destino));
    }

    private Cuenta cuentaVerificada(String destino) {
        var ids = jdbc.queryForList("SELECT id_usuario FROM usuario WHERE lower(trim(correo_user)) = ?",
                Long.class, destino);
        if (ids.size() != 1) {
            return null;
        }
        Cuenta cuenta = cuenta(ids.get(0), true);
        return cuenta != null && cuenta.verificado != null && destino.equals(normalizar(cuenta.correo)) ? cuenta : null;
    }

    private Cuenta cuentaVigente(UsuarioSesion sesion) {
        Cuenta cuenta = cuenta(sesion.idUsuario(), true);
        return cuenta != null && cuenta.version == sesion.versionSesion() ? cuenta : null;
    }

    private Cuenta cuenta(long id, boolean bloquear) {
        return primera("""
                SELECT id_usuario, correo_user, password, version_sesion, correo_verificado_en
                 FROM usuario WHERE id_usuario = ?
                """ + (bloquear ? " FOR UPDATE" : ""), (rs, fila) -> new Cuenta(rs.getLong("id_usuario"),
                rs.getString("correo_user"), rs.getString("password"), rs.getLong("version_sesion"),
                rs.getTimestamp("correo_verificado_en")), id);
    }

    private Autorizacion autorizacion(String token) {
        if (token == null || token.length() != 43) {
            return null;
        }
        return primera("SELECT * FROM autorizacion_clave WHERE token_hash = ?",
                (rs, fila) -> new Autorizacion(rs.getLong("id"), rs.getLong("id_usuario"), rs.getString("correo"),
                        rs.getLong("version_credenciales"), instante(rs, "vence_en"), rs.getTimestamp("usado_en") != null),
                codigos.hashToken(token));
    }

    private boolean autorizada(Autorizacion autorizacion, Cuenta cuenta) {
        return autorizacion != null && cuenta != null && cuenta.id == autorizacion.usuario
                && !autorizacion.usado && autorizacion.vence.isAfter(ahora())
                && cuenta.version == autorizacion.version && cuenta.verificado != null
                && normalizar(cuenta.correo).equals(autorizacion.correo);
    }

    private Desafio comprobar(Cuenta cuenta, Proposito proposito, String codigo) {
        Desafio desafio = ultimo(cuenta.id, proposito);
        if (!activo(desafio, cuenta, ahora())) {
            return null;
        }
        if (codigo.matches("[0-9]{6}") && codigos.coincide(desafio.hmac,
                firma(desafio.id, cuenta.id, proposito, desafio.destino, codigo))) {
            return desafio;
        }
        jdbc.update("UPDATE otp_desafio SET intentos = intentos + 1 WHERE id = ?", desafio.id);
        return null;
    }

    private String firma(long id, long usuario, Proposito proposito, String destino, String codigo) {
        return codigos.hmac("otp", Long.toString(id), Long.toString(usuario), proposito.name(), destino, codigo);
    }

    private void consumir(Desafio desafio, Instant ahora) {
        jdbc.update("UPDATE otp_desafio SET usado_en = ? WHERE id = ?", marca(ahora), desafio.id);
    }

    private Desafio ultimo(long id, Proposito proposito) {
        return primera("""
                SELECT * FROM otp_desafio WHERE id_usuario = ? AND proposito = ? ORDER BY id DESC LIMIT 1
                """, (rs, fila) -> new Desafio(rs.getLong("id"), rs.getString("correo_destino"),
                rs.getString("codigo_hmac"), rs.getLong("version_credenciales"), instante(rs, "creado_en"),
                instante(rs, "vence_en"), rs.getInt("intentos"), rs.getInt("max_intentos"),
                rs.getTimestamp("usado_en") != null || rs.getTimestamp("invalidado_en") != null), id, proposito.name());
    }

    private boolean activo(Desafio desafio, Cuenta cuenta, Instant ahora) {
        return desafio != null && !desafio.cerrado && desafio.version == cuenta.version
                && desafio.vence.isAfter(ahora) && desafio.intentos < desafio.maximo;
    }

    private long espera(Desafio desafio, Instant ahora) {
        if (desafio == null) {
            return 0;
        }
        Duration restante = Duration.between(ahora, desafio.creado.plusSeconds(reenvio));
        return Math.max(0, restante.getSeconds() + (restante.getNano() == 0 ? 0 : 1));
    }

    /**
     * Comprueba la contraseña actual con el mismo tope que el login (5 fallos en 15 minutos), para que una
     * sesión robada no permita adivinarla. El contador es propio y no bloquea el inicio de sesión.
     */
    private String verificarActual(String actual, Cuenta cuenta) {
        String clave = "clave-actual:" + cuenta.id;
        if (intentos.estaBloqueado(clave)) {
            return ERROR_BLOQUEO;
        }
        if (!coincideClave(actual, cuenta)) {
            intentos.registrarFallo(clave);
            return ERROR_ACTUAL;
        }
        intentos.limpiar(clave);
        return null;
    }

    private boolean coincideClave(String actual, Cuenta cuenta) {
        return actual.getBytes(StandardCharsets.UTF_8).length <= 72 && claves.matches(actual, cuenta.password);
    }

    private String validarClave(String nueva, String confirmacion) {
        if (nueva.codePointCount(0, nueva.length()) < 8 || nueva.getBytes(StandardCharsets.UTF_8).length > 72) {
            return "Usa una contraseña de al menos 8 caracteres y hasta 72 bytes.";
        }
        return nueva.equals(confirmacion) ? null : "Las contraseñas no coinciden.";
    }

    private <T> T primera(String sql, RowMapper<T> mapper, Object... argumentos) {
        var filas = jdbc.query(sql, mapper, argumentos);
        return filas.isEmpty() ? null : filas.get(0);
    }

    private Instant ahora() {
        return reloj.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    private Timestamp marca(Instant instante) {
        return Timestamp.from(instante);
    }

    private Instant instante(ResultSet rs, String columna) throws SQLException {
        return rs.getTimestamp(columna).toInstant();
    }
}
