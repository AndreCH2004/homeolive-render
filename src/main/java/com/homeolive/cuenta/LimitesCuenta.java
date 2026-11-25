package com.homeolive.cuenta;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class LimitesCuenta {

    private final JdbcTemplate jdbc;
    private final Clock reloj;
    private final CodigosCuenta codigos;
    private final TransactionTemplate transaccion;
    private final int porUsuario;
    private final int porCorreo;
    private final int porIp;
    private final int validacionIp;

    LimitesCuenta(JdbcTemplate jdbc, Clock reloj, CodigosCuenta codigos, PlatformTransactionManager gestor,
                  @Value("${homeolive.otp.limite-usuario}") int porUsuario,
                  @Value("${homeolive.otp.limite-correo}") int porCorreo,
                  @Value("${homeolive.otp.limite-ip}") int porIp,
                  @Value("${homeolive.otp.limite-validacion-ip}") int validacionIp) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.codigos = codigos;
        this.transaccion = new TransactionTemplate(gestor);
        this.transaccion.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        this.porUsuario = positivo(porUsuario);
        this.porCorreo = positivo(porCorreo);
        this.porIp = positivo(porIp);
        this.validacionIp = positivo(validacionIp);
    }

    private int positivo(int valor) {
        if (valor < 1) {
            throw new IllegalArgumentException("Los límites de solicitudes deben ser positivos.");
        }
        return valor;
    }

    boolean emisionIp(String ip) {
        return contar("otp:ip:" + codigos.hmac("ip", ip), porIp);
    }

    boolean emisionCorreo(String correo) {
        return contar("otp:correo:" + codigos.hmac("correo", correo), porCorreo);
    }

    boolean emisionUsuario(long id) {
        return contar("otp:usuario:" + id, porUsuario);
    }

    boolean validar(String ip) {
        return contar("otp:validar:ip:" + codigos.hmac("ip", ip), validacionIp);
    }

    private boolean contar(String clave, int maximo) {
        var ahora = reloj.instant();
        Timestamp inicio = Timestamp.from(ahora);
        Timestamp vencida = Timestamp.from(ahora.minus(Duration.ofHours(1)));
        try {
            return Boolean.TRUE.equals(transaccion.execute(estado -> {
                if (incrementar(clave, maximo, inicio, vencida)) {
                    return true;
                }
                if (Boolean.TRUE.equals(jdbc.queryForObject(
                        "SELECT EXISTS (SELECT 1 FROM limite_solicitud WHERE clave = ?)", Boolean.class, clave))) {
                    return incrementar(clave, maximo, inicio, vencida);
                }
                return jdbc.update("INSERT INTO limite_solicitud VALUES (?, ?, 1)", clave, inicio) == 1;
            }));
        } catch (DuplicateKeyException e) {
            // Otra transacción creó la ventana. El incremento conserva el tope.
            return Boolean.TRUE.equals(transaccion.execute(estado -> incrementar(clave, maximo, inicio, vencida)));
        }
    }

    private boolean incrementar(String clave, int maximo, Timestamp inicio, Timestamp vencida) {
        return jdbc.update("""
                UPDATE limite_solicitud
                   SET contador = CASE WHEN ventana_inicio <= ? THEN 1 ELSE contador + 1 END,
                       ventana_inicio = CASE WHEN ventana_inicio <= ? THEN ? ELSE ventana_inicio END
                 WHERE clave = ? AND (ventana_inicio <= ? OR contador < ?)
                """, vencida, vencida, inicio, clave, vencida, maximo) == 1;
    }
}
