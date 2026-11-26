package com.homeolive.dao;

import com.homeolive.pruebas.ConPostgresDePrueba;
import com.homeolive.dao.jdbc.*;
import com.homeolive.modelo.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Pruebas de la capa DAO contra la base PostgreSQL embebida, cada una con rollback. */
@ConPostgresDePrueba
@JdbcTest
@Import({PedidoDaoJdbc.class, ClienteDaoJdbc.class, CatalogoDaoJdbc.class, CategoriaProductoDaoJdbc.class,
        PresentacionDaoJdbc.class, EmpaquetadoDaoJdbc.class})
class PedidoDaoJdbcTest {

    @Autowired private PedidoDao pedidos;
    @Autowired private ClienteDao clientes;
    @Autowired private CatalogoDao catalogo;
    @Autowired private PresentacionDao presentaciones;
    @Autowired private CategoriaProductoDao categorias;
    @Autowired private EmpaquetadoDao empaquetado;
    @Autowired private JdbcTemplate jdbc;

    private long idCliente;
    private ItemPedido item;

    @BeforeEach
    void preparar() {
        idCliente = clientes.insertar(new DatosCliente("María Rojas", "72541863", "987 654 321", "Lima"));
        Presentacion p = presentaciones.listarTodas().get(0);
        long idMedicina = catalogo.obtenerOCrearMedicina("Calma Kids", p.id());
        item = new ItemPedido(idMedicina, p.categoria(), "Calma Kids", p.etiqueta(), 2, p.precio());
    }

    private long guardar(String codigo, String venta, TipoEnvio envio, String ubicacion, EstadoPedido estado,
                         LocalDateTime fecha) {
        return pedidos.insertar(new NuevoPedido(codigo, venta, idCliente, ubicacion, envio, estado,
                item.subtotal(), fecha, List.of(item)));
    }

    @Test
    void guardaElPedidoConSusItemsYLoRecuperaCompleto() {
        long id = guardar("PED-2001", "VEN-6001", TipoEnvio.MOTORIZADO, "Lima", EstadoPedido.EN_PREPARACION,
                LocalDateTime.of(2026, 10, 22, 9, 42));

        Pedido p = pedidos.buscarPorId(id).orElseThrow();
        assertThat(p.codigo()).isEqualTo("PED-2001");
        assertThat(p.venta()).isEqualTo("VEN-6001");
        assertThat(p.cliente().nombre()).isEqualTo("María Rojas");
        assertThat(p.estado()).isEqualTo(EstadoPedido.EN_PREPARACION);
        assertThat(p.monto()).isEqualByComparingTo(item.subtotal());
        assertThat(p.items()).hasSize(1);
        assertThat(p.items().get(0).cantidad()).isEqualTo(2);
        assertThat(p.items().get(0).producto()).isEqualTo("Calma Kids");
        assertThat(p.items().get(0).presentacion()).isEqualTo(item.presentacion());
        assertThat(p.idCourier()).isNull();
    }

    @Test
    void lasConsultasSeEnlazanPorParametrosYNoEjecutanTextoMalicioso() {
        clientes.insertar(new DatosCliente("Robert'); DROP TABLE cliente;--", "11111111", "987 654 322", "Lima"));
        assertThat(clientes.buscarPorDni("11111111' OR '1'='1")).isEmpty();
        assertThat(clientes.buscarPorDni("11111111")).isPresent();
        assertThat(clientes.listar()).hasSize(2);
    }

    @Test
    void cambiarEstadoSoloFuncionaSiElEstadoSigueSiendoElEsperado() {
        long id = guardar("PED-2002", "VEN-6002", TipoEnvio.OLVA, "Provincia", EstadoPedido.EN_PREPARACION,
                LocalDateTime.of(2026, 10, 22, 9, 0));
        LocalDateTime ahora = LocalDateTime.of(2026, 10, 22, 10, 0);

        assertThat(pedidos.cambiarEstado(id, EstadoPedido.EN_PREPARACION, EstadoPedido.LISTO_PARA_ENVIO, ahora, 0)).isTrue();
        assertThat(pedidos.cambiarEstado(id, EstadoPedido.EN_PREPARACION, EstadoPedido.LISTO_PARA_ENVIO, ahora, 0)).isFalse();
        Pedido p = pedidos.buscarPorId(id).orElseThrow();
        assertThat(p.estado()).isEqualTo(EstadoPedido.LISTO_PARA_ENVIO);
        assertThat(p.fechaActualizacion()).isEqualTo(ahora);
    }

    @Test
    void listaPorEstadoEnOrdenDeLlegadaYCuentaPorEstado() {
        guardar("PED-2003", "VEN-6003", TipoEnvio.MOTORIZADO, "Lima", EstadoPedido.EN_PREPARACION, LocalDateTime.of(2026, 10, 22, 11, 0));
        guardar("PED-2004", "VEN-6004", TipoEnvio.MOTORIZADO, "Lima", EstadoPedido.EN_PREPARACION, LocalDateTime.of(2026, 10, 22, 8, 0));
        guardar("PED-2005", "VEN-6005", TipoEnvio.OLVA, "Lima", EstadoPedido.LISTO_PARA_ENVIO, LocalDateTime.of(2026, 10, 22, 7, 0));

        List<Pedido> enPreparacion = pedidos.listarPorEstado(EstadoPedido.EN_PREPARACION);
        List<String> codigos = enPreparacion.stream().map(Pedido::codigo).toList();
        assertThat(codigos.indexOf("PED-2004")).isLessThan(codigos.indexOf("PED-2003"));

        LocalDate hoy = LocalDate.of(2026, 10, 22);
        guardar("PED-2011", "VEN-6011", TipoEnvio.MOTORIZADO, "Lima", EstadoPedido.ENTREGADO, hoy.atStartOfDay());
        guardar("PED-2012", "VEN-6012", TipoEnvio.MOTORIZADO, "Lima", EstadoPedido.ENTREGADO,
                hoy.plusDays(1).atStartOfDay());
        ResumenPanel conteo = pedidos.resumenPanel(hoy);
        assertThat(conteo.listoParaEnvio()).isEqualTo(1);
        assertThat(conteo.enPreparacion()).isEqualTo(2);
        assertThat(conteo.porConfirmar()).isZero();
        assertThat(conteo.entregadosHoy()).isEqualTo(1);
    }

    @Test
    void paginaLaColaDeUnEstadoEnOrdenDeLlegadaConElTotalReal() {
        LocalDateTime base = LocalDateTime.of(2026, 10, 1, 8, 0);
        for (int i = 0; i < Pagina.TAMANO + 3; i++) {
            guardar("PED-" + (3000 + i), "VEN-" + (7000 + i), TipoEnvio.MOTORIZADO, "Lima",
                    EstadoPedido.EN_PREPARACION, base.plusMinutes(i));
        }
        guardar("PED-3999", "VEN-7999", TipoEnvio.OLVA, "Lima", EstadoPedido.LISTO_PARA_ENVIO, base.minusDays(1));

        Pagina<Pedido> primera = pedidos.paginarPorEstado(EstadoPedido.EN_PREPARACION, 1);
        assertThat(primera.total()).isEqualTo(Pagina.TAMANO + 3);
        assertThat(primera.filas()).hasSize(Pagina.TAMANO);
        assertThat(primera.filas().get(0).codigo()).isEqualTo("PED-3000");
        assertThat(primera.filas()).allMatch(p -> p.estado() == EstadoPedido.EN_PREPARACION);

        Pagina<Pedido> segunda = pedidos.paginarPorEstado(EstadoPedido.EN_PREPARACION, 2);
        assertThat(segunda.numero()).isEqualTo(2);
        assertThat(segunda.filas()).extracting(Pedido::codigo)
                .containsExactly("PED-3025", "PED-3026", "PED-3027");

        // Una página fuera de rango se ajusta a la última en lugar de devolver una lista vacía.
        assertThat(pedidos.paginarPorEstado(EstadoPedido.EN_PREPARACION, 99).numero()).isEqualTo(2);
    }

    @Test
    void listaPorPeriodoIncluyendoAmbosExtremos() {
        guardar("PED-2006", "VEN-6006", TipoEnvio.MOTORIZADO, "Lima", EstadoPedido.ENTREGADO, LocalDateTime.of(2026, 3, 1, 0, 0));
        guardar("PED-2007", "VEN-6007", TipoEnvio.MOTORIZADO, "Lima", EstadoPedido.ENTREGADO, LocalDateTime.of(2026, 3, 31, 23, 59));
        guardar("PED-2008", "VEN-6008", TipoEnvio.MOTORIZADO, "Lima", EstadoPedido.ENTREGADO, LocalDateTime.of(2026, 4, 1, 0, 0));

        List<String> marzo = pedidos.listarPorPeriodo(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31))
                .stream().map(Pedido::codigo).toList();
        assertThat(marzo).contains("PED-2006", "PED-2007").doesNotContain("PED-2008");
    }

    @Test
    void elCourierRegistradoSeVeEnElPedidoYSeBorraConEl() {
        long id = guardar("PED-2009", "VEN-6009", TipoEnvio.SHALOM, "Provincia", EstadoPedido.POR_CONFIRMAR,
                LocalDateTime.of(2026, 10, 21, 15, 0));
        long gestor = jdbc.queryForObject("SELECT id_empleado FROM usuario WHERE username = 'gestor'", Long.class);
        empaquetado.registrar(id, TipoEnvio.SHALOM, "SHA-9384512", gestor, LocalDateTime.of(2026, 10, 21, 18, 0));

        assertThat(pedidos.buscarPorId(id).orElseThrow().idCourier()).isEqualTo("SHA-9384512");

        assertThat(pedidos.eliminar(id)).isTrue();
        assertThat(pedidos.buscarPorId(id)).isEmpty();
    }

    @Test
    void laBaseDeDatosRechazaMotorizadoEnProvincia() {
        assertThatThrownBy(() -> guardar("PED-2010", "VEN-6010", TipoEnvio.MOTORIZADO, "Provincia",
                EstadoPedido.EN_PREPARACION, LocalDateTime.of(2026, 10, 22, 9, 0)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void unaEdicionObsoletaNoRevierteElEstadoNiElCourier() {
        LocalDateTime ahora = LocalDateTime.of(2026, 10, 22, 9, 0);
        long id = guardar("PED-2013", "VEN-6013", TipoEnvio.OLVA, "Lima",
                EstadoPedido.LISTO_PARA_ENVIO, ahora);
        long version = pedidos.buscarPorId(id).orElseThrow().version();
        assertThat(pedidos.marcarPorConfirmar(id, TipoEnvio.SHALOM, ahora, version)).isTrue();
        assertThat(pedidos.actualizarAdmin(id, idCliente, "Provincia", TipoEnvio.OLVA,
                EstadoPedido.LISTO_PARA_ENVIO, ahora, version)).isFalse();
        assertThat(pedidos.marcarPorConfirmar(id, TipoEnvio.OLVA, ahora, version)).isFalse();
        Pedido vigente = pedidos.buscarPorId(id).orElseThrow();
        assertThat(vigente.estado()).isEqualTo(EstadoPedido.POR_CONFIRMAR);
        assertThat(vigente.envio()).isEqualTo(TipoEnvio.SHALOM);
        assertThat(vigente.ubicacion()).isEqualTo("Lima");
    }

    @Test
    void editarSinCambiarDeEstadoInvalidaOtraEdicionDelMismoPedido() {
        LocalDateTime fecha = LocalDateTime.of(2026, 10, 22, 9, 0);
        long id = guardar("PED-2014", "VEN-6014", TipoEnvio.OLVA, "Lima", EstadoPedido.ENTREGADO, fecha);
        long version = pedidos.buscarPorId(id).orElseThrow().version();
        assertThat(pedidos.actualizarAdmin(id, idCliente, "Provincia", TipoEnvio.OLVA,
                EstadoPedido.ENTREGADO, fecha, version)).isTrue();
        assertThat(pedidos.actualizarAdmin(id, idCliente, "Lima", TipoEnvio.OLVA,
                EstadoPedido.ENTREGADO, fecha, version)).isFalse();
        assertThat(pedidos.buscarPorId(id).orElseThrow().fechaActualizacion()).isEqualTo(fecha);
    }

    @Test
    void paginaConOrdenEstableYCalculaTotalesDelPeriodoCompleto() {
        LocalDate dia = LocalDate.of(2026, 3, 1);
        for (int i = 1; i <= 27; i++) {
            guardar("PED-" + (3100 + i), "VEN-" + (7100 + i), TipoEnvio.OLVA, "Lima",
                    EstadoPedido.EN_PREPARACION, dia.atStartOfDay());
        }
        var primera = pedidos.paginarPorPeriodo(dia, dia, "MARÍA", 1);
        var segunda = pedidos.paginarPorPeriodo(dia, dia, "MARÍA", 2);
        assertThat(primera.total()).isEqualTo(27);
        assertThat(primera.filas()).hasSize(25);
        assertThat(segunda.filas()).extracting(Pedido::codigo).containsExactly("PED-3102", "PED-3101");
        assertThat(pedidos.paginar("PED-3101", 999).filas()).extracting(Pedido::codigo).containsExactly("PED-3101");
        var totales = pedidos.totalesPeriodo(dia, dia);
        assertThat(totales.cantidad()).isEqualTo(27);
        var monto = item.subtotal().multiply(java.math.BigDecimal.valueOf(27));
        assertThat(totales.monto()).isEqualByComparingTo(monto);
        var grupo = pedidos.resumirPedidos(dia, dia).stream()
                .filter(f -> "EN_PREPARACION".equals(f.estado())).findFirst().orElseThrow();
        assertThat(grupo.cantidad()).isEqualTo(27);
        assertThat(grupo.unidades()).isEqualTo(54);
        assertThat(grupo.monto()).isEqualByComparingTo(monto);
        assertThat(pedidos.resumirVentasPorCategoria(dia, dia))
                .containsExactly(new PedidoDao.VentasCategoria(item.categoria(), 27, 54, monto),
                        new PedidoDao.VentasCategoria(null, 27, 54, monto));
    }

    @Test
    void elFiltroDeClientesCoincideEnTodasLasPaginas() {
        for (int i = 1; i <= 26; i++) {
            clientes.insertar(new DatosCliente("Cliente de página " + i, String.format("9000%04d", i),
                    "987 654 321", "Lima"));
        }
        assertThat(clientes.paginar("página", 1).filas()).hasSize(25);
        var segunda = clientes.paginar("página", 2);
        assertThat(segunda.total()).isEqualTo(26);
        assertThat(segunda.filas()).hasSize(1);
    }

    @Test
    void elConteoDeProductosPorCategoriaSaleDeLosProductosRegistrados() {
        Presentacion p = presentaciones.listarTodas().get(0);
        assertThat(categorias.productosPorCategoria().get(p.idCategoria())).isEqualTo(1);
        assertThat(categorias.totalProductosAsociados()).isEqualTo(1);
        catalogo.obtenerOCrearMedicina("Calma Kids", p.id());
        assertThat(categorias.totalProductosAsociados()).isEqualTo(1);
        catalogo.obtenerOCrearMedicina("Ansiedad", p.id());

        assertThat(categorias.productosPorCategoria().get(p.idCategoria())).isEqualTo(2);
        assertThat(categorias.totalProductosAsociados()).isEqualTo(2);
    }
}
