package com.homeolive.controlador;

import com.homeolive.acceso.CsrfFiltro;
import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.modelo.AutenticacionModelo;
import com.homeolive.modelo.ReglaNegocioException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    public static final String MENSAJE_EXPIRADA = "Tu sesión expiró. Vuelve a intentarlo.";

    private final AutenticacionModelo autenticacion;

    public AuthController(AutenticacionModelo autenticacion) {
        this.autenticacion = autenticacion;
    }

    @GetMapping("/login")
    public String login(HttpServletRequest request, Model model) {
        if (UsuarioSesion.de(request.getSession(false)) != null) {
            return "redirect:/inicio";
        }
        if (request.getParameter("expirada") != null) {
            model.addAttribute("error", MENSAJE_EXPIRADA);
        }
        return "login";
    }

    @PostMapping("/login")
    public String entrar(@RequestParam(name = "usuario", defaultValue = "") String usuario,
                         @RequestParam(name = "clave", defaultValue = "") String clave,
                         HttpServletRequest request, Model model) {
        try {
            UsuarioSesion autenticado = autenticacion.autenticar(usuario, clave);
            // Se descarta la sesión anterior y se crea una nueva al autenticar (evita fijación de sesión).
            HttpSession anterior = request.getSession(false);
            if (anterior != null) {
                anterior.invalidate();
            }
            HttpSession nueva = request.getSession(true);
            nueva.setAttribute(UsuarioSesion.SESION, autenticado);
            CsrfFiltro.token(nueva);
            return "redirect:/inicio";
        } catch (ReglaNegocioException e) {
            // Solo se registra el usuario escrito y el motivo genérico; nunca la contraseña.
            log.warn("Intento de login fallido para el usuario: {} ({})", paraLog(usuario), e.getMessage());
            model.addAttribute("error", e.getMessage());
            model.addAttribute("identificador", usuario);
            return "login";
        }
    }

    /** Recorta y limpia el texto escrito por el visitante para que no pueda falsear líneas del log. */
    private static String paraLog(String texto) {
        String limpio = texto == null ? "" : texto.replaceAll("[\\p{Cntrl}]", " ").trim();
        return limpio.length() > 60 ? limpio.substring(0, 60) + "…" : limpio;
    }

    @GetMapping("/logout")
    public String redirigirSalida(HttpServletRequest request) {
        return UsuarioSesion.de(request.getSession(false)) == null ? "redirect:/login" : "redirect:/inicio";
    }

    @PostMapping("/logout")
    public String salir(HttpSession sesion) {
        sesion.invalidate();
        return "redirect:/login";
    }
}
