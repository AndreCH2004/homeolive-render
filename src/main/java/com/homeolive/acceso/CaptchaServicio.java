package com.homeolive.acceso;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

/**
 * Verificación de Google reCAPTCHA v2 («No soy un robot») para el login.
 * <p>
 * Se activa solo si están definidas las dos claves ({@code RECAPTCHA_SITE_KEY} y {@code RECAPTCHA_SECRET}).
 * Sin claves queda desactivado, de modo que el desarrollo local y las pruebas funcionan igual que antes.
 * Si hay una sola clave, la aplicación no arranca: así no se queda sin captcha por un error de configuración.
 * Cuando está activo, cualquier fallo al consultar a Google se trata como captcha no superado.
 */
@Component
public class CaptchaServicio {

    private static final String URL_VERIFICACION = "https://www.google.com/recaptcha/api/siteverify";

    private final String claveSitio;
    private final String claveSecreta;
    private final RestClient cliente;

    public CaptchaServicio(@Value("${homeolive.recaptcha.site-key:}") String claveSitio,
                           @Value("${homeolive.recaptcha.secret:}") String claveSecreta) {
        this.claveSitio = claveSitio == null ? "" : claveSitio.trim();
        this.claveSecreta = claveSecreta == null ? "" : claveSecreta.trim();
        if (this.claveSitio.isEmpty() != this.claveSecreta.isEmpty()) {
            throw new IllegalStateException(
                    "reCAPTCHA mal configurado: define RECAPTCHA_SITE_KEY y RECAPTCHA_SECRET, o ninguna de las dos.");
        }
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(5));
        fabrica.setReadTimeout(Duration.ofSeconds(5));
        this.cliente = RestClient.builder().requestFactory(fabrica).build();
    }

    public boolean activo() {
        return !claveSitio.isEmpty();
    }

    /** Clave pública que va en el HTML de la página de login. */
    public String claveSitio() {
        return claveSitio;
    }

    /**
     * @param token respuesta del widget ({@code g-recaptcha-response})
     * @param ip    IP del visitante (opcional; Google la usa como pista)
     * @return {@code true} si el captcha está desactivado o Google confirma el token
     */
    public boolean verificar(String token, String ip) {
        if (!activo()) {
            return true;
        }
        if (token == null || token.isBlank()) {
            return false;
        }
        try {
            MultiValueMap<String, String> formulario = new LinkedMultiValueMap<>();
            formulario.add("secret", claveSecreta);
            formulario.add("response", token);
            if (ip != null && !ip.isBlank()) {
                formulario.add("remoteip", ip);
            }
            Map<String, Object> respuesta = cliente.post()
                    .uri(URL_VERIFICACION)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(formulario)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {
                    });
            return respuesta != null && Boolean.TRUE.equals(respuesta.get("success"));
        } catch (Exception e) {
            return false;
        }
    }
}
