package com.homeolive.controlador;

import com.homeolive.acceso.Rol;
import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.acceso.Vista;
import com.homeolive.modelo.EmpleadoModelo;
import com.homeolive.modelo.ReglaNegocioException;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin-empleados")
public class AdminEmpleadoController {

    private final EmpleadoModelo empleados;

    public AdminEmpleadoController(EmpleadoModelo empleados) {
        this.empleados = empleados;
    }

    @GetMapping
    public String listar(Model model) {
        model.addAttribute("vista", Vista.ADMIN_EMPLEADOS);
        model.addAttribute("empleados", empleados.listar());
        model.addAttribute("cargos", EmpleadoModelo.CARGOS);
        model.addAttribute("roles", Rol.values());
        return "admin-empleados";
    }

    @GetMapping({"/{id}/editar", "/{id}/estado"})
    public ResponseEntity<Void> accionSoloPost() {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).header("Allow", "POST").build();
    }

    @PostMapping
    public String crear(HttpSession sesion, @ModelAttribute EmpleadoModelo.Datos datos,
                        @RequestParam(defaultValue = "") String clave, RedirectAttributes avisos) {
        return guardar(() -> empleados.crear(UsuarioSesion.de(sesion), datos, clave),
                "Empleado y cuenta creados correctamente.", avisos);
    }

    @PostMapping("/{id}/editar")
    public String editar(HttpSession sesion, @PathVariable long id, @ModelAttribute EmpleadoModelo.Datos datos,
                         RedirectAttributes avisos) {
        return guardar(() -> empleados.editar(UsuarioSesion.de(sesion), id, datos),
                "Empleado actualizado correctamente.", avisos);
    }

    @PostMapping("/{id}/estado")
    public String cambiarEstado(HttpSession sesion, @PathVariable long id, @RequestParam boolean activo,
                                RedirectAttributes avisos) {
        return guardar(() -> empleados.cambiarEstado(UsuarioSesion.de(sesion), id, activo),
                activo ? "Empleado activado correctamente." : "Empleado desactivado correctamente.", avisos);
    }

    private String guardar(Runnable operacion, String exito, RedirectAttributes avisos) {
        try {
            operacion.run();
            avisos.addFlashAttribute("mensaje", exito);
        } catch (ReglaNegocioException e) {
            avisos.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin-empleados";
    }
}
