package com.homeolive.modelo;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ControlIntentosTest {

    private final Instant inicio = Instant.parse("2026-11-25T12:00:00Z");
    private final Clock reloj = mock(Clock.class);
    private final ControlIntentos intentos = new ControlIntentos(reloj);

    @Test
    void bloqueaAlQuintoFalloYVuelveAContarAlVencerLaVentana() {
        avanzar(Duration.ZERO);
        for (int i = 1; i <= ControlIntentos.MAXIMO; i++) {
            assertThat(intentos.estaBloqueado("usuario")).isFalse();
            intentos.registrarFallo("usuario");
        }
        avanzar(Duration.ofMinutes(15).minusSeconds(1));
        assertThat(intentos.estaBloqueado("usuario")).isTrue();
        intentos.registrarFallo("usuario");
        avanzar(Duration.ofMinutes(15));
        assertThat(intentos.estaBloqueado("usuario")).isFalse();
        intentos.registrarFallo("usuario");
        assertThat(intentos.estaBloqueado("usuario")).isFalse();
    }

    @Test
    void elCupoConservaLasEntradasVigentesYLaLimpiezaRecuperaEspacio() {
        avanzar(Duration.ZERO);
        for (int i = 0; i < ControlIntentos.MAX_IDENTIFICADORES; i++) {
            intentos.registrarFallo("desconocido-" + i, false);
        }
        for (int i = 0; i < ControlIntentos.MAXIMO; i++) {
            intentos.registrarFallo("exceso", false);
        }
        assertThat(intentos.estaBloqueado("desconocido-0", false)).isFalse();
        assertThat(intentos.estaBloqueado("otro", false)).isFalse();
        assertThat(intentos.estaBloqueado("exceso", false)).isFalse();
        assertThat(intentos.estaBloqueado("cuenta-real")).isFalse();

        avanzar(Duration.ofMinutes(14));
        for (int i = 0; i < ControlIntentos.MAXIMO; i++) {
            intentos.registrarFallo("desconocido-1", false);
        }
        avanzar(Duration.ofMinutes(15));
        intentos.limpiarExpirados();
        assertThat(intentos.estaBloqueado("otro", false)).isFalse();
        assertThat(intentos.estaBloqueado("desconocido-1", false)).isFalse();
        intentos.registrarFallo("desconocido-1", false);
        assertThat(intentos.estaBloqueado("desconocido-1", false)).isTrue();
    }

    private void avanzar(Duration transcurrido) {
        when(reloj.instant()).thenReturn(inicio.plus(transcurrido));
    }
}
