package com.homeolive.controlador;

import com.homeolive.acceso.CsrfFiltro;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

final class PeticionesConCsrf {

    private PeticionesConCsrf() {}

    static MockHttpServletRequestBuilder post(String ruta) {
        return MockMvcRequestBuilders.post(ruta).with(request -> {
            request.addParameter(CsrfFiltro.ATRIBUTO, CsrfFiltro.token(request.getSession()));
            return request;
        });
    }
}
