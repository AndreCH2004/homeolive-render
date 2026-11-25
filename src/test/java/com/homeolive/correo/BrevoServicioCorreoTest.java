package com.homeolive.correo;

import java.net.SocketTimeoutException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class BrevoServicioCorreoTest {

    private static final String URL = "https://api.brevo.com/v3/smtp/email";
    private final MensajeCorreo mensaje = new MensajeCorreo("destino@example.test", "Asunto", "<p>Texto</p>", "Texto");
    private MockRestServiceServer servidor;
    private BrevoServicioCorreo cliente;

    @BeforeEach
    void preparar() {
        var builder = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(builder).build();
        cliente = new BrevoServicioCorreo(builder, "clave-de-prueba", "remitente@example.test", "Homeolive");
    }

    @Test
    void enviaElContratoJsonYLeeElIdentificador() {
        servidor.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andExpect(header("api-key", "clave-de-prueba"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                    {"sender":{"email":"remitente@example.test","name":"Homeolive"},
                     "to":[{"email":"destino@example.test"}],"subject":"Asunto",
                     "htmlContent":"<p>Texto</p>","textContent":"Texto"}
                    """))
                .andRespond(withSuccess("{\"messageId\":\"correo-de-prueba\"}", MediaType.APPLICATION_JSON));
        assertThat(cliente.enviar(mensaje)).isEqualTo(new ResultadoEnvio(true, "correo-de-prueba"));
        servidor.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 429, 500, 503})
    void traduceRechazosEnUnResultadoDeFallo(int estado) {
        servidor.expect(requestTo(URL)).andRespond(withStatus(HttpStatusCode.valueOf(estado)));
        assertThat(cliente.enviar(mensaje)).isEqualTo(ResultadoEnvio.fallo());
        servidor.verify();
    }

    @Test
    void traduceTimeoutEnUnResultadoDeFallo() {
        servidor.expect(requestTo(URL)).andRespond(withException(new SocketTimeoutException()));
        assertThat(cliente.enviar(mensaje)).isEqualTo(ResultadoEnvio.fallo());
        servidor.verify();
    }
}
