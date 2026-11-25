package com.homeolive.cuenta;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CodigosCuentaTest {

    @Test
    void generaSeisDigitosInclusoConCerosAlInicio() {
        var codigos = new CodigosCuenta(new byte[32]);
        assertThat(CodigosCuenta.formatear(27)).isEqualTo("000027");
        assertThat(CodigosCuenta.formatear(0)).isEqualTo("000000");
        for (int i = 0; i < 100; i++) {
            assertThat(codigos.codigo()).matches("[0-9]{6}");
        }
    }
}
