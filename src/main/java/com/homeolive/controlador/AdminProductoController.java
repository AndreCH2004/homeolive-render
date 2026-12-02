package com.homeolive.controlador;

import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.acceso.Vista;
import com.homeolive.modelo.CategoriaProductoModelo;
import com.homeolive.modelo.PresentacionModelo;
import com.homeolive.modelo.ProductosModelo;
import com.homeolive.modelo.ReglaNegocioException;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;

@Controller
@RequestMapping("/admin-productos")
public class AdminProductoController {

    private final ProductosModelo productos;
    private final CategoriaProductoModelo categorias;
    private final PresentacionModelo presentaciones;

    public AdminProductoController(ProductosModelo productos, CategoriaProductoModelo categorias,
                                   PresentacionModelo presentaciones) {
        this.productos = productos;
        this.categorias = categorias;
        this.presentaciones = presentaciones;
    }

    @GetMapping
    public String listar(@RequestParam(required = false) Long producto, @RequestParam(required = false) Long historial,
                         Model model) {
        model.addAttribute("vista", Vista.ADMIN_PRODUCTOS);
        var listado = productos.productos();
        model.addAttribute("productos", listado);
        model.addAttribute("categorias", categorias.listar(null));
        model.addAttribute("presentaciones", presentaciones.listar());
        model.addAttribute("insumos", productos.insumos());
        listado.stream().filter(p -> producto != null && p.id() == producto).findFirst().ifPresent(p -> {
            model.addAttribute("seleccionado", p);
            var combinaciones = productos.combinaciones(p.id());
            model.addAttribute("combinaciones", combinaciones);
            combinaciones.stream().filter(c -> historial != null && historial.equals(c.id())).findFirst()
                    .ifPresent(c -> {
                        model.addAttribute("combinacionHistorial", c);
                        model.addAttribute("movimientos", productos.historial(c.id()));
                    });
        });
        return "admin-productos";
    }

    @PostMapping
    public String crear(@RequestParam String nombre, @RequestParam long categoria,
                        @RequestParam(required = false) Long presentacion,
                        @RequestParam(defaultValue = "") String precio, RedirectAttributes avisos) {
        try {
            long id = productos.crearProducto(nombre, categoria, presentacion, precio);
            avisos.addFlashAttribute("mensaje", "Producto creado. Ya aparece en Registro de pedidos.");
            avisos.addAttribute("producto", id);
        } catch (ReglaNegocioException e) {
            avisos.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin-productos";
    }

    @PostMapping("/{id}/editar")
    public String editar(@PathVariable long id, @RequestParam String nombre, @RequestParam long categoria,
                         RedirectAttributes avisos) {
        return guardar(avisos, id, () -> productos.guardarProducto(id, nombre, categoria));
    }

    @PostMapping("/{id}/estado")
    public String estado(@PathVariable long id, @RequestParam boolean activo, RedirectAttributes avisos) {
        return guardar(avisos, id, () -> productos.estadoProducto(id, activo));
    }

    @PostMapping("/{id}/combinaciones")
    public String combinacion(@PathVariable long id, @RequestParam long presentacion, @RequestParam boolean activa,
                               RedirectAttributes avisos) {
        return guardar(avisos, id, () -> productos.estadoCombinacion(id, presentacion, activa));
    }

    @PostMapping("/combinaciones/{id}/precio")
    public String precio(@PathVariable long id, @RequestParam long producto,
                         @RequestParam(defaultValue = "") String precio, RedirectAttributes avisos) {
        return guardar(avisos, producto, () -> productos.fijarPrecio(producto, id, precio));
    }

    @PostMapping("/combinaciones/{id}/seguimiento")
    public String seguimiento(@PathVariable long id, @RequestParam long producto,
                               @RequestParam(defaultValue = "false") boolean seguimiento,
                               @RequestParam(required = false) Integer inicial, @RequestParam(required = false) Integer minimo,
                               HttpSession sesion, RedirectAttributes avisos) {
        return guardar(avisos, producto, () -> productos.configurarStock(id, seguimiento, inicial, minimo,
                UsuarioSesion.de(sesion).idUsuario()));
    }

    @PostMapping("/combinaciones/{id}/movimientos")
    public String movimiento(@PathVariable long id, @RequestParam long producto, @RequestParam String tipo,
                              @RequestParam int cantidad, @RequestParam String motivo, HttpSession sesion,
                              RedirectAttributes avisos) {
        return guardar(avisos, producto, () -> productos.moverStock(id, tipo, cantidad, motivo,
                UsuarioSesion.de(sesion).idUsuario()));
    }

    @PostMapping("/insumos")
    public String crearInsumo(@RequestParam String nombre, @RequestParam String unidad, @RequestParam BigDecimal stock,
                               @RequestParam(required = false) BigDecimal minimo, RedirectAttributes avisos) {
        return guardar(avisos, null, () -> productos.guardarInsumo(null, nombre, unidad, stock, minimo));
    }

    @PostMapping("/insumos/{id}/editar")
    public String editarInsumo(@PathVariable long id, @RequestParam String nombre, @RequestParam String unidad,
                                @RequestParam(required = false) BigDecimal minimo, RedirectAttributes avisos) {
        return guardar(avisos, null, () -> productos.guardarInsumo(id, nombre, unidad, null, minimo));
    }

    @PostMapping("/insumos/{id}/estado")
    public String estadoInsumo(@PathVariable long id, @RequestParam boolean activo, RedirectAttributes avisos) {
        return guardar(avisos, null, () -> productos.estadoInsumo(id, activo));
    }

    @PostMapping("/insumos/{id}/ajuste")
    public String ajustarInsumo(@PathVariable long id, @RequestParam BigDecimal cantidad, RedirectAttributes avisos) {
        return guardar(avisos, null, () -> productos.ajustarInsumo(id, cantidad));
    }

    private String guardar(RedirectAttributes avisos, Long producto, Runnable operacion) {
        try {
            operacion.run();
            avisos.addFlashAttribute("mensaje", "Cambios guardados correctamente.");
        } catch (ReglaNegocioException e) {
            avisos.addFlashAttribute("error", e.getMessage());
        }
        if (producto != null) {
            avisos.addAttribute("producto", producto);
        }
        return "redirect:/admin-productos";
    }
}
