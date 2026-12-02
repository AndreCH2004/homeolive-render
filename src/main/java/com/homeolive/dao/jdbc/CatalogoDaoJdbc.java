package com.homeolive.dao.jdbc;

import static com.homeolive.dao.jdbc.ValoresJdbc.longNullable;

import com.homeolive.dao.CatalogoDao;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class CatalogoDaoJdbc implements CatalogoDao {

    private final NamedParameterJdbcTemplate jdbc;

    public CatalogoDaoJdbc(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<ProductoVendible> listarProductosVendibles(long idCategoria) {
        return jdbc.query("""
                SELECT p.id_producto, p.nombre_producto, cp.id_presentacion,
                       CASE WHEN cp.id_presentacion IS NOT NULL THEN m.id_medicina_talonario END AS medicina,
                       CASE WHEN cp.id_presentacion IS NOT NULL
                            THEN COALESCE(m.precio_unitario, cp.precio_unitario) END AS precio
                FROM producto p
                LEFT JOIN medicina_talonario m ON m.id_producto = p.id_producto AND m.activo
                LEFT JOIN categoria_presentacion cp ON cp.id_presentacion = m.id_presentacion
                    AND cp.id_categoria = p.id_categoria AND cp.activo
                WHERE p.id_categoria = :categoria AND p.activo
                ORDER BY LOWER(p.nombre_producto), p.id_producto, cp.id_presentacion
                """, new MapSqlParameterSource("categoria", idCategoria), (rs, fila) -> new ProductoVendible(
                rs.getLong("id_producto"), rs.getString("nombre_producto"),
                longNullable(rs, "id_presentacion"), longNullable(rs, "medicina"), rs.getBigDecimal("precio")));
    }

    @Override
    public Optional<ProductoVendible> buscarCombinacionVendible(long idPresentacion, String nombre) {
        return jdbc.query("""
                SELECT p.id_producto, p.nombre_producto, m.id_medicina_talonario,
                       COALESCE(m.precio_unitario, cp.precio_unitario)
                FROM categoria_presentacion cp
                JOIN medicina_talonario m ON m.id_presentacion = cp.id_presentacion
                JOIN producto p ON p.id_producto = m.id_producto AND p.id_categoria = cp.id_categoria
                WHERE cp.id_presentacion = :presentacion AND m.activo AND p.activo
                  AND LOWER(p.nombre_producto) = LOWER(:nombre)
                ORDER BY CASE WHEN p.nombre_producto = :nombre THEN 0 ELSE 1 END, p.id_producto
                """, new MapSqlParameterSource("presentacion", idPresentacion).addValue("nombre", nombre),
                (rs, fila) -> new ProductoVendible(rs.getLong(1), rs.getString(2), idPresentacion, rs.getLong(3),
                        rs.getBigDecimal(4)))
                .stream().findFirst();
    }

    @Override
    public boolean permiteProductoDeCategoria(long idCategoria, long idPresentacion, String nombreCategoria) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT NOT EXISTS (
                    SELECT 1 FROM producto WHERE id_categoria = :categoria AND activo
                ) AND NOT EXISTS (
                    SELECT 1 FROM producto p
                    LEFT JOIN medicina_talonario m ON p.id_producto = m.id_producto
                        AND m.id_presentacion = :presentacion
                    WHERE LOWER(p.nombre_producto) = LOWER(:nombre)
                      AND (NOT p.activo OR p.id_categoria IS NOT NULL OR m.activo = FALSE)
                )
                """, new MapSqlParameterSource("categoria", idCategoria).addValue("presentacion", idPresentacion)
                .addValue("nombre", nombreCategoria), Boolean.class));
    }

    @Override
    public long obtenerOCrearMedicina(String nombreProducto, long idPresentacion) {
        return obtenerOCrearCombinacion(obtenerOCrearProducto(nombreProducto), idPresentacion);
    }

    @Override
    public java.util.Set<Long> productosSinCombinaciones(long idCategoria) {
        return new java.util.HashSet<>(jdbc.queryForList("""
                SELECT p.id_producto FROM producto p
                WHERE p.id_categoria = :categoria AND p.activo
                  AND NOT EXISTS (SELECT 1 FROM medicina_talonario m WHERE m.id_producto = p.id_producto)
                """, new MapSqlParameterSource("categoria", idCategoria), Long.class));
    }

    @Override
    public Optional<ProductoVendible> buscarProductoSinCombinaciones(long idPresentacion, String nombre) {
        return jdbc.query("""
                SELECT p.id_producto, p.nombre_producto, cp.precio_unitario
                FROM categoria_presentacion cp
                JOIN categoria_producto c ON c.id_categoria = cp.id_categoria AND c.activo
                JOIN producto p ON p.id_categoria = cp.id_categoria AND p.activo
                WHERE cp.id_presentacion = :presentacion AND cp.activo
                  AND LOWER(p.nombre_producto) = LOWER(:nombre)
                  AND NOT EXISTS (SELECT 1 FROM medicina_talonario m WHERE m.id_producto = p.id_producto)
                ORDER BY p.id_producto
                """, new MapSqlParameterSource("presentacion", idPresentacion).addValue("nombre", nombre),
                (rs, fila) -> new ProductoVendible(rs.getLong(1), rs.getString(2), idPresentacion, null,
                        rs.getBigDecimal(3)))
                .stream().findFirst();
    }

    @Override
    public long obtenerOCrearCombinacion(long idProducto, long idPresentacion) {
        Optional<Long> existente = buscarMedicina(idProducto, idPresentacion);
        if (existente.isPresent()) {
            return existente.get();
        }
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("producto", idProducto)
                .addValue("presentacion", idPresentacion);
        try {
            KeyHolder claves = new GeneratedKeyHolder();
            jdbc.update("INSERT INTO medicina_talonario (id_producto, id_presentacion) VALUES (:producto, :presentacion)",
                    p, claves);
            return ClavesGeneradas.id(claves, "id_medicina_talonario");
        } catch (DuplicateKeyException e) {
            // Otro registro simultáneo la creó primero.
            return buscarMedicina(idProducto, idPresentacion).orElseThrow(() -> e);
        }
    }

    private long obtenerOCrearProducto(String nombre) {
        Optional<Long> existente = buscarProducto(nombre);
        if (existente.isPresent()) {
            return existente.get();
        }
        try {
            KeyHolder claves = new GeneratedKeyHolder();
            jdbc.update("INSERT INTO producto (nombre_producto) VALUES (:nombre)",
                    new MapSqlParameterSource("nombre", nombre), claves);
            return ClavesGeneradas.id(claves, "id_producto");
        } catch (DuplicateKeyException e) {
            return buscarProducto(nombre).orElseThrow(() -> e);
        }
    }

    private Optional<Long> buscarProducto(String nombre) {
        List<Long> ids = jdbc.queryForList("SELECT id_producto FROM producto WHERE LOWER(nombre_producto) = LOWER(:nombre)",
                new MapSqlParameterSource("nombre", nombre), Long.class);
        return ids.stream().findFirst();
    }

    private Optional<Long> buscarMedicina(long idProducto, long idPresentacion) {
        List<Long> ids = jdbc.queryForList("""
                SELECT id_medicina_talonario FROM medicina_talonario
                WHERE id_producto = :producto AND id_presentacion = :presentacion
                """, new MapSqlParameterSource().addValue("producto", idProducto)
                .addValue("presentacion", idPresentacion), Long.class);
        return ids.stream().findFirst();
    }
}
