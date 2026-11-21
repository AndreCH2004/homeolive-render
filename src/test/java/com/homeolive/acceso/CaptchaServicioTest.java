package com.homeolive.acceso;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Casos de CaptchaServicio que no necesitan llamar a Google. */
class CaptchaServicioTest {

    @Test
    void sinClavesQuedaDesactivadoYDejaPasar() {
        CaptchaServicio servicio = new CaptchaServicio("", "");
        assertThat(servicio.activo()).isFalse();
        assertThat(servicio.verificar("", null)).isTrue();
    }

    @Test
    void conClavesExigeTokenSinLlamarAGoogle() {
        CaptchaServicio servicio = new CaptchaServicio("sitio", "secreta");
        assertThat(servicio.activo()).isTrue();
        assertThat(servicio.claveSitio()).isEqualTo("sitio");
        assertThat(servicio.verificar("", "1.2.3.4")).isFalse();
        assertThat(servicio.verificar("   ", "1.2.3.4")).isFalse();
        assertThat(servicio.verificar(null, "1.2.3.4")).isFalse();
    }

    @Test
    void unaSolaClaveEsUnErrorDeConfiguracion() {
        assertThatThrownBy(() -> new CaptchaServicio("sitio", "")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CaptchaServicio("", "secreta")).isInstanceOf(IllegalStateException.class);
    }
}
