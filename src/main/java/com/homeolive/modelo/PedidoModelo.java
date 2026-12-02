package com.homeolive.modelo;

import com.homeolive.dao.CatalogoDao;
import com.homeolive.dao.EmpaquetadoDao;
import com.homeolive.dao.PedidoDao;
import com.homeolive.dao.PresentacionDao;
import com.homeolive.dao.jdbc.InventarioDaoJdbc;
import com.homeolive.modelo.Cliente;
import com.homeolive.modelo.DatosCliente;
import com.homeolive.modelo.EstadoPedido;
import com.homeolive.modelo.ItemPedido;
import com.homeolive.modelo.NuevoPedido;
import com.homeolive.modelo.Pedido;
import com.homeolive.modelo.ResumenPanel;
import com.homeolive.modelo.SolicitudPedido;
import com.homeolive.modelo.TipoEnvio;
import com.homeolive.modelo.Ubicacion;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Reglas de negocio del registro, consulta y administración de pedidos.
 * El avance de estado por rol vive en {@link FlujoPedidoModelo}.
 */
@Component
public class PedidoModelo {

    public static final int CANTIDAD_MAXIMA_POR_ITEM = 999;
    private static final String PEDIDO_MODIFICADO =
            "El pedido cambió mientras lo editabas. Actualiza la pantalla e inténtalo nuevamente.";

    private final PedidoDao pedidos;
    private final PresentacionDao presentaciones;
    private final CatalogoDao catalogo;
    private final EmpaquetadoDao empaquetado;
    private final ClienteModelo clientes;
    private final InventarioDaoJdbc inventario;
    private final Clock reloj;

    public PedidoModelo(PedidoDao pedidos, PresentacionDao presentaciones, CatalogoDao catalogo,
                        EmpaquetadoDao empaquetado, ClienteModelo clientes, Clock reloj, InventarioDaoJdbc inventario) {
        this.pedidos = pedidos;
        this.presentaciones = presentaciones;
        this.catalogo = catalogo;
        this.empaquetado = empaquetado;
        this.clientes = clientes;
        this.reloj = reloj;
        this.inventario = inventario;
    }

    /* ------------------------------------------------------------------ */
    /* Consultas                                                          */
    /* ------------------------------------------------------------------ */

    public List<Pedido> listarPorEstado(EstadoPedido estado) {
        return pedidos.listarPorEstado(estado);
    }

    public Pagina<Pedido> paginarPorEstado(EstadoPedido estado, long pagina) {
        return pedidos.paginarPorEstado(estado, pagina);
    }

    public List<Pedido> listarPorCliente(long idCliente) {
        return pedidos.listarPorCliente(idCliente);
    }

    public List<Pedido> listarPorPeriodo(LocalDate desde, LocalDate hasta) {
        return pedidos.listarPorPeriodo(desde, hasta);
    }

    public List<Pedido> listarRecientes(int limite) {
        return pedidos.listarRecientes(limite);
    }

    public Optional<Pedido> buscar(long id) {
        return pedidos.buscarPorId(id);
    }

    public Pedido obtener(long id) {
        return pedidos.buscarPorId(id)
                .orElseThrow(() -> new ReglaNegocioException("El pedido solicitado no existe."));
    }

    public ResumenPanel resumenPanel() {
        return pedidos.resumenPanel(LocalDate.now(reloj));
    }

    public Pagina<Pedido> paginar(String filtro, long pagina) {
        return pedidos.paginar(filtro, pagina);
    }

    public Pagina<Pedido> paginarPorCliente(long cliente, long pagina) {
        return pedidos.paginarPorCliente(cliente, pagina);
    }

    public Pagina<Pedido> paginarPorPeriodo(LocalDate desde, LocalDate hasta, String filtro, long pagina) {
        return pedidos.paginarPorPeriodo(desde, hasta, filtro, pagina);
    }

    public PedidoDao.TotalesPeriodo totalesPeriodo(LocalDate desde, LocalDate hasta) {
        return pedidos.totalesPeriodo(desde, hasta);
    }

    /* ------------------------------------------------------------------ */
    /* Registro (vendedor)                                                */
    /* ------------------------------------------------------------------ */

    /**
     * Registra una venta: valida al cliente, la ubicación, el tipo de envío, el pago y los ítems; crea o
     * reutiliza al cliente por DNI; congela el precio de cada ítem y deja el pedido «en preparación».
     */
    @Transactional
    public Pedido registrar(SolicitudPedido solicitud) {
        return registrar(solicitud, null);
    }

    @Transactional
    public Pedido registrar(SolicitudPedido solicitud, Long usuario) {
        DatosCliente datos = clientes.validar(new DatosCliente(solicitud.nombre(), solicitud.dni(),
                solicitud.telefono(), solicitud.ubicacion()));
        Ubicacion ubicacion = Ubicacion.deTexto(datos.ubicacion()).orElseThrow();
        TipoEnvio envio = validarEnvio(solicitud.envio(), ubicacion);
        if (!solicitud.pagoConfirmado()) {
            throw new ReglaNegocioException("Solo se registra el pedido cuando el cliente ya realizó el pago.");
        }
        List<ItemPedido> items = construirItems(solicitud.lineas());

        Cliente cliente = clientes.obtenerOCrearPorDni(datos);
        return crearPedido(cliente.id(), ubicacion, envio, items, usuario);
    }

    /** Alta de un pedido para un cliente existente (administrador). */
    @Transactional
    public Pedido registrarParaCliente(long idCliente, String ubicacionTexto, String envioTexto,
                                       List<SolicitudPedido.Linea> lineas, Long usuario) {
        Cliente cliente = clientes.obtener(idCliente);
        Ubicacion ubicacion = validarUbicacion(ubicacionTexto);
        TipoEnvio envio = validarEnvio(envioTexto, ubicacion);
        List<ItemPedido> items = construirItems(lineas);
        return crearPedido(cliente.id(), ubicacion, envio, items, usuario);
    }

    /* ------------------------------------------------------------------ */
    /* Administración (administrador)                                     */
    /* ------------------------------------------------------------------ */

    /**
     * Edita un pedido. El monto y los ítems no se modifican (el precio queda congelado al momento de la
     * venta). Si cambia el estado o la logística, se mantiene coherente el registro de empaquetado.
     */
    @Transactional
    public Pedido actualizarAdmin(long id, long idCliente, String ubicacionTexto, String envioTexto,
                                  String estadoTexto, String idCourierTexto, long idEmpleado, long version) {
        Pedido actual = pedidos.buscarPorId(id).filter(pedido -> pedido.version() == version)
                .orElseThrow(() -> new ReglaNegocioException(PEDIDO_MODIFICADO));
        clientes.obtener(idCliente);
        Ubicacion ubicacion = validarUbicacion(ubicacionTexto);
        TipoEnvio envio = validarEnvio(envioTexto, ubicacion);
        EstadoPedido estado = EstadoPedido.deTexto(estadoTexto)
                .orElseThrow(() -> new ReglaNegocioException("Selecciona un estado válido."));

        String idCourier = envio.esMotorizado() ? "" : FlujoPedidoModelo.validarIdCourierOpcional(idCourierTexto);
        if (estado == EstadoPedido.POR_CONFIRMAR) {
            if (envio.esMotorizado()) {
                throw new ReglaNegocioException("Los pedidos por motorizado no pasan por «por confirmar».");
            }
            if (idCourier.isEmpty()) {
                throw new ReglaNegocioException("Un pedido «por confirmar» necesita el id_pedido_courier.");
            }
        }

        LocalDateTime ahora = LocalDateTime.now(reloj);
        LocalDateTime fecha = estado != actual.estado() ? ahora : actual.fechaActualizacion();
        if (!pedidos.actualizarAdmin(id, idCliente, ubicacion.etiqueta(), envio, estado, fecha, version)) {
            throw new ReglaNegocioException(PEDIDO_MODIFICADO);
        }

        String idCourierActual = actual.idCourier() == null ? "" : actual.idCourier();
        boolean cambioLogistico = estado != actual.estado() || envio != actual.envio()
                || !Objects.equals(idCourier, idCourierActual);
        if (cambioLogistico) {
            empaquetado.eliminarPorPedido(id);
            boolean entregado = estado == EstadoPedido.ENTREGADO;
            if (envio.esCourier() && !idCourier.isEmpty()
                    && (estado == EstadoPedido.POR_CONFIRMAR || entregado)) {
                empaquetado.registrar(id, envio, idCourier, idEmpleado, ahora);
            } else if (envio.esMotorizado() && entregado) {
                empaquetado.registrar(id, TipoEnvio.MOTORIZADO, null, idEmpleado, ahora);
            }
        }
        return obtener(id);
    }

    @Transactional
    public void eliminar(long id) {
        eliminar(id, null);
    }

    @Transactional
    public void eliminar(long id, Long usuario) {
        eliminar(id, usuario, null);
    }

    @Transactional
    public void eliminar(long id, Long usuario, Long version) {
        inventario.revertirPedido(id, usuario, version);
        pedidos.eliminar(id);
    }

    /* ------------------------------------------------------------------ */
    /* Utilidades                                                         */
    /* ------------------------------------------------------------------ */

    private Pedido crearPedido(long idCliente, Ubicacion ubicacion, TipoEnvio envio, List<ItemPedido> items, Long usuario) {
        BigDecimal monto = items.stream().map(ItemPedido::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        LocalDateTime ahora = LocalDateTime.now(reloj);
        long id = pedidos.insertar(new NuevoPedido(null, null, idCliente, ubicacion.etiqueta(), envio,
                EstadoPedido.EN_PREPARACION, monto, ahora, items));

        for (ItemPedido item : items.stream().sorted(Comparator.comparingLong(ItemPedido::idMedicina)).toList()) {
            inventario.mover(item.idMedicina(), "SALIDA", -item.cantidad(), null, id, usuario, false);
        }
        return obtener(id);
    }

    private List<ItemPedido> construirItems(List<SolicitudPedido.Linea> lineas) {
        if (lineas == null || lineas.isEmpty()) {
            throw new ReglaNegocioException("Agrega al menos un ítem al pedido.");
        }
        Map<Long, ItemPedido> agrupadas = new LinkedHashMap<>();
        for (SolicitudPedido.Linea linea : lineas) {
            if (linea == null || linea.idPresentacion() == null) {
                throw new ReglaNegocioException("Selecciona la categoría y la presentación en cada ítem.");
            }
            if (linea.cantidad() < 1) {
                throw new ReglaNegocioException("La cantidad de cada ítem debe ser al menos 1.");
            }
            validarCantidadMaxima(linea.cantidad());
            Presentacion presentacion = presentaciones.buscarPorId(linea.idPresentacion()).filter(Presentacion::activa)
                    .orElseThrow(() -> new ReglaNegocioException("La presentación seleccionada no existe en el catálogo."));
            var producto = resolverProducto(linea.producto(), presentacion);
            ItemPedido previo = agrupadas.get(producto.idMedicina());
            int cantidad = linea.cantidad() + (previo == null ? 0 : previo.cantidad());
            validarCantidadMaxima(cantidad);
            agrupadas.put(producto.idMedicina(), new ItemPedido(producto.idMedicina(), presentacion.categoria(),
                    producto.nombre(), presentacion.etiqueta(), cantidad, producto.precio()));
        }
        return List.copyOf(agrupadas.values());
    }

    private CatalogoDao.ProductoVendible resolverProducto(String texto, Presentacion presentacion) {
        String categoria = presentacion.categoria();
        String nombre = texto != null && texto.trim().equalsIgnoreCase(categoria)
                ? categoria : Validaciones.producto(texto, categoria);
        if (texto != null && !texto.isBlank()) {
            var registrado = catalogo.buscarCombinacionVendible(presentacion.id(), nombre);
            if (registrado.isPresent()) {
                return registrado.get();
            }
            var nuevo = catalogo.buscarProductoSinCombinaciones(presentacion.id(), nombre);
            if (nuevo.isPresent()) {
                long medicina = catalogo.obtenerOCrearCombinacion(nuevo.get().id(), presentacion.id());
                return new CatalogoDao.ProductoVendible(nuevo.get().id(), nuevo.get().nombre(), presentacion.id(),
                        medicina, nuevo.get().precio());
            }
        }
        if (nombre.equalsIgnoreCase(categoria)
                && catalogo.permiteProductoDeCategoria(presentacion.idCategoria(), presentacion.id(), categoria)) {
            long medicina = catalogo.obtenerOCrearMedicina(categoria, presentacion.id());
            return new CatalogoDao.ProductoVendible(0, categoria, presentacion.id(), medicina, presentacion.precio());
        }
        throw new ReglaNegocioException("Selecciona un producto activo con esa presentación habilitada en el catálogo.");
    }

    private static void validarCantidadMaxima(int cantidad) {
        if (cantidad > CANTIDAD_MAXIMA_POR_ITEM) {
            throw new ReglaNegocioException("La cantidad máxima por ítem es " + CANTIDAD_MAXIMA_POR_ITEM + ".");
        }
    }

    private static Ubicacion validarUbicacion(String texto) {
        return Ubicacion.deTexto(texto)
                .orElseThrow(() -> new ReglaNegocioException("Selecciona la ubicación: Lima o Provincia."));
    }

    private static TipoEnvio validarEnvio(String texto, Ubicacion ubicacion) {
        TipoEnvio envio = TipoEnvio.deTexto(texto)
                .orElseThrow(() -> new ReglaNegocioException("Selecciona el tipo de envío."));
        if (!ubicacion.permite(envio)) {
            throw new ReglaNegocioException("Para envíos a provincia solo está disponible Olva o Shalom.");
        }
        return envio;
    }
}
