package com.homeolive.modelo;

import com.homeolive.dao.PresentacionDao;
import com.homeolive.dao.jdbc.InventarioDaoJdbc;
import com.homeolive.dao.jdbc.ProductosDaoJdbc;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Component
public class ProductosModelo {

    private final ProductosDaoJdbc datos;
    private final InventarioDaoJdbc inventario;
    private final CategoriaProductoModelo categorias;
    private final PresentacionDao presentaciones;

    public ProductosModelo(ProductosDaoJdbc datos, InventarioDaoJdbc inventario,
                           CategoriaProductoModelo categorias, PresentacionDao presentaciones) {
        this.datos = datos;
        this.inventario = inventario;
        this.categorias = categorias;
        this.presentaciones = presentaciones;
    }

    public List<ProductosDaoJdbc.Producto> productos() {
        return datos.productos();
    }

    public List<ProductosDaoJdbc.Combinacion> combinaciones(long producto) {
        return datos.combinaciones(producto);
    }

    public List<InventarioDaoJdbc.Movimiento> historial(long combinacion) {
        return inventario.historial(combinacion);
    }

    public List<ProductosDaoJdbc.Insumo> insumos() {
        return datos.insumos();
    }

    /**
     * Crea el producto y lo deja listo para vender: con la presentación elegida (y su precio propio, si se
     * indica) o, si no se elige ninguna, con todas las presentaciones activas de su categoría.
     */
    @Transactional
    public long crearProducto(String nombre, long categoria, Long presentacion, String precioTexto) {
        boolean conPrecio = precioTexto != null && !precioTexto.isBlank();
        if (conPrecio && presentacion == null) {
            throw new ReglaNegocioException("Elige la presentación (tamaño) para fijar su precio.");
        }
        BigDecimal precio = conPrecio ? PresentacionModelo.validarPrecio(precioTexto) : null;
        if (presentacion != null && presentaciones.buscarPorId(presentacion)
                .filter(p -> p.activa() && p.idCategoria() == categoria).isEmpty()) {
            throw new ReglaNegocioException("Selecciona una presentación activa de la categoría del producto.");
        }
        long id = guardarProducto(null, nombre, categoria);
        var habilitables = datos.combinaciones(id).stream().filter(ProductosDaoJdbc.Combinacion::habilitable).toList();
        if (presentacion == null) {
            habilitables.forEach(c -> datos.crearCombinacion(id, c.idPresentacion()));
            return id;
        }
        if (habilitables.stream().noneMatch(c -> c.idPresentacion() == presentacion)) {
            throw new ReglaNegocioException("Selecciona una presentación activa de la categoría del producto.");
        }
        datos.crearCombinacion(id, presentacion);
        if (precio != null) {
            datos.combinaciones(id).stream()
                    .filter(c -> c.id() != null && c.idPresentacion() == presentacion).findFirst()
                    .ifPresent(c -> datos.fijarPrecio(c.id(), precio));
        }
        return id;
    }

    @Transactional
    public long guardarProducto(Long id, String nombre, long categoria) {
        String limpio = Validaciones.producto(nombre, "");
        if (limpio.isEmpty()) {
            throw new ReglaNegocioException("El nombre del producto es obligatorio.");
        }
        if (categorias.buscar(categoria).isEmpty()) {
            throw new ReglaNegocioException("Selecciona una categoría activa.");
        }
        String duplicado = "Ya existe un producto con ese nombre.";
        if (datos.existeNombre(limpio, id == null ? 0 : id)) {
            throw new ReglaNegocioException(duplicado);
        }
        try {
            if (id == null) {
                return datos.crearProducto(limpio, categoria);
            }
            comprobarActualizado(datos.editarProducto(id, limpio, categoria), "El producto no existe.");
            return id;
        } catch (DuplicateKeyException e) {
            throw new ReglaNegocioException(duplicado);
        }
    }

    public void estadoProducto(long id, boolean activo) {
        comprobarActualizado(datos.estadoProducto(id, activo), "El producto no existe.");
    }

    @Transactional
    public void estadoCombinacion(long producto, long presentacion, boolean activa) {
        if (!datos.bloquearProducto(producto)) {
            throw new ReglaNegocioException("El producto no existe.");
        }
        var combinacion = datos.combinaciones(producto).stream()
                .filter(c -> c.idPresentacion() == presentacion).findFirst()
                .orElseThrow(() -> new ReglaNegocioException("Selecciona una presentación de la categoría del producto."));
        if (activa && !combinacion.habilitable()) {
            throw new ReglaNegocioException("Selecciona una presentación activa de la categoría del producto.");
        }
        if (combinacion.id() != null) {
            datos.estadoCombinacion(combinacion.id(), activa);
        } else if (activa) {
            datos.crearCombinacion(producto, presentacion);
        }
    }

    /**
     * Fija el precio propio de una combinación del producto. Un texto vacío vuelve a usar el precio de la
     * presentación de la categoría. Las ventas ya registradas conservan su precio.
     */
    @Transactional
    public void fijarPrecio(long producto, long combinacion, String precioTexto) {
        if (!datos.bloquearProducto(producto)) {
            throw new ReglaNegocioException("El producto no existe.");
        }
        boolean pertenece = datos.combinaciones(producto).stream()
                .anyMatch(c -> c.id() != null && c.id() == combinacion);
        if (!pertenece) {
            throw new ReglaNegocioException("Habilita primero la presentación para este producto.");
        }
        BigDecimal precio = precioTexto == null || precioTexto.isBlank()
                ? null : PresentacionModelo.validarPrecio(precioTexto);
        comprobarActualizado(datos.fijarPrecio(combinacion, precio), "La combinación no existe.");
    }

    @Transactional
    public void configurarStock(long id, boolean seguimiento, Integer inicial, Integer minimo, long usuario) {
        Integer stock = inventario.bloquearYLeerStock(id);
        if (minimo != null && minimo < 0) {
            throw new ReglaNegocioException("El stock mínimo debe ser mayor o igual a cero.");
        }
        if (!seguimiento) {
            inventario.configurarStock(id, null, minimo);
        } else if (stock != null) {
            inventario.configurarStock(id, stock, minimo);
        } else {
            if (inicial == null) {
                throw new ReglaNegocioException("Ingresa el stock inicial para activar el seguimiento.");
            }
            inventario.configurarStock(id, 0, minimo);
            if (inicial != 0) {
                inventario.mover(id, "AJUSTE", inicial, "Stock inicial", null, usuario, true);
            }
        }
    }

    @Transactional
    public void moverStock(long id, String tipo, int cantidad, String motivo, long usuario) {
        String detalle = motivo == null ? "" : motivo.trim();
        if ((!"ENTRADA".equals(tipo) && !"AJUSTE".equals(tipo)) || cantidad == 0
                || ("ENTRADA".equals(tipo) && cantidad < 0)) {
            throw new ReglaNegocioException("Ingresa una entrada positiva o un ajuste distinto de cero.");
        }
        if (detalle.isEmpty() || detalle.length() > 200) {
            throw new ReglaNegocioException("Ingresa un motivo de hasta 200 caracteres.");
        }
        inventario.mover(id, tipo, cantidad, detalle, null, usuario, true);
    }

    public void guardarInsumo(Long id, String nombre, String unidad, BigDecimal stock, BigDecimal minimo) {
        String nombreLimpio = nombre == null ? "" : nombre.trim();
        String unidadLimpia = unidad == null ? "" : unidad.trim();
        if (nombreLimpio.isEmpty() || nombreLimpio.length() > 100 || unidadLimpia.isEmpty() || unidadLimpia.length() > 10) {
            throw new ReglaNegocioException("Ingresa un nombre de hasta 100 caracteres y una unidad de hasta 10.");
        }
        if ((id == null && !decimalValido(stock, false)) || (minimo != null && !decimalValido(minimo, false))) {
            throw new ReglaNegocioException("El stock y el mínimo deben ser cantidades no negativas con hasta dos decimales.");
        }
        try {
            if (id == null) {
                datos.crearInsumo(nombreLimpio, unidadLimpia, stock, minimo);
            } else {
                comprobarActualizado(datos.editarInsumo(id, nombreLimpio, unidadLimpia, minimo), "El insumo no existe.");
            }
        } catch (DuplicateKeyException e) {
            throw new ReglaNegocioException("Ya existe un insumo con ese nombre.");
        }
    }

    public void estadoInsumo(long id, boolean activo) {
        comprobarActualizado(datos.estadoInsumo(id, activo), "El insumo no existe.");
    }

    public void ajustarInsumo(long id, BigDecimal cantidad) {
        if (!decimalValido(cantidad, true) || cantidad.signum() == 0) {
            throw new ReglaNegocioException("Ingresa un ajuste distinto de cero con hasta dos decimales.");
        }
        comprobarActualizado(datos.ajustarInsumo(id, cantidad),
                "No se pudo ajustar el stock. Verifica el insumo y el saldo resultante.");
    }

    private static boolean decimalValido(BigDecimal cantidad, boolean admiteNegativo) {
        return cantidad != null && (admiteNegativo || cantidad.signum() >= 0)
                && cantidad.stripTrailingZeros().scale() <= 2
                && cantidad.abs().compareTo(new BigDecimal("99999999.99")) <= 0;
    }

    private static void comprobarActualizado(int filas, String mensaje) {
        if (filas == 0) {
            throw new ReglaNegocioException(mensaje);
        }
    }
}
