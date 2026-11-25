package com.homeolive.correo;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.client.RestClient;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

@Configuration
public class CorreoConfig {

    private static final Logger log = LoggerFactory.getLogger(CorreoConfig.class);

    @Bean
    ServicioCorreo servicioCorreo(RestClient.Builder builder, Environment entorno,
            @Value("${homeolive.correo.brevo-api-key}") String clave,
            @Value("${homeolive.correo.remitente}") String remitente,
            @Value("${homeolive.correo.remitente-nombre}") String nombre) {
        if (produccion(entorno) && (clave.isBlank() || remitente.isBlank())) {
            throw new IllegalStateException("Define BREVO_API_KEY y EMAIL_FROM.");
        }
        if (clave.isBlank() || remitente.isBlank()) {
            return mensaje -> {
                log.warn("El envío de correo está deshabilitado.");
                return ResultadoEnvio.fallo();
            };
        }
        var fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(5));
        fabrica.setReadTimeout(Duration.ofSeconds(10));
        return new BrevoServicioCorreo(builder.requestFactory(fabrica), clave, remitente, nombre);
    }

    @Bean
    public byte[] claveHmac(Environment entorno, @Value("${homeolive.otp.hmac-secret}") String secreto) {
        byte[] bytes = secreto.getBytes(StandardCharsets.UTF_8);
        if (!secreto.isBlank() && bytes.length >= 32) {
            return bytes;
        }
        if (produccion(entorno)) {
            throw new IllegalStateException("Define OTP_HMAC_SECRET con al menos 32 bytes.");
        }
        log.warn("Se usará una clave OTP temporal para esta ejecución.");
        bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    private boolean produccion(Environment entorno) {
        return entorno.acceptsProfiles(Profiles.of("prod", "postgres"));
    }

    // La resolución de vistas MVC usa su propio motor autoconfigurado.
    @Bean(defaultCandidate = false)
    SpringTemplateEngine motorCorreo() {
        SpringTemplateEngine motor = new SpringTemplateEngine();
        motor.addTemplateResolver(resolver(TemplateMode.HTML, ".html", "html/*"));
        motor.addTemplateResolver(resolver(TemplateMode.TEXT, ".txt", "texto/*"));
        return motor;
    }

    private ClassLoaderTemplateResolver resolver(TemplateMode modo, String extension, String patron) {
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/correo/");
        resolver.setSuffix(extension);
        resolver.setTemplateMode(modo);
        resolver.setResolvablePatterns(Set.of(patron));
        resolver.setCharacterEncoding("UTF-8");
        return resolver;
    }

    @Bean
    ThreadPoolTaskExecutor ejecutorCorreo() {
        var ejecutor = new ThreadPoolTaskExecutor();
        ejecutor.setCorePoolSize(2);
        ejecutor.setMaxPoolSize(2);
        ejecutor.setQueueCapacity(32);
        ejecutor.setThreadNamePrefix("correo-");
        return ejecutor;
    }
}
