package com.homeolive.correo;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

public class BrevoServicioCorreo implements ServicioCorreo {

    private static final Logger log = LoggerFactory.getLogger(BrevoServicioCorreo.class);
    private final RestClient cliente;
    private final String clave;
    private final Map<String, String> remitente;

    public BrevoServicioCorreo(RestClient.Builder builder, String clave, String correo, String nombre) {
        this.cliente = builder.build();
        this.clave = clave;
        this.remitente = Map.of("email", correo, "name", nombre);
    }

    @Override
    public ResultadoEnvio enviar(MensajeCorreo mensaje) {
        try {
            var respuesta = cliente.post().uri("https://api.brevo.com/v3/smtp/email")
                    .header("api-key", clave)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("sender", remitente, "to", List.of(Map.of("email", mensaje.destinatario())),
                            "subject", mensaje.asunto(), "htmlContent", mensaje.html(), "textContent", mensaje.texto()))
                    .retrieve().toEntity(new ParameterizedTypeReference<Map<String, Object>>() {});
            if (respuesta.getStatusCode().is2xxSuccessful()) {
                Object id = respuesta.getBody() == null ? null : respuesta.getBody().get("messageId");
                return new ResultadoEnvio(true, id instanceof String valor ? valor : null);
            }
        } catch (RestClientResponseException e) {
            log.warn("El proveedor de correo rechazó el envío ({})", e.getStatusCode().value());
        } catch (RuntimeException e) {
            log.warn("No se pudo completar la solicitud al proveedor de correo.");
        }
        return ResultadoEnvio.fallo();
    }
}
