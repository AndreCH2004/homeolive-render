package com.homeolive.modelo;

import java.math.BigDecimal;
import java.util.List;

public record Catalogo(List<Categoria> categorias) {

    public record Categoria(String nombre, List<Opcion> presentaciones, List<Producto> productos) {
    }

    public record Producto(Long id, String nombre, List<Opcion> presentaciones) {
    }

    public record Opcion(long id, String etiqueta, BigDecimal precio, Long idCombinacion) {
    }
}
