package com.homeolive.dao;

import com.homeolive.modelo.EstadoPedido;
import com.homeolive.modelo.NuevoPedido;
import com.homeolive.modelo.Pagina;
import com.homeolive.modelo.Pedido;
import com.homeolive.modelo.ResumenPanel;
import com.homeolive.modelo.TipoEnvio;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PedidoDao {

    long insertar(NuevoPedido pedido);

    Optional<Pedido> buscarPorId(long id);

    List<Pedido> listarPorEstado(EstadoPedido estado);

    /** Cola de trabajo de un estado, en orden de llegada (primero el más antiguo). */
    Pagina<Pedido> paginarPorEstado(EstadoPedido estado, long pagina);

    List<Pedido> listarPorCliente(long idCliente);

    List<Pedido> listarPorPeriodo(LocalDate desde, LocalDate hasta);

    List<Pedido> listarRecientes(int limite);

    boolean cambiarEstado(long id, EstadoPedido desde, EstadoPedido hacia, LocalDateTime cuando, long version);

    boolean actualizarAdmin(long id, long idCliente, String ubicacion, TipoEnvio envio, EstadoPedido estado,
                            LocalDateTime fechaActualizacion, long version);

    boolean marcarPorConfirmar(long id, TipoEnvio courier, LocalDateTime cuando, long version);

    boolean eliminar(long id);

    int contarPorCliente(long idCliente);

    ResumenPanel resumenPanel(LocalDate hoy);

    Pagina<Pedido> paginar(String filtro, long pagina);

    Pagina<Pedido> paginarPorCliente(long cliente, long pagina);

    Pagina<Pedido> paginarPorPeriodo(LocalDate desde, LocalDate hasta, String filtro, long pagina);

    record TotalesPeriodo(long cantidad, BigDecimal monto) {}

    TotalesPeriodo totalesPeriodo(LocalDate desde, LocalDate hasta);

    record ConteoPedidos(String estado, String envio, long cantidad, long unidades, BigDecimal monto) {}

    List<ConteoPedidos> resumirPedidos(LocalDate desde, LocalDate hasta);

    record VentasCategoria(String categoria, long items, long unidades, BigDecimal monto) {}

    List<VentasCategoria> resumirVentasPorCategoria(LocalDate desde, LocalDate hasta);
}
