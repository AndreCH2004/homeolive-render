package com.homeolive.controlador;

import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Endpoint de salud para el monitoreo (health check de Render y UptimeRobot). */
class MonitoreoTest extends PruebaIntegracion {

    @Test
    void elEstadoDeSaludRespondeSinIniciarSesionYSinDetallesInternos() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(content().string(not(containsString("components"))))
                .andExpect(header().string("X-Frame-Options", "DENY"));
    }

    @Test
    void losDemasEndpointsDeActuatorNoEstanExpuestos() throws Exception {
        for (String ruta : new String[] {"/actuator/env", "/actuator/beans", "/actuator/configprops",
                "/actuator/loggers", "/actuator/heapdump", "/actuator/info"}) {
            mvc.perform(get(ruta)).andExpect(result -> {
                int codigo = result.getResponse().getStatus();
                if (codigo == 200) {
                    throw new AssertionError(ruta + " no debería estar expuesto");
                }
            });
        }
    }
}
