package com.homeolive.controlador;

import com.homeolive.acceso.AccesoInterceptor;
import com.homeolive.acceso.Rol;
import com.homeolive.acceso.Vista;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static com.homeolive.controlador.PeticionesConCsrf.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Autorización: cada rol solo entra a sus vistas, y las acciones POST tienen la misma protección. */
class AccesoPorRolTest extends PruebaIntegracion {

    @Autowired @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping rutas;

    @Test
    void todosLosControladoresDeclaranComoSeAutorizaCadaRuta() {
        assertThat(rutas.getHandlerMethods()).isNotEmpty();
        rutas.getHandlerMethods().forEach((mapeo, metodo) -> {
            assertThat(mapeo.getPatternValues()).isNotEmpty();
            Set<RequestMethod> metodos = mapeo.getMethodsCondition().getMethods();
            var verbos = metodos.isEmpty() ? Set.of("*") : metodos.stream().map(RequestMethod::name).toList();
            for (String ruta : mapeo.getPatternValues()) {
                for (String verbo : verbos) {
                    assertThat(AccesoInterceptor.esPublica(ruta, verbo) || AccesoInterceptor.esCompartida(ruta, verbo)
                            || Vista.porRuta(ruta).isPresent())
                            .as("%s %s (%s)", verbo, ruta, metodo)
                            .isTrue();
                }
            }
        });
    }

    @ParameterizedTest
    @EnumSource(Rol.class)
    void matrizDeVistasYAccionesPorRol(Rol rol) throws Exception {
        MockHttpSession sesion = entrarComo(rol);
        Set<Vista> exclusivas = switch (rol) {
            case VENDEDOR -> Set.of(Vista.REGISTRO_PEDIDOS, Vista.CLIENTES_PEDIDOS);
            case AGENTE_FINANZAS -> Set.of(Vista.RESUMEN_VENTAS);
            case QUIMICO_FARMACEUTICO -> Set.of(Vista.PEDIDOS_PENDIENTES);
            case GESTOR_ENVIOS -> Set.of(Vista.ENVIOS_PENDIENTES);
            case ADMINISTRADOR -> Set.of(Vista.ADMIN_CLIENTES, Vista.ADMIN_PEDIDOS, Vista.ADMIN_EMPLEADOS,
                    Vista.ADMIN_PRODUCTOS, Vista.CATEGORIAS_PRESENTACIONES, Vista.CLIENTES_PEDIDOS,
                    Vista.RESUMEN_PEDIDOS, Vista.RESUMEN_VENTAS);
        };
        for (Vista vista : Vista.values()) {
            boolean permitido = exclusivas.contains(vista) || vista == Vista.INICIO || vista == Vista.MI_CUENTA;
            mvc.perform(get(vista.ruta()).session(sesion)).andExpect(status().is(permitido ? 200 : 403));
        }
        verificarPost(sesion, "/registro-pedidos", exclusivas.contains(Vista.REGISTRO_PEDIDOS), 200);
        verificarPost(sesion, "/pedidos-pendientes/0/listo", exclusivas.contains(Vista.PEDIDOS_PENDIENTES), 302);
        verificarPost(sesion, "/envios-pendientes/0/entregado", exclusivas.contains(Vista.ENVIOS_PENDIENTES), 302);
        verificarPost(sesion, "/admin-clientes/0/eliminar", exclusivas.contains(Vista.ADMIN_CLIENTES), 302);
        mvc.perform(get("/reportes/exportar").session(sesion))
                .andExpect(status().is(rol == Rol.ADMINISTRADOR ? 200 : 403));
        mvc.perform(get("/catalogo").session(sesion)).andExpect(status().isOk());
        mvc.perform(get("/admin-clientes/accion-sin-politica").session(sesion)).andExpect(status().isForbidden());
        verificarPost(sesion, "/accion-sin-politica", false, 200);
    }

    private void verificarPost(MockHttpSession sesion, String ruta, boolean permitido, int estadoPermitido)
            throws Exception {
        mvc.perform(post(ruta).session(sesion)).andExpect(status().is(permitido ? estadoPermitido : 403));
    }

    @Test
    void elVendedorSoloVeSusVistas() throws Exception {
        MockHttpSession sesion = entrarComo(Rol.VENDEDOR);
        mvc.perform(get("/inicio").session(sesion))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("registro-pedidos")))
                .andExpect(content().string(containsString("clientes-pedidos")))
                .andExpect(content().string(not(containsString("admin-clientes"))))
                .andExpect(content().string(not(containsString("envios-pendientes"))));
        mvc.perform(get("/registro-pedidos").session(sesion)).andExpect(status().isOk());
        mvc.perform(get("/clientes-pedidos").session(sesion)).andExpect(status().isOk());
        mvc.perform(get("/admin-clientes").session(sesion)).andExpect(status().isForbidden());
        mvc.perform(get("/resumen-ventas").session(sesion)).andExpect(status().isForbidden());
    }

    @Test
    void lasAccionesDeEscrituraNoSePuedenSaltarseConUnPost() throws Exception {
        MockHttpSession vendedor = entrarComo(Rol.VENDEDOR);
        mvc.perform(post("/admin-clientes/1/eliminar").session(vendedor)).andExpect(status().isForbidden());
        mvc.perform(post("/admin-clientes").session(vendedor).param("nombre", "X")).andExpect(status().isForbidden());
        mvc.perform(post("/admin-pedidos/1/eliminar").session(vendedor)).andExpect(status().isForbidden());
        mvc.perform(post("/categorias-presentaciones/categorias/1/editar").session(vendedor).param("nombre", "X")).andExpect(status().isForbidden());
        mvc.perform(post("/categorias-presentaciones/presentaciones/1/eliminar").session(vendedor)).andExpect(status().isForbidden());
        mvc.perform(post("/envios-pendientes/1/entregado").session(vendedor)).andExpect(status().isForbidden());
        mvc.perform(post("/pedidos-pendientes/1/listo").session(vendedor)).andExpect(status().isForbidden());

        MockHttpSession quimico = entrarComo(Rol.QUIMICO_FARMACEUTICO);
        mvc.perform(post("/envios-pendientes/1/entregado").session(quimico)).andExpect(status().isForbidden());
        mvc.perform(post("/registro-pedidos").session(quimico)).andExpect(status().isForbidden());

        MockHttpSession gestor = entrarComo(Rol.GESTOR_ENVIOS);
        mvc.perform(post("/pedidos-pendientes/1/listo").session(gestor)).andExpect(status().isForbidden());
    }

    @Test
    void elAgenteDeFinanzasSoloConsultaLasVentas() throws Exception {
        MockHttpSession sesion = entrarComo(Rol.AGENTE_FINANZAS);
        mvc.perform(get("/resumen-ventas").session(sesion))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Exportar"))));
        mvc.perform(get("/resumen-pedidos").session(sesion)).andExpect(status().isForbidden());
        mvc.perform(get("/admin-pedidos").session(sesion)).andExpect(status().isForbidden());
        mvc.perform(get("/reportes/exportar").session(sesion)).andExpect(status().isForbidden());
    }

    @Test
    void elQuimicoSoloVeLosPedidosPendientes() throws Exception {
        MockHttpSession sesion = entrarComo(Rol.QUIMICO_FARMACEUTICO);
        mvc.perform(get("/pedidos-pendientes").session(sesion)).andExpect(status().isOk());
        mvc.perform(get("/envios-pendientes").session(sesion)).andExpect(status().isForbidden());
    }

    @Test
    void elGestorSoloVeLosEnvios() throws Exception {
        MockHttpSession sesion = entrarComo(Rol.GESTOR_ENVIOS);
        mvc.perform(get("/envios-pendientes").session(sesion)).andExpect(status().isOk());
        mvc.perform(get("/pedidos-pendientes").session(sesion)).andExpect(status().isForbidden());
    }

    @Test
    void elAdministradorAccedeASusVistasYEsElUnicoQueExporta() throws Exception {
        MockHttpSession sesion = entrarComo(Rol.ADMINISTRADOR);
        for (String ruta : new String[]{"/inicio", "/admin-clientes", "/admin-pedidos", "/categorias-presentaciones",
                "/clientes-pedidos", "/resumen-pedidos", "/resumen-ventas", "/admin-empleados", "/admin-productos"}) {
            mvc.perform(get(ruta).session(sesion)).andExpect(status().isOk());
        }
        mvc.perform(get("/resumen-ventas").session(sesion)).andExpect(content().string(containsString("Exportar")));
        mvc.perform(get("/inicio").session(sesion))
                .andExpect(content().string(containsString(">VENTAS</p>")))
                .andExpect(content().string(not(containsString(">LABORATORIO</p>"))))
                .andExpect(content().string(not(containsString(">ENVÍOS</p>"))))
                .andExpect(content().string(containsString(">FINANZAS</p>")))
                .andExpect(content().string(containsString(">ADMINISTRACIÓN</p>")))
                .andExpect(content().string(containsString(">CUENTA</p>")));
    }

    @Test
    void elAdministradorNoHaceLasTareasOperativasDeOtrosRoles() throws Exception {
        MockHttpSession sesion = entrarComo(Rol.ADMINISTRADOR);
        for (String ruta : new String[]{"/registro-pedidos", "/pedidos-pendientes", "/envios-pendientes"}) {
            mvc.perform(get(ruta).session(sesion)).andExpect(status().isForbidden());
        }
        mvc.perform(post("/registro-pedidos").session(sesion)).andExpect(status().isForbidden());
        mvc.perform(post("/pedidos-pendientes/1/listo").session(sesion)).andExpect(status().isForbidden());
        mvc.perform(post("/envios-pendientes/1/entregado").session(sesion)).andExpect(status().isForbidden());
        mvc.perform(get("/inicio").session(sesion))
                .andExpect(content().string(not(containsString("href=\"/registro-pedidos\""))))
                .andExpect(content().string(not(containsString("href=\"/pedidos-pendientes\""))))
                .andExpect(content().string(not(containsString("href=\"/envios-pendientes\""))));
    }

    @Test
    void elCatalogoEnJsonEstaDisponibleParaCualquierUsuarioAutenticado() throws Exception {
        mvc.perform(get("/catalogo").session(entrarComo(Rol.VENDEDOR)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Flores de Bach")))
                .andExpect(content().string(containsString("30 ml")));
    }
}
