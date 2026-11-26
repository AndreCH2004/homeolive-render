package com.homeolive.dao.jdbc;

import com.homeolive.dao.PedidoDao;
import com.homeolive.modelo.Cliente;
import com.homeolive.modelo.EstadoPedido;
import com.homeolive.modelo.ItemPedido;
import com.homeolive.modelo.NuevoPedido;
import com.homeolive.modelo.Pedido;
import com.homeolive.modelo.Pagina;
import com.homeolive.modelo.ResumenPanel;
import com.homeolive.modelo.TipoEnvio;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * DAO de pedidos con JDBC. Todos los valores viajan como parámetros enlazados (consultas
 * parametrizadas): nunca se concatena texto del usuario dentro del SQL.
 */
@Repository
public class PedidoDaoJdbc implements PedidoDao {

    /** Máximo de ids por cláusula IN al cargar los ítems. */
    private static final int LOTE_IN = 500;

    private static final String ORIGEN_PEDIDO = """
            FROM pedido_verificado p
            JOIN cliente c ON c.id_cliente = p.id_cliente
            LEFT JOIN LATERAL (
                SELECT e.id_pedido_courier FROM empaquetado e
                WHERE e.id_pedido = p.id_pedido
                ORDER BY e.id_empaquetado DESC LIMIT 1
            ) ultimo ON true
            """;

    private static final String SELECT_PEDIDO = """
            SELECT p.id_pedido, p.codigo_pedido, p.codigo_venta, p.ubicacion_entrega, p.tipo_envio, p.estado,
                   p.monto_pago, p.fecha_verificacion, p.fecha_actualizacion, p.version,
                   c.id_cliente, c.nombre_cliente, c.dni_cliente, c.telefono_cliente, c.ubicacion,
                   ultimo.id_pedido_courier
            """ + ORIGEN_PEDIDO;

    private static final String SELECT_ITEMS = """
            SELECT d.id_pedido, d.id_medicina_talonario, cp.nombre_categoria, pr.nombre_producto,
                   CONCAT(cpr.presentacion, ' ', cpr.unidad_medida) AS presentacion,
                   d.cantidad, d.precio_unitario_venta
            FROM detalle_pedido d
            JOIN medicina_talonario mt ON mt.id_medicina_talonario = d.id_medicina_talonario
            JOIN producto pr ON pr.id_producto = mt.id_producto
            JOIN categoria_presentacion cpr ON cpr.id_presentacion = mt.id_presentacion
            JOIN categoria_producto cp ON cp.id_categoria = cpr.id_categoria
            WHERE d.id_pedido IN (:ids)
            ORDER BY d.id_detalle_pedido
            """;

    private static final String FILTRO_PERIODO =
            "p.fecha_verificacion >= :desde AND p.fecha_verificacion < :hasta";
    private static final String FILTRO_PEDIDO = """
            strpos(lower(concat_ws(' ', p.codigo_pedido, p.codigo_venta, c.nombre_cliente, c.dni_cliente,
                p.ubicacion_entrega, p.tipo_envio, ultimo.id_pedido_courier,
                CASE p.estado WHEN 'EN_PREPARACION' THEN 'En preparación'
                    ELSE replace(p.estado, '_', ' ') END,
                'S/ ' || p.monto_pago, to_char(p.fecha_verificacion, 'DD/MM/YYYY'))), lower(:filtro)) > 0
            OR EXISTS (
                SELECT 1 FROM detalle_pedido d
                JOIN medicina_talonario mt ON mt.id_medicina_talonario = d.id_medicina_talonario
                JOIN producto pr ON pr.id_producto = mt.id_producto
                JOIN categoria_presentacion cpr ON cpr.id_presentacion = mt.id_presentacion
                WHERE d.id_pedido = p.id_pedido
                  AND strpos(lower(concat_ws(' ', d.cantidad || '×', pr.nombre_producto,
                      cpr.presentacion, cpr.unidad_medida)), lower(:filtro)) > 0
            )
            """;

    private static final String ORDEN_RECIENTES = "p.fecha_verificacion DESC, p.id_pedido DESC";
    private static final String ORDEN_LLEGADA = "p.fecha_verificacion ASC, p.id_pedido ASC";

    private final NamedParameterJdbcTemplate jdbc;

    public PedidoDaoJdbc(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Fila del pedido sin sus ítems; se completa en {@link #consultar}. */
    private record Fila(long id, String codigo, String venta, Cliente cliente, String ubicacion, TipoEnvio envio,
                        EstadoPedido estado, BigDecimal monto, LocalDateTime registro,
                        LocalDateTime actualizacion, String idCourier, long version) {

        Pedido aPedido(List<ItemPedido> items) {
            return new Pedido(id, codigo, venta, cliente, ubicacion, envio, estado, monto,
                    registro, actualizacion, items, idCourier, version);
        }
    }

    @Override
    public long insertar(NuevoPedido p) {
        KeyHolder claves = new GeneratedKeyHolder();
        jdbc.update("""
                INSERT INTO pedido_verificado
                    (codigo_pedido, codigo_venta, id_cliente, fecha_verificacion, fecha_actualizacion,
                     monto_pago, ubicacion_entrega, tipo_envio, estado)
                VALUES (COALESCE(:codigoPedido, 'PED-' || nextval('seq_codigo_pedido')),
                        COALESCE(:codigoVenta, 'VEN-' || nextval('seq_codigo_venta')),
                        :cliente, :fecha, :fecha, :monto, :ubicacion, :envio, :estado)
                """, new MapSqlParameterSource()
                .addValue("codigoPedido", p.codigoPedido())
                .addValue("codigoVenta", p.codigoVenta())
                .addValue("cliente", p.idCliente())
                .addValue("fecha", Timestamp.valueOf(p.fecha()))
                .addValue("monto", p.monto())
                .addValue("ubicacion", p.ubicacion())
                .addValue("envio", p.envio().name())
                .addValue("estado", p.estado().name()), claves);
        long idPedido = ClavesGeneradas.id(claves, "id_pedido");

        SqlParameterSource[] lotes = p.items().stream()
                .map(it -> new MapSqlParameterSource()
                        .addValue("pedido", idPedido)
                        .addValue("medicina", it.idMedicina())
                        .addValue("cantidad", it.cantidad())
                        .addValue("precio", it.precioUnitario()))
                .toArray(SqlParameterSource[]::new);
        jdbc.batchUpdate("""
                INSERT INTO detalle_pedido (id_pedido, id_medicina_talonario, cantidad, precio_unitario_venta)
                VALUES (:pedido, :medicina, :cantidad, :precio)
                """, lotes);
        return idPedido;
    }

    @Override
    public Optional<Pedido> buscarPorId(long id) {
        return consultar("p.id_pedido = :id", new MapSqlParameterSource("id", id), ORDEN_RECIENTES, 0)
                .stream().findFirst();
    }

    @Override
    public List<Pedido> listarPorEstado(EstadoPedido estado) {
        // Los pendientes se atienden en orden de llegada: primero el más antiguo.
        return consultar("p.estado = :estado", new MapSqlParameterSource("estado", estado.name()),
                ORDEN_LLEGADA, 0);
    }

    @Override
    public Pagina<Pedido> paginarPorEstado(EstadoPedido estado, long pagina) {
        return paginar("p.estado = :estado", new MapSqlParameterSource("estado", estado.name()), pagina, false,
                ORDEN_LLEGADA);
    }

    @Override
    public List<Pedido> listarPorCliente(long idCliente) {
        return consultar("p.id_cliente = :cliente", new MapSqlParameterSource("cliente", idCliente),
                ORDEN_RECIENTES, 0);
    }

    @Override
    public List<Pedido> listarPorPeriodo(LocalDate desde, LocalDate hasta) {
        return consultar(FILTRO_PERIODO, parametrosPeriodo(desde, hasta), ORDEN_RECIENTES, 0);
    }

    @Override
    public List<Pedido> listarRecientes(int limite) {
        return consultar("", new MapSqlParameterSource(),
                "p.fecha_actualizacion DESC, p.id_pedido DESC", limite);
    }

    @Override
    public boolean cambiarEstado(long id, EstadoPedido desde, EstadoPedido hacia, LocalDateTime cuando, long version) {
        return jdbc.update("""
                UPDATE pedido_verificado
                SET estado = :hacia, fecha_actualizacion = :cuando, version = version + 1
                WHERE id_pedido = :id AND estado = :desde AND version = :version
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("version", version)
                .addValue("desde", desde.name())
                .addValue("hacia", hacia.name())
                .addValue("cuando", Timestamp.valueOf(cuando))) > 0;
    }

    @Override
    public boolean actualizarAdmin(long id, long idCliente, String ubicacion, TipoEnvio envio, EstadoPedido estado,
                                   LocalDateTime fechaActualizacion, long version) {
        return jdbc.update("""
                UPDATE pedido_verificado
                SET id_cliente = :cliente, ubicacion_entrega = :ubicacion, tipo_envio = :envio,
                    estado = :estado, fecha_actualizacion = :fecha, version = version + 1
                WHERE id_pedido = :id AND version = :version
                """, new MapSqlParameterSource("version", version)
                .addValue("id", id)
                .addValue("cliente", idCliente)
                .addValue("ubicacion", ubicacion)
                .addValue("envio", envio.name())
                .addValue("estado", estado.name())
                .addValue("fecha", Timestamp.valueOf(fechaActualizacion))) > 0;
    }

    @Override
    public boolean marcarPorConfirmar(long id, TipoEnvio courier, LocalDateTime cuando, long version) {
        return jdbc.update("""
                UPDATE pedido_verificado
                SET tipo_envio = :courier, estado = 'POR_CONFIRMAR',
                    fecha_actualizacion = :cuando, version = version + 1
                WHERE id_pedido = :id AND estado = 'LISTO_PARA_ENVIO' AND version = :version
                """, new MapSqlParameterSource("id", id)
                .addValue("courier", courier.name())
                .addValue("cuando", Timestamp.valueOf(cuando))
                .addValue("version", version)) > 0;
    }

    @Override
    public boolean eliminar(long id) {
        // Los ítems y el empaquetado se eliminan en cascada.
        return jdbc.update("DELETE FROM pedido_verificado WHERE id_pedido = :id",
                new MapSqlParameterSource("id", id)) > 0;
    }

    @Override
    public int contarPorCliente(long idCliente) {
        Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM pedido_verificado WHERE id_cliente = :cliente",
                new MapSqlParameterSource("cliente", idCliente), Integer.class);
        return total == null ? 0 : total;
    }

    @Override
    public ResumenPanel resumenPanel(LocalDate hoy) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FILTER (WHERE estado = 'EN_PREPARACION'),
                       COUNT(*) FILTER (WHERE estado = 'LISTO_PARA_ENVIO'),
                       COUNT(*) FILTER (WHERE estado = 'POR_CONFIRMAR'),
                       COUNT(*) FILTER (WHERE estado = 'ENTREGADO'
                           AND fecha_actualizacion >= :desde AND fecha_actualizacion < :hasta)
                FROM pedido_verificado
                """, parametrosPeriodo(hoy, hoy),
                (rs, fila) -> new ResumenPanel(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)));
    }

    @Override
    public Pagina<Pedido> paginar(String filtro, long pagina) {
        return paginarConBusqueda("", new MapSqlParameterSource(), filtro, pagina);
    }

    @Override
    public Pagina<Pedido> paginarPorCliente(long cliente, long pagina) {
        return paginar("p.id_cliente = :cliente", new MapSqlParameterSource("cliente", cliente), pagina, false);
    }

    @Override
    public Pagina<Pedido> paginarPorPeriodo(LocalDate desde, LocalDate hasta, String filtro, long pagina) {
        return paginarConBusqueda(FILTRO_PERIODO, parametrosPeriodo(desde, hasta), filtro, pagina);
    }

    @Override
    public TotalesPeriodo totalesPeriodo(LocalDate desde, LocalDate hasta) {
        return jdbc.queryForObject("""
                SELECT COUNT(*), COALESCE(SUM(p.monto_pago), 0) FROM pedido_verificado p WHERE
                """ + FILTRO_PERIODO, parametrosPeriodo(desde, hasta),
                (rs, fila) -> new TotalesPeriodo(rs.getLong(1), rs.getBigDecimal(2)));
    }

    @Override
    public List<ConteoPedidos> resumirPedidos(LocalDate desde, LocalDate hasta) {
        // Se suman las unidades por pedido antes de agrupar para contar cada monto una sola vez.
        return jdbc.query("""
                WITH pedidos AS (
                    SELECT p.id_pedido, p.estado, p.tipo_envio, p.monto_pago,
                           COALESCE(SUM(d.cantidad), 0) AS unidades
                    FROM pedido_verificado p
                    LEFT JOIN detalle_pedido d ON d.id_pedido = p.id_pedido
                    WHERE %s
                    GROUP BY p.id_pedido
                )
                SELECT estado, tipo_envio, COUNT(*), COALESCE(SUM(unidades), 0), COALESCE(SUM(monto_pago), 0)
                FROM pedidos
                GROUP BY GROUPING SETS ((estado), (tipo_envio), ())
                """.formatted(FILTRO_PERIODO), parametrosPeriodo(desde, hasta),
                (rs, fila) -> new ConteoPedidos(rs.getString(1), rs.getString(2), rs.getLong(3),
                        rs.getLong(4), rs.getBigDecimal(5)));
    }

    @Override
    public List<VentasCategoria> resumirVentasPorCategoria(LocalDate desde, LocalDate hasta) {
        return jdbc.query("""
                SELECT cp.nombre_categoria, COUNT(*), COALESCE(SUM(d.cantidad), 0),
                       COALESCE(SUM(d.cantidad * d.precio_unitario_venta), 0) AS monto
                FROM pedido_verificado p
                JOIN detalle_pedido d ON d.id_pedido = p.id_pedido
                JOIN medicina_talonario mt ON mt.id_medicina_talonario = d.id_medicina_talonario
                JOIN categoria_presentacion cpr ON cpr.id_presentacion = mt.id_presentacion
                JOIN categoria_producto cp ON cp.id_categoria = cpr.id_categoria
                WHERE %s
                GROUP BY GROUPING SETS ((cp.nombre_categoria), ())
                ORDER BY GROUPING(cp.nombre_categoria), monto DESC, cp.nombre_categoria
                """.formatted(FILTRO_PERIODO), parametrosPeriodo(desde, hasta),
                (rs, fila) -> new VentasCategoria(rs.getString(1), rs.getLong(2), rs.getLong(3),
                        rs.getBigDecimal(4)));
    }

    private static MapSqlParameterSource parametrosPeriodo(LocalDate desde, LocalDate hasta) {
        return new MapSqlParameterSource()
                .addValue("desde", Timestamp.valueOf(desde.atStartOfDay()))
                .addValue("hasta", Timestamp.valueOf(hasta.plusDays(1).atStartOfDay()));
    }

    private Pagina<Pedido> paginarConBusqueda(String condicion, MapSqlParameterSource params,
                                              String filtro, long pagina) {
        if (filtro.isBlank()) {
            return paginar(condicion, params, pagina, false);
        }
        String combinado = (condicion.isEmpty() ? "" : condicion + " AND ") + "(" + FILTRO_PEDIDO + ")";
        return paginar(combinado, params.addValue("filtro", filtro), pagina, true);
    }

    private Pagina<Pedido> paginar(String condicion, MapSqlParameterSource params, long solicitada,
                                   boolean buscarCliente) {
        return paginar(condicion, params, solicitada, buscarCliente, ORDEN_RECIENTES);
    }

    /** {@code orden} es siempre una constante de esta clase, nunca texto del usuario. */
    private Pagina<Pedido> paginar(String condicion, MapSqlParameterSource params, long solicitada,
                                   boolean buscarCliente, String orden) {
        long total = jdbc.queryForObject("SELECT COUNT(*) " + (buscarCliente ? ORIGEN_PEDIDO : "FROM pedido_verificado p")
                + (condicion.isEmpty() ? "" : " WHERE " + condicion), params, Long.class);
        long pagina = Pagina.ajustar(solicitada, total);
        List<Pedido> filas = total == 0 ? List.of() : consultar(condicion,
                params.addValue("desplazamiento", (pagina - 1) * Pagina.TAMANO), orden, Pagina.TAMANO);
        return new Pagina<>(filas, total, pagina);
    }

    /**
     * Consulta de pedidos. {@code filtro} y {@code orden} son fragmentos fijos escritos en esta clase;
     * los valores variables siempre van en {@code parametros}. {@code limite = 0} significa sin límite.
     */
    private List<Pedido> consultar(String filtro, MapSqlParameterSource parametros, String orden, int limite) {
        String sql = SELECT_PEDIDO
                + (filtro.isEmpty() ? "" : " WHERE " + filtro)
                + " ORDER BY " + orden
                + (limite > 0 ? " LIMIT :limite" : "")
                + (parametros.hasValue("desplazamiento") ? " OFFSET :desplazamiento" : "");
        if (limite > 0) {
            parametros.addValue("limite", limite);
        }
        List<Fila> filas = jdbc.query(sql, parametros, (rs, n) -> new Fila(
                rs.getLong("id_pedido"),
                rs.getString("codigo_pedido"),
                rs.getString("codigo_venta"),
                new Cliente(rs.getLong("id_cliente"), rs.getString("nombre_cliente"),
                        rs.getString("dni_cliente"), rs.getString("telefono_cliente"), rs.getString("ubicacion")),
                rs.getString("ubicacion_entrega"),
                TipoEnvio.valueOf(rs.getString("tipo_envio")),
                EstadoPedido.valueOf(rs.getString("estado")),
                rs.getBigDecimal("monto_pago"),
                rs.getTimestamp("fecha_verificacion").toLocalDateTime(),
                rs.getTimestamp("fecha_actualizacion").toLocalDateTime(),
                rs.getString("id_pedido_courier"), rs.getLong("version")));

        Map<Long, List<ItemPedido>> items = cargarItems(filas.stream().map(Fila::id).toList());
        return filas.stream().map(f -> f.aPedido(items.getOrDefault(f.id(), List.of()))).toList();
    }

    private Map<Long, List<ItemPedido>> cargarItems(List<Long> ids) {
        Map<Long, List<ItemPedido>> porPedido = new HashMap<>();
        for (int desde = 0; desde < ids.size(); desde += LOTE_IN) {
            List<Long> lote = ids.subList(desde, Math.min(desde + LOTE_IN, ids.size()));
            jdbc.query(SELECT_ITEMS, new MapSqlParameterSource("ids", lote), rs -> {
                porPedido.computeIfAbsent(rs.getLong("id_pedido"), k -> new ArrayList<>())
                        .add(new ItemPedido(
                                rs.getLong("id_medicina_talonario"),
                                rs.getString("nombre_categoria"),
                                rs.getString("nombre_producto"),
                                rs.getString("presentacion"),
                                rs.getInt("cantidad"),
                                rs.getBigDecimal("precio_unitario_venta")));
            });
        }
        return porPedido;
    }
}
