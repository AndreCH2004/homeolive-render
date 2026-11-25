package com.homeolive.correo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

class CorreoConfigTest {

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withUserConfiguration(CorreoConfig.class)
            .withBean(RestClient.Builder.class, RestClient::builder)
            .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("postgres"));

    @ParameterizedTest
    @ValueSource(strings = {"homeolive.correo.brevo-api-key=", "homeolive.correo.remitente="})
    void postgresFallaSiFaltaLaConfiguracionBrevo(String propiedad) {
        contexto.withPropertyValues("homeolive.correo.brevo-api-key=simulada", "homeolive.correo.remitente=origen@example.test",
                        "homeolive.correo.remitente-nombre=Homeolive", "homeolive.otp.hmac-secret=" + "s".repeat(32))
                .withPropertyValues(propiedad).run(ctx -> assertThat(ctx.getStartupFailure())
                        .hasRootCauseMessage("Define BREVO_API_KEY y EMAIL_FROM."));
    }

    @Test
    void postgresFallaSiFaltaElSecretoHmac() {
        contexto.withPropertyValues("homeolive.correo.brevo-api-key=simulada", "homeolive.correo.remitente=origen@example.test",
                        "homeolive.correo.remitente-nombre=Homeolive", "homeolive.otp.hmac-secret=")
                .run(ctx -> assertThat(ctx.getStartupFailure())
                        .hasRootCauseMessage("Define OTP_HMAC_SECRET con al menos 32 bytes."));
    }
}
