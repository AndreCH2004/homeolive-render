package com.homeolive.controlador;

import com.homeolive.acceso.Rol;
import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.dao.ClienteDao;
import com.homeolive.modelo.DatosCliente;
import com.homeolive.modelo.PedidoModelo;
import com.homeolive.modelo.ProductosModelo;
import com.homeolive.modelo.SolicitudPedido;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;

import static com.homeolive.controlador.PeticionesConCsrf.post;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProductosInventarioTest extends PruebaIntegracion {

    private static final String RUTA = "/admin-productos";
    private static final String PRODUCTO = "Producto de prueba";
    private static final String[] ESCRITURAS = {"", "/1/editar", "/1/estado", "/1/combinaciones",
            "/combinaciones/1/precio", "/combinaciones/1/seguimiento", "/combinaciones/1/movimientos",
            "/insumos", "/insumos/1/editar", "/insumos/1/estado", "/insumos/1/ajuste"};

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ClienteDao clientes;
    @Autowired private ProductosModelo productos;
    @Autowired private PedidoModelo pedidos;
    @Autowired private PlatformTransactionManager transacciones;

    @Test
    void administraProductosYCombinacionesYPublicaSoloLasHabilitadas() throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        long presentacion = idPresentacion("Flores de Bach", "30 ml");
        long categoria = categoria(presentacion);
        mvc.perform(post(RUTA).session(admin).param("nombre", PRODUCTO).param("categoria", "" + categoria)
                        .param("presentacion", "" + presentacion))
                .andExpect(flash().attributeExists("mensaje"));
        long id = idProducto();
        mvc.perform(post(RUTA).session(admin).param("nombre", "producto de prueba").param("categoria", "" + categoria))
                .andExpect(flash().attribute("error", containsString("Ya existe")));
        assertThat(productos.combinaciones(id)).filteredOn(c -> c.id() != null)
                .singleElement().satisfies(c -> assertThat(c.idPresentacion()).isEqualTo(presentacion));

        cambiarCombinacion(admin, id, presentacion, true);
        long medicina = medicina(id, presentacion);
        mvc.perform(get("/catalogo").session(admin))
                .andExpect(jsonPath("$.categorias[?(@.nombre == 'Flores de Bach')].productos[*].nombre", hasItem(PRODUCTO)))
                .andExpect(jsonPath("$.categorias[?(@.nombre == 'Flores de Bach')].productos[*].presentaciones[*].idCombinacion",
                        hasItem((int) medicina)))
                .andExpect(jsonPath("$.categorias[?(@.nombre == 'Flores de Bach')].productos[*].presentaciones[*].precio",
                        hasItem(42.0)))
                .andExpect(jsonPath("$.categorias[?(@.nombre == 'Spirulina')].productos[*].nombre", hasItem("Spirulina")));

        cambiarCombinacion(admin, id, presentacion, false);
        assertThat(productos.combinaciones(id)).anyMatch(c -> Long.valueOf(medicina).equals(c.id()) && !c.activa());
        cambiarCombinacion(admin, id, presentacion, true);
        assertThat(medicina(id, presentacion)).isEqualTo(medicina);

        mvc.perform(post(RUTA + "/" + id + "/editar").session(admin).param("nombre", "Producto editado")
                        .param("categoria", "" + categoria))
                .andExpect(flash().attributeExists("mensaje"));
        mvc.perform(post(RUTA + "/" + id + "/estado").session(admin).param("activo", "false"))
                .andExpect(flash().attributeExists("mensaje"));
        mvc.perform(get("/catalogo").session(admin))
                .andExpect(jsonPath("$.categorias[?(@.nombre == 'Flores de Bach')].productos[*].nombre", hasItem("Flores de Bach")));
        mvc.perform(post(RUTA + "/" + id + "/estado").session(admin).param("activo", "true"))
                .andExpect(flash().attributeExists("mensaje"));
        mvc.perform(get(RUTA).session(admin).param("producto", "" + id))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Producto editado")));
    }

    @Test
    void rechazaTextoLibreProductoInactivoCombinacionInactivaYCategoriaIncorrecta() throws Exception {
        var vendedor = entrarComo(Rol.VENDEDOR);
        long presentacion = idPresentacion("Flores de Bach", "30 ml");
        long id = crearProducto(presentacion);
        rechazarVenta(vendedor, presentacion, "Texto libre");
        rechazarVenta(vendedor, idPresentacion("Spirulina", "45 gr"), "Texto libre");
        rechazarVenta(vendedor, presentacion, "");
        rechazarVenta(vendedor, idPresentacion("Spirulina", "45 gr"), PRODUCTO);

        productos.estadoCombinacion(id, presentacion, true);
        rechazarVenta(vendedor, idPresentacion("Spirulina", "45 gr"), PRODUCTO);
        productos.estadoCombinacion(id, presentacion, false);
        rechazarVenta(vendedor, presentacion, PRODUCTO);
        productos.estadoCombinacion(id, presentacion, true);
        productos.estadoProducto(id, false);
        rechazarVenta(vendedor, presentacion, PRODUCTO);
    }

    @Test
    void registraMovimientosConSaldoNegativoYRevierteLaSalidaAlEliminarElPedido() throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        var vendedor = entrarComo(Rol.VENDEDOR);
        long usuario = UsuarioSesion.de(admin).idUsuario();
        long presentacion = idPresentacion("Flores de Bach", "30 ml");
        long producto = crearProducto(presentacion);
        productos.estadoCombinacion(producto, presentacion, true);
        long medicina = medicina(producto, presentacion);
        String ruta = RUTA + "/combinaciones/" + medicina;
        mvc.perform(post(ruta + "/seguimiento").session(admin).param("producto", "" + producto)
                        .param("seguimiento", "true").param("inicial", "0").param("minimo", "1"))
                .andExpect(flash().attributeExists("mensaje"));
        for (String[] movimiento : new String[][]{{"ENTRADA", "2"}, {"AJUSTE", "-1"}}) {
            mvc.perform(post(ruta + "/movimientos").session(admin).param("producto", "" + producto)
                            .param("tipo", movimiento[0]).param("cantidad", movimiento[1]).param("motivo", "Prueba"))
                    .andExpect(flash().attributeExists("mensaje"));
        }
        assertThat(productos.historial(medicina)).allMatch(m -> m.idUsuario().equals(usuario));
        assertThat(stock(medicina)).isEqualTo(1);

        mvc.perform(venta(vendedor, presentacion, PRODUCTO)).andExpect(flash().attributeExists("mensaje"));
        assertThat(stock(medicina)).isEqualTo(-2);
        var salida = productos.historial(medicina).get(0);
        assertThat(salida.tipo()).isEqualTo("SALIDA");
        assertThat(salida.cantidad()).isEqualTo(-3);
        assertThat(salida.stockResultante()).isEqualTo(-2);
        assertThat(salida.idUsuario()).isEqualTo(UsuarioSesion.de(vendedor).idUsuario());
        assertThat(pedidos.obtener(salida.idPedido()).items()).singleElement().satisfies(item ->
                assertThat(item.precioUnitario()).isEqualByComparingTo("42.00"));
        mvc.perform(get(RUTA).session(admin).param("producto", "" + producto).param("historial", "" + medicina))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Stock bajo")))
                .andExpect(content().string(containsString("SALIDA")));

        mvc.perform(post("/admin-pedidos/" + salida.idPedido() + "/eliminar").session(admin)
                        .param("version", "0"))
                .andExpect(flash().attributeExists("mensaje"));
        assertThat(stock(medicina)).isEqualTo(1);
        var movimientos = productos.historial(medicina);
        assertThat(movimientos.get(0).tipo()).isEqualTo("REVERSION");
        assertThat(movimientos.get(0).cantidad()).isEqualTo(3);
        assertThat(movimientos.get(0).idUsuario()).isEqualTo(usuario);
        assertThat(movimientos.subList(0, 2)).allMatch(m -> m.idPedido() == null);

        mvc.perform(post(ruta + "/seguimiento").session(admin).param("producto", "" + producto))
                .andExpect(flash().attributeExists("mensaje"));
        assertThat(stock(medicina)).isNull();
        mvc.perform(venta(vendedor, presentacion, PRODUCTO)).andExpect(flash().attributeExists("mensaje"));
        assertThat(productos.historial(medicina)).hasSize(movimientos.size());
    }

    @Test
    void elPrecioPropioDelProductoSeVendeYLasVentasConservanSuPrecioHistorico() throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        var vendedor = entrarComo(Rol.VENDEDOR);
        long presentacion = idPresentacion("Flores de Bach", "30 ml");
        long producto = crearProducto(presentacion);
        productos.estadoCombinacion(producto, presentacion, true);
        long medicina = medicina(producto, presentacion);
        String ruta = RUTA + "/combinaciones/" + medicina + "/precio";

        // Sin precio propio usa el de la presentación de la categoría (S/ 42.00 en los datos de prueba).
        assertThat(combinacion(producto, presentacion).precio()).isEqualByComparingTo("42.00");
        assertThat(combinacion(producto, presentacion).tienePrecioPropio()).isFalse();

        for (String invalido : new String[]{"0", "-5", "1.234", "abc", "100000"}) {
            mvc.perform(post(ruta).session(admin).param("producto", "" + producto).param("precio", invalido))
                    .andExpect(flash().attributeExists("error"));
        }
        mvc.perform(post(ruta).session(admin).param("producto", "" + producto).param("precio", "55,50"))
                .andExpect(flash().attributeExists("mensaje"));
        assertThat(combinacion(producto, presentacion).precio()).isEqualByComparingTo("55.50");
        mvc.perform(get("/catalogo").session(vendedor))
                .andExpect(jsonPath("$.categorias[?(@.nombre == 'Flores de Bach')].productos[?(@.nombre == '"
                        + PRODUCTO + "')].presentaciones[*].precio", hasItem(55.5)));

        mvc.perform(venta(vendedor, presentacion, PRODUCTO)).andExpect(flash().attributeExists("mensaje"));
        long pedido = jdbc.queryForObject("SELECT MAX(id_pedido) FROM pedido_verificado", Long.class);
        assertThat(pedidos.obtener(pedido).items()).singleElement().satisfies(item ->
                assertThat(item.precioUnitario()).isEqualByComparingTo("55.50"));
        assertThat(pedidos.obtener(pedido).monto()).isEqualByComparingTo("166.50");

        // Cambiar o quitar el precio del catálogo no altera la venta ya registrada.
        mvc.perform(post(ruta).session(admin).param("producto", "" + producto).param("precio", ""))
                .andExpect(flash().attributeExists("mensaje"));
        assertThat(combinacion(producto, presentacion).tienePrecioPropio()).isFalse();
        assertThat(combinacion(producto, presentacion).precio()).isEqualByComparingTo("42.00");
        assertThat(pedidos.obtener(pedido).items().get(0).precioUnitario()).isEqualByComparingTo("55.50");
        assertThat(pedidos.obtener(pedido).monto()).isEqualByComparingTo("166.50");

        // Una combinación de otro producto no se puede tocar desde este producto.
        mvc.perform(post(RUTA + "/combinaciones/999999/precio").session(admin)
                        .param("producto", "" + producto).param("precio", "10"))
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    void elAltaAdministrativaTambienDescuentaElStock() throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        long presentacion = idPresentacion("Flores de Bach", "30 ml");
        long producto = crearProducto(presentacion);
        productos.estadoCombinacion(producto, presentacion, true);
        long medicina = medicina(producto, presentacion);
        productos.configurarStock(medicina, true, 1, null, UsuarioSesion.de(admin).idUsuario());
        long cliente = clientes.insertar(new DatosCliente("Cliente de prueba", "60000011", "955123456", "Lima"));
        mvc.perform(post("/admin-pedidos").session(admin).param("cliente", "" + cliente)
                        .param("ubicacion", "Lima").param("envio", "Motorizado")
                        .param("presentacion", "" + presentacion).param("producto", PRODUCTO).param("cantidad", "1"))
                .andExpect(flash().attributeExists("mensaje"));
        assertThat(stock(medicina)).isZero();
    }

    @Test
    void elStockYElMovimientoSeReviertenJuntosSiFallaLaTransaccion() throws Exception {
        long presentacion = idPresentacion("Flores de Bach", "30 ml");
        long producto = crearProducto(presentacion);
        productos.estadoCombinacion(producto, presentacion, true);
        long medicina = medicina(producto, presentacion);
        long usuario = UsuarioSesion.de(entrarComo(Rol.ADMINISTRADOR)).idUsuario();
        productos.configurarStock(medicina, true, 1, null, usuario);

        var anidada = new TransactionTemplate(transacciones);
        anidada.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        assertThatThrownBy(() -> anidada.executeWithoutResult(estado ->
                productos.moverStock(medicina, "AJUSTE", 2, "Usuario inválido", -1)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(stock(medicina)).isEqualTo(1);
        assertThat(productos.historial(medicina)).hasSize(1);

        long pedido = anidada.execute(estado -> {
            var registrado = pedidos.registrar(new SolicitudPedido("Rosa Martínez", "60000010", "955123456",
                    "Lima", "Motorizado", true, List.of(new SolicitudPedido.Linea(presentacion, PRODUCTO, 3))));
            assertThat(stock(medicina)).isEqualTo(-2);
            estado.setRollbackOnly();
            return registrado.id();
        });
        assertThat(pedidos.buscar(pedido)).isEmpty();
        assertThat(stock(medicina)).isEqualTo(1);
        assertThat(productos.historial(medicina)).hasSize(1);
    }

    @Test
    void administraInsumosConAjustesDecimalesYBajaLogica() throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        String ruta = RUTA + "/insumos";
        mvc.perform(post(ruta).session(admin).param("nombre", "Insumo de prueba").param("unidad", "m")
                        .param("stock", "5.25").param("minimo", "2.00"))
                .andExpect(flash().attributeExists("mensaje"));
        long id = productos.insumos().stream().filter(i -> i.nombre().equals("Insumo de prueba")).findFirst().orElseThrow().id();
        mvc.perform(post(ruta + "/" + id + "/editar").session(admin).param("nombre", "Insumo editado")
                        .param("unidad", "cm").param("minimo", "1.25"))
                .andExpect(flash().attributeExists("mensaje"));
        mvc.perform(post(ruta + "/" + id + "/ajuste").session(admin).param("cantidad", "-0.75"))
                .andExpect(flash().attributeExists("mensaje"));
        mvc.perform(post(ruta + "/" + id + "/ajuste").session(admin).param("cantidad", "-5"))
                .andExpect(flash().attributeExists("error"));
        mvc.perform(post(ruta + "/" + id + "/estado").session(admin).param("activo", "false"))
                .andExpect(flash().attributeExists("mensaje"));
        assertThat(productos.insumos().stream().filter(i -> i.id() == id).findFirst()).hasValueSatisfying(i -> {
            assertThat(i.activo()).isFalse();
            assertThat(i.nombre()).isEqualTo("Insumo editado");
            assertThat(i.unidad()).isEqualTo("cm");
            assertThat(i.stock()).isEqualByComparingTo(new BigDecimal("4.50"));
            assertThat(i.stockMinimo()).isEqualByComparingTo(new BigDecimal("1.25"));
        });
        mvc.perform(post(ruta + "/" + id + "/estado").session(admin).param("activo", "true"))
                .andExpect(flash().attributeExists("mensaje"));
        mvc.perform(get(RUTA).session(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Insumo editado")));
    }

    @ParameterizedTest
    @EnumSource(value = Rol.class, names = "ADMINISTRADOR", mode = EnumSource.Mode.EXCLUDE)
    void cadaRutaRechazaLosRolesNoAdministradores(Rol rol) throws Exception {
        var sesion = entrarComo(rol);
        mvc.perform(get(RUTA).session(sesion)).andExpect(status().isForbidden());
        for (String sufijo : ESCRITURAS) {
            mvc.perform(post(RUTA + sufijo).session(sesion)).andExpect(status().isForbidden());
        }
    }

    @Test
    void todasLasEscriturasExigenCsrfInclusoAlAdministrador() throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        for (String sufijo : ESCRITURAS) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(RUTA + sufijo).session(admin))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void alCrearElProductoSeEligeTamanoYPrecioYApareceAlVenderConEsePrecio() throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        var vendedor = entrarComo(Rol.VENDEDOR);
        long presentacion = idPresentacion("Flores de Bach", "30 ml");
        long categoria = categoria(presentacion);

        mvc.perform(post(RUTA).session(admin).param("nombre", PRODUCTO).param("categoria", "" + categoria)
                        .param("precio", "55.50"))
                .andExpect(flash().attribute("error", containsString("Elige la presentación")));
        mvc.perform(post(RUTA).session(admin).param("nombre", PRODUCTO).param("categoria", "" + categoria)
                        .param("presentacion", "" + idPresentacion("Spirulina", "45 gr")))
                .andExpect(flash().attribute("error", containsString("presentación activa")));
        assertThat(productos.productos()).noneMatch(p -> p.nombre().equals(PRODUCTO));

        mvc.perform(post(RUTA).session(admin).param("nombre", PRODUCTO).param("categoria", "" + categoria)
                        .param("presentacion", "" + presentacion).param("precio", "55.50"))
                .andExpect(flash().attributeExists("mensaje"))
                .andExpect(redirectedUrl(RUTA + "?producto=" + idProducto()));
        long id = idProducto();
        assertThat(combinacion(id, presentacion).precio()).isEqualByComparingTo("55.50");
        mvc.perform(get("/catalogo").session(vendedor))
                .andExpect(jsonPath("$.categorias[?(@.nombre == 'Flores de Bach')].productos[?(@.nombre == '"
                        + PRODUCTO + "')].presentaciones[*].precio", hasItem(55.5)));
        mvc.perform(venta(vendedor, presentacion, PRODUCTO)).andExpect(flash().attributeExists("mensaje"));
    }

    @Test
    void sinElegirTamanoSeHabilitanTodasLasPresentacionesDeLaCategoria() throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        long presentacion = idPresentacion("Flores de Bach", "30 ml");
        mvc.perform(post(RUTA).session(admin).param("nombre", PRODUCTO).param("categoria", "" + categoria(presentacion)))
                .andExpect(flash().attributeExists("mensaje"));
        var combinaciones = productos.combinaciones(idProducto());
        assertThat(combinaciones).isNotEmpty().allMatch(c -> c.id() != null && c.activa());
    }

    @Test
    void unProductoAntiguoSinCombinacionesSeVendeConLasPresentacionesDeSuCategoria() throws Exception {
        var vendedor = entrarComo(Rol.VENDEDOR);
        long presentacion = idPresentacion("Flores de Bach", "30 ml");
        long id = crearProducto(presentacion);
        assertThat(productos.combinaciones(id)).allMatch(c -> c.id() == null);

        mvc.perform(get("/catalogo").session(vendedor))
                .andExpect(jsonPath("$.categorias[?(@.nombre == 'Flores de Bach')].productos[?(@.nombre == '"
                        + PRODUCTO + "')].presentaciones[*].id", hasItem((int) presentacion)))
                .andExpect(jsonPath("$.categorias[?(@.nombre == 'Flores de Bach')].productos[?(@.nombre == '"
                        + PRODUCTO + "')].presentaciones[*].precio", hasItem(42.0)));
        mvc.perform(venta(vendedor, presentacion, PRODUCTO)).andExpect(flash().attributeExists("mensaje"));
        assertThat(combinacion(id, presentacion).id()).isNotNull();
        assertThat(combinacion(id, presentacion).activa()).isTrue();
    }

    @Test
    void gestionarLlevaALaSeccionDeGestionYElModalPermiteElegirTamanoYPrecio() throws Exception {
        var admin = entrarComo(Rol.ADMINISTRADOR);
        long id = crearProducto(idPresentacion("Flores de Bach", "30 ml"));
        mvc.perform(get(RUTA).session(admin))
                .andExpect(content().string(containsString("producto=" + id + "#gestion-producto")))
                .andExpect(content().string(containsString("name=\"presentacion\"")))
                .andExpect(content().string(containsString("name=\"precio\"")))
                .andExpect(content().string(containsString("data-categoria=")));
        mvc.perform(get(RUTA).session(admin).param("producto", "" + id))
                .andExpect(content().string(containsString("id=\"gestion-producto\"")));
    }

    private long categoria(long presentacion) {
        return presentacionesDao.buscarPorId(presentacion).orElseThrow().idCategoria();
    }

    private long crearProducto(long presentacion) {
        productos.guardarProducto(null, PRODUCTO, categoria(presentacion));
        return idProducto();
    }

    private long idProducto() {
        return productos.productos().stream().filter(p -> p.nombre().equals(PRODUCTO)).findFirst().orElseThrow().id();
    }

    private long medicina(long producto, long presentacion) {
        return productos.combinaciones(producto).stream().filter(c -> c.idPresentacion() == presentacion)
                .findFirst().orElseThrow().id();
    }

    private com.homeolive.dao.jdbc.ProductosDaoJdbc.Combinacion combinacion(long producto, long presentacion) {
        return productos.combinaciones(producto).stream().filter(c -> c.idPresentacion() == presentacion)
                .findFirst().orElseThrow();
    }

    private Integer stock(long medicina) {
        return jdbc.queryForObject("SELECT stock FROM medicina_talonario WHERE id_medicina_talonario = ?", Integer.class, medicina);
    }

    private void cambiarCombinacion(MockHttpSession admin, long producto, long presentacion, boolean activa) throws Exception {
        mvc.perform(post(RUTA + "/" + producto + "/combinaciones").session(admin)
                        .param("presentacion", "" + presentacion).param("activa", "" + activa))
                .andExpect(flash().attributeExists("mensaje"));
    }

    private void rechazarVenta(MockHttpSession vendedor, long presentacion, String producto) throws Exception {
        mvc.perform(venta(vendedor, presentacion, producto)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Selecciona un producto activo")));
    }

    private MockHttpServletRequestBuilder venta(MockHttpSession vendedor, long presentacion, String producto) {
        return post("/registro-pedidos").session(vendedor)
                .param("nombre", "Rosa Martínez").param("dni", "60000010").param("telefono", "955123456")
                .param("ubicacion", "Lima").param("envio", "Motorizado").param("pago", "true")
                .param("presentacion", "" + presentacion).param("producto", producto).param("cantidad", "3");
    }
}
