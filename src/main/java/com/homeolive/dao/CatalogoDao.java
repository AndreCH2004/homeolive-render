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

    /**
     * Productos activos de la categoría que aún no tienen ninguna combinación (ni activa ni deshabilitada):
     * se venden con todas las presentaciones activas de su categoría al precio de la presentación.
     */
    java.util.Set<Long> productosSinCombinaciones(long idCategoria);

    /** Producto activo de la categoría de la presentación, con ese nombre y sin ninguna combinación. */
    Optional<ProductoVendible> buscarProductoSinCombinaciones(long idPresentacion, String nombre);

    /** Crea (o devuelve) la combinación producto × presentación. */
    long obtenerOCrearCombinacion(long idProducto, long idPresentacion);
}
