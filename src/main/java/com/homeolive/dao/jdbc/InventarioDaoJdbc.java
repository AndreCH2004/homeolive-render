package com.homeolive.dao.jdbc;

import static com.homeolive.dao.jdbc.ValoresJdbc.intNullable;
import static com.homeolive.dao.jdbc.ValoresJdbc.longNullable;

import com.homeolive.modelo.ReglaNegocioException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public class InventarioDaoJdbc {

    public record Movimiento(String tipo, int cantidad, int stockResultante, String motivo,
                             Long idPedido, Long idUsuario, LocalDateTime creadoEn) {}

    private record Seguimiento(Integer stock) {}

    private final JdbcTemplate jdbc;

    public InventarioDaoJdbc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Movimiento> historial(long medicina) {
        return jdbc.query("""
                SELECT tipo, cantidad, stock_resultante, motivo, id_pedido, id_usuario, creado_en
                FROM movimiento_inventario WHERE id_medicina_talonario = ?
                ORDER BY creado_en DESC, id DESC LIMIT 20
                """, (rs, fila) -> new Movimiento(rs.getString("tipo"), rs.getInt("cantidad"),
                rs.getInt("stock_resultante"), rs.getString("motivo"), longNullable(rs, "id_pedido"),
                longNullable(rs, "id_usuario"), rs.getObject("creado_en", LocalDateTime.class)), medicina);
    }

    public Integer bloquearYLeerStock(long medicina) {
        return jdbc.query("""
                SELECT stock FROM medicina_talonario WHERE id_medicina_talonario = ? FOR UPDATE
                """, (rs, fila) -> new Seguimiento(intNullable(rs, 1)), medicina).stream().findFirst()
                .orElseThrow(() -> new ReglaNegocioException("La combinación no existe.")).stock();
    }

    public void configurarStock(long medicina, Integer stock, Integer minimo) {
        jdbc.update("UPDATE medicina_talonario SET stock = ?, stock_minimo = ? WHERE id_medicina_talonario = ?",
                stock, minimo, medicina);
    }

    /** Se ejecuta dentro de la transacción que registra el pedido o la operación administrativa. */
    public void mover(long medicina, String tipo, int cantidad, String motivo,
                      Long pedido, Long usuario, boolean requiereSeguimiento) {
        if (requiereSeguimiento) {
            Integer stock = bloquearYLeerStock(medicina);
            if (stock == null) {
                throw new ReglaNegocioException("Activa el seguimiento de stock de la combinación.");
            }
            long resultado = (long) stock + cantidad;
            if (resultado > Integer.MAX_VALUE || resultado < Integer.MIN_VALUE) {
                throw new ReglaNegocioException("El stock resultante está fuera del rango permitido.");
            }
        }
        // El UPDATE mantiene bloqueado el saldo hasta registrar el movimiento en la misma transacción.
        int filas = jdbc.update("""
                UPDATE medicina_talonario SET stock = stock + ?
                WHERE id_medicina_talonario = ? AND stock IS NOT NULL
                """, cantidad, medicina);
        if (filas == 0) {
            return;
        }
        jdbc.update("""
                INSERT INTO movimiento_inventario
                    (id_medicina_talonario, tipo, cantidad, stock_resultante, motivo, id_pedido, id_usuario)
                SELECT id_medicina_talonario, ?, ?, stock, ?, ?, ?
                FROM medicina_talonario WHERE id_medicina_talonario = ?
                """, tipo, cantidad, motivo, pedido, usuario, medicina);
    }

    public void revertirPedido(long pedido, Long usuario, Long version) {
        // Bloquea el pedido hasta que se elimine para que dos eliminaciones no reviertan la misma salida.
        var existente = jdbc.queryForList(
                "SELECT version FROM pedido_verificado WHERE id_pedido = ? FOR UPDATE", Long.class, pedido);
        if (existente.isEmpty()) {
            throw new ReglaNegocioException("El pedido solicitado no existe.");
        }
        if (version != null && !version.equals(existente.get(0))) {
            throw new ReglaNegocioException(
                    "El pedido cambió antes de eliminarlo. Actualiza la pantalla e inténtalo nuevamente.");
        }
        var salidas = jdbc.query("""
                SELECT id_medicina_talonario, cantidad FROM movimiento_inventario
                WHERE id_pedido = ? AND tipo = 'SALIDA' ORDER BY id_medicina_talonario
                """, (rs, fila) -> new Salida(rs.getLong(1), rs.getInt(2)), pedido);
        for (Salida salida : salidas) {
            mover(salida.medicina(), "REVERSION", -salida.cantidad(), "Eliminación del pedido", pedido, usuario, false);
        }
    }

    private record Salida(long medicina, int cantidad) {}
}
