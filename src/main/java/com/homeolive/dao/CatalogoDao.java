package com.homeolive.dao;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface CatalogoDao {

    /** {@code precio}: el de la combinación o, si no tiene, el de la presentación (null si no hay combinación). */
    record ProductoVendible(long id, String nombre, Long idPresentacion, Long idMedicina, BigDecimal precio) {}

    List<ProductoVendible> listarProductosVendibles(long idCategoria);

    Optional<ProductoVendible> buscarCombinacionVendible(long idPresentacion, String nombre);

    boolean permiteProductoDeCategoria(long idCategoria, long idPresentacion, String nombreCategoria);

    /** Crea la combinación para el producto implícito de una categoría sin productos activos. */
    long obtenerOCrearMedicina(String nombreProducto, long idPresentacion);
}
