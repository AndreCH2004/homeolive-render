package com.homeolive.cuenta;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Borra periódicamente las filas vencidas de las tablas de seguridad de cuenta (códigos, autorizaciones de
 * recuperación y contadores de límites). Solo toca esas tres tablas; nunca usuarios, empleados ni pedidos.
 * Los códigos y autorizaciones se conservan un día después de vencer, y los contadores dos horas después de
 * abrir su ventana de una hora, de modo que ningún límite vigente se reinicia antes de tiempo.
 */
@Component
public class LimpiezaCuenta {

    private static final Logger log = LoggerFactory.getLogger(LimpiezaCuenta.class);
    static final Duration RETENCION_DESAFIOS = Duration.ofDays(1);
    static final Duration RETENCION_LIMITES = Duration.ofHours(2);

    private final JdbcTemplate jdbc;
    private final Clock reloj;

    public LimpiezaCuenta(JdbcTemplate jdbc, Clock reloj) {
        this.jdbc = jdbc;
        this.reloj = reloj;
    }

    @Scheduled(initialDelayString = "${homeolive.otp.limpieza-retraso:PT10M}",
            fixedDelayString = "${homeolive.otp.limpieza-intervalo:PT1H}")
    public void programada() {
        try {
            Resultado r = ejecutar();
            // Constancia en el log (Render → Logs): solo cantidades, nunca datos de las cuentas.
            log.info("Tarea programada LimpiezaCuenta: {} filas vencidas eliminadas "
                            + "(otp_desafio={}, autorizacion_clave={}, limite_solicitud={}).",
                    r.total(), r.desafios(), r.autorizaciones(), r.limites());
        } catch (RuntimeException e) {
            log.warn("No se pudo completar la limpieza de códigos vencidos.");
        }
    }

    /** @return total de filas eliminadas */
    public int limpiar() {
        return ejecutar().total();
    }

    private Resultado ejecutar() {
        Instant ahora = reloj.instant();
        Timestamp desafios = Timestamp.from(ahora.minus(RETENCION_DESAFIOS));
        Timestamp limites = Timestamp.from(ahora.minus(RETENCION_LIMITES));
        int d = jdbc.update("DELETE FROM otp_desafio WHERE vence_en < ?", desafios);
        int a = jdbc.update("DELETE FROM autorizacion_clave WHERE vence_en < ?", desafios);
        int l = jdbc.update("DELETE FROM limite_solicitud WHERE ventana_inicio < ?", limites);
        return new Resultado(d, a, l);
    }

    private record Resultado(int desafios, int autorizaciones, int limites) {
        int total() {
            return desafios + autorizaciones + limites;
        }
    }
}
