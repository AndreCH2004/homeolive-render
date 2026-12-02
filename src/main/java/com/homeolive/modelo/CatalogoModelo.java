package com.homeolive.modelo;

import com.homeolive.dao.CatalogoDao;
import com.homeolive.dao.PresentacionDao;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class CatalogoModelo {

    private final PresentacionDao presentaciones;
    private final CatalogoDao catalogo;

    public CatalogoModelo(PresentacionDao presentaciones, CatalogoDao catalogo) {
        this.presentaciones = presentaciones;
        this.catalogo = catalogo;
    }

    /** Categorías con sus presentaciones vigentes (y precio), en el orden en que se muestran al vender. */
    public Catalogo arbol() {
        var grupos = presentaciones.listarTodas().stream().filter(Presentacion::activa)
                .collect(Collectors.groupingBy(Presentacion::idCategoria, LinkedHashMap::new, Collectors.toList()));
        return new Catalogo(grupos.values().stream().map(this::crearCategoria).toList());
    }

    private Catalogo.Categoria crearCategoria(List<Presentacion> grupo) {
        Presentacion primera = grupo.get(0);
        var porId = grupo.stream().collect(Collectors.toMap(Presentacion::id, Function.identity()));
        var productos = new LinkedHashMap<Long, Catalogo.Producto>();
        var sinCombinaciones = catalogo.productosSinCombinaciones(primera.idCategoria());
        for (var fila : catalogo.listarProductosVendibles(primera.idCategoria())) {
            var producto = productos.computeIfAbsent(fila.id(), id ->
                    new Catalogo.Producto(id, fila.nombre(), new ArrayList<>()));
            if (sinCombinaciones.contains(fila.id())) {
                // Producto recién creado sin presentaciones configuradas: se ofrece con todas las de su
                // categoría al precio de la presentación; la combinación se crea al registrar el pedido.
                if (producto.presentaciones().isEmpty()) {
                    grupo.forEach(p -> producto.presentaciones().add(opcion(p, null)));
                }
                continue;
            }
            if (fila.idPresentacion() != null && porId.containsKey(fila.idPresentacion())) {
                // El producto se vende a su precio propio o, si no tiene, al de la presentación.
                Presentacion p = porId.get(fila.idPresentacion());
                producto.presentaciones().add(new Catalogo.Opcion(p.id(), p.etiqueta(),
                        fila.precio() == null ? p.precio() : fila.precio(), fila.idMedicina()));
            }
        }
        List<Catalogo.Producto> opciones = productos.values().stream()
                .map(p -> new Catalogo.Producto(p.id(), p.nombre(), List.copyOf(p.presentaciones()))).toList();
        if (opciones.isEmpty()) {
            var compatibles = grupo.stream()
                    .filter(p -> catalogo.permiteProductoDeCategoria(p.idCategoria(), p.id(), p.categoria()))
                    .map(p -> opcion(p, null)).toList();
            if (!compatibles.isEmpty()) {
                opciones = List.of(new Catalogo.Producto(null, primera.categoria(), compatibles));
            }
        }
        return new Catalogo.Categoria(primera.categoria(), grupo.stream().map(p -> opcion(p, null)).toList(), opciones);
    }

    private static Catalogo.Opcion opcion(Presentacion p, Long combinacion) {
        return new Catalogo.Opcion(p.id(), p.etiqueta(), p.precio(), combinacion);
    }
}
