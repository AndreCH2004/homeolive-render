package com.homeolive.controlador;

import com.homeolive.acceso.CaptchaServicio;
import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.modelo.AutenticacionModelo;
import com.homeolive.modelo.ReglaNegocioException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class AuthController {

    static final String MENSAJE_CAPTCHA = "Confirma que no eres un robot e inténtalo de nuevo.";

    private final AutenticacionModelo autenticacion;
    private final CaptchaServicio captcha;

    public AuthController(AutenticacionModelo autenticacion, CaptchaServicio captcha) {
        this.autenticacion = autenticacion;
        this.captcha = captcha;
    }

    @GetMapping("/login")
    public String login(HttpServletRequest request, Model model) {
        if (UsuarioSesion.de(request.getSession(false)) != null) {
            return "redirect:/inicio";
        }
        datosCaptcha(model);
        return "login";
    }

    @PostMapping("/login")
    public String entrar(@RequestParam(name = "usuario", defaultValue = "") String usuario,
                         @RequestParam(name = "clave", defaultValue = "") String clave,
                         @RequestParam(name = "g-recaptcha-response", defaultValue = "") String respuestaCaptcha,
                         HttpServletRequest request, Model model) {
        // El captcha se comprueba antes que la contraseña y no cuenta como intento fallido del usuario.
        if (!captcha.verificar(respuestaCaptcha, request.getRemoteAddr())) {
            model.addAttribute("error", MENSAJE_CAPTCHA);
            model.addAttribute("identificador", usuario);
            datosCaptcha(model);
            return "login";
        }
        try {
            UsuarioSesion autenticado = autenticacion.autenticar(usuario, clave);
            // Se descarta la sesión anterior y se crea una nueva al autenticar (evita fijación de sesión).
            HttpSession anterior = request.getSession(false);
            if (anterior != null) {
                anterior.invalidate();
            }
            request.getSession(true).setAttribute(UsuarioSesion.SESION, autenticado);
            return "redirect:/inicio";
        } catch (ReglaNegocioException e) {
            model.addAttribute("error", e.getMessage());
            model.addAttribute("identificador", usuario);
            datosCaptcha(model);
            return "login";
        }
    }

    private void datosCaptcha(Model model) {
        model.addAttribute("captchaActivo", captcha.activo());
        model.addAttribute("claveSitio", captcha.claveSitio());
    }

    @GetMapping("/logout")
    public String salir(HttpSession sesion) {
        sesion.invalidate();
        return "redirect:/login";
    }
}
