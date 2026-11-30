package com.homeolive.modelo;

import com.homeolive.cuenta.LimpiezaCuenta;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Las tareas programadas dejan constancia en el log (visible en Render → Logs) sin datos personales. */
@ExtendWith(OutputCaptureExtension.class)
class TareasProgramadasLogTest {

    @Test
    void laLimpiezaDeCuentaRegistraCuantasFilasVencidasElimino(CapturedOutput salida) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(startsWith("DELETE FROM otp_desafio"), any(Object[].class))).thenReturn(2);
        when(jdbc.update(startsWith("DELETE FROM autorizacion_clave"), any(Object[].class))).thenReturn(0);
        when(jdbc.update(startsWith("DELETE FROM limite_solicitud"), any(Object[].class))).thenReturn(1);
        LimpiezaCuenta limpieza = new LimpiezaCuenta(jdbc, Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC));

        limpieza.programada();

        assertThat(salida.getOut())
                .contains("Tarea programada LimpiezaCuenta: 3 filas vencidas eliminadas")
                .contains("otp_desafio=2, autorizacion_clave=0, limite_solicitud=1");
    }

    @Test
    void laLimpiezaDeCuentaTambienRegistraCuandoNoHayNadaQueBorrar(CapturedOutput salida) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        LimpiezaCuenta limpieza = new LimpiezaCuenta(jdbc, Clock.systemUTC());

        limpieza.programada();

        assertThat(salida.getOut()).contains("Tarea programada LimpiezaCuenta: 0 filas vencidas eliminadas");
    }

    @Test
    void elControlDeIntentosRegistraLosBloqueosLiberadosSinMostrarUsuarios(CapturedOutput salida) {
        Clock reloj = mock(Clock.class);
        Instant inicio = Instant.parse("2026-11-30T12:00:00Z");
        when(reloj.instant()).thenReturn(inicio);
        ControlIntentos intentos = new ControlIntentos(reloj);
        intentos.registrarFallo("usuario-secreto");
        intentos.registrarFallo("otro-usuario");

        when(reloj.instant()).thenReturn(inicio.plus(Duration.ofMinutes(16)));
        intentos.limpiarExpirados();

        assertThat(salida.getOut())
                .contains("Tarea programada ControlIntentos: 2 registros de intentos vencidos liberados")
                .doesNotContain("usuario-secreto");
    }

    @Test
    void elControlDeIntentosNoEscribeCadaMinutoSiNoLiberoNada(CapturedOutput salida) {
        ControlIntentos intentos = new ControlIntentos(Clock.systemUTC());

        intentos.limpiarExpirados();

        assertThat(salida.getOut()).doesNotContain("Tarea programada ControlIntentos");
    }
}
