package com.homeolive.dao.jdbc;

import static com.homeolive.dao.jdbc.ValoresJdbc.intNullable;
import static com.homeolive.dao.jdbc.ValoresJdbc.longNullable;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.util.List;

@Repository
public class ProductosDaoJdbc {

    public record Producto(long id, String nombre, Long idCategoria, String categoria, boolean activo) {}

    /**
     * {@code precio} es el precio efectivo de venta: el propio de la combinación ({@code precioPropio}) o, si no
     * tiene, el de la presentación de la categoría ({@code precioPresentacion}).
     */
    public record Combinacion(Long id, long idPresentacion, String etiqueta, BigDecimal precio,
                              BigDecimal precioPropio, BigDecimal precioPresentacion, boolean habilitable,
                              boolean activa, Integer stock, Integer stockMinimo) {
        public boolean stockBajo() {
            return stock != null && (stock < 0 || (stockMinimo != null && stock <= stockMinimo));
        }

        public boolean tienePrecioPropio() {
            return precioPropio != null;
        }
    }

    public record Insumo(long id, String nombre, String unidad, BigDecimal stock, BigDecimal stockMinimo,
                         boolean activo) {}

    private final JdbcTemplate jdbc;

    public ProductosDaoJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Producto> productos() {
        return jdbc.query("""
                SELECT p.id_producto, p.nombre_producto, p.id_categoria, c.nombre_categoria, p.activo
                FROM producto p LEFT JOIN categoria_producto c USING (id_categoria)
                ORDER BY LOWER(p.nombre_producto), p.id_producto
                """, (rs, fila) -> new Producto(rs.getLong(1), rs.getString(2), longNullable(rs, 3),
                rs.getString(4), rs.getBoolean(5)));
    }

    public boolean existeNombre(String nombre, long excluir) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM producto WHERE LOWER(nombre_producto) = LOWER(?) AND id_producto <> ?)
                """, Boolean.class, nombre, excluir));
    }

    public long crearProducto(String nombre, long categoria) {
        KeyHolder claves = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO producto (nombre_producto, id_categoria) VALUES (?, ?)", new String[]{"id_producto"});
            ps.setString(1, nombre);
            ps.setLong(2, categoria);
            return ps;
        }, claves);
        return ClavesGeneradas.id(claves, "id_producto");
    }

    public int editarProducto(long id, String nombre, long categoria) {
        return jdbc.update("UPDATE producto SET nombre_producto = ?, id_categoria = ? WHERE id_producto = ?",
                nombre, categoria, id);
    }

    public int estadoProducto(long id, boolean activo) {
        return jdbc.update("UPDATE producto SET activo = ? WHERE id_producto = ?", activo, id);
    }

    public List<Combinacion> combinaciones(long producto) {
        return jdbc.query("""
                SELECT m.id_medicina_talonario, cp.id_presentacion, cp.presentacion, cp.unidad_medida,
                       COALESCE(m.precio_unitario, cp.precio_unitario),
                       (cp.id_categoria = p.id_categoria AND cp.activo AND c.activo),
                       m.activo, m.stock, m.stock_minimo, m.precio_unitario, cp.precio_unitario
                FROM producto p CROSS JOIN categoria_presentacion cp
                JOIN categoria_producto c ON c.id_categoria = cp.id_categoria
                LEFT JOIN medicina_talonario m ON m.id_producto = p.id_producto
                    AND m.id_presentacion = cp.id_presentacion
                WHERE p.id_producto = ? AND (m.id_medicina_talonario IS NOT NULL
                    OR (cp.id_categoria = p.id_categoria AND cp.activo AND c.activo))
                ORDER BY cp.presentacion, cp.unidad_medida, cp.id_presentacion
                """, (rs, fila) -> new Combinacion(longNullable(rs, 1), rs.getLong(2),
                rs.getInt(3) + " " + rs.getString(4), rs.getBigDecimal(5), rs.getBigDecimal(10),
                rs.getBigDecimal(11), rs.getBoolean(6), rs.getBoolean(7), intNullable(rs, 8), intNullable(rs, 9)),
                producto);
    }

    /** {@code precio = null} vuelve a usar el precio de la presentación. */
    public int fijarPrecio(long medicina, BigDecimal precio) {
        return jdbc.update("UPDATE medicina_talonario SET precio_unitario = ? WHERE id_medicina_talonario = ?",
                precio, medicina);
    }

    public boolean bloquearProducto(long id) {
        return !jdbc.queryForList("SELECT id_producto FROM producto WHERE id_producto = ? FOR UPDATE",
                Long.class, id).isEmpty();
    }

    public void crearCombinacion(long producto, long presentacion) {
        jdbc.update("INSERT INTO medicina_talonario (id_producto, id_presentacion) VALUES (?, ?)", producto, presentacion);
    }

    public void estadoCombinacion(long id, boolean activa) {
        jdbc.update("UPDATE medicina_talonario SET activo = ? WHERE id_medicina_talonario = ?", activa, id);
    }

    public List<Insumo> insumos() {
        return jdbc.query("""
                SELECT id_insumo_empaquetado, nombre, unidad, stock, stock_minimo, activo
                FROM insumo_empaquetado ORDER BY LOWER(nombre), id_insumo_empaquetado
                """, (rs, fila) -> new Insumo(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBoolean(6)));
    }

    public void crearInsumo(String nombre, String unidad, BigDecimal stock, BigDecimal minimo) {
        jdbc.update("INSERT INTO insumo_empaquetado (nombre, unidad, stock, stock_minimo) VALUES (?, ?, ?, ?)",
                nombre, unidad, stock, minimo);
    }

    public int editarInsumo(long id, String nombre, String unidad, BigDecimal minimo) {
        return jdbc.update("UPDATE insumo_empaquetado SET nombre = ?, unidad = ?, stock_minimo = ? WHERE id_insumo_empaquetado = ?",
                nombre, unidad, minimo, id);
    }

    public int estadoInsumo(long id, boolean activo) {
        return jdbc.update("UPDATE insumo_empaquetado SET activo = ? WHERE id_insumo_empaquetado = ?", activo, id);
    }

    public int ajustarInsumo(long id, BigDecimal cantidad) {
        return jdbc.update("""
                UPDATE insumo_empaquetado SET stock = stock + ?
                WHERE id_insumo_empaquetado = ? AND stock + ? BETWEEN 0 AND 99999999.99
                """, cantidad, id, cantidad);
    }
}
