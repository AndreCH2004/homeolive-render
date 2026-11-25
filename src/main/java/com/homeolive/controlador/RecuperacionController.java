package com.homeolive.controlador;

import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.correo.NotificacionesCuenta;
import com.homeolive.cuenta.CuentaServicio;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class RecuperacionController {

    private static final String CORREO = "recuperacion.correo";
    private static final String TOKEN = "recuperacion.token";
    private static final String INICIO = "redirect:/recuperar-clave";
    private static final String CODIGO = "redirect:/recuperar-clave/codigo";
    private static final String NUEVA = "redirect:/recuperar-clave/nueva";
    static final String MENSAJE = "Si el correo está asociado a una cuenta habilitada y verificada, recibirás un código de recuperación.";

    private final CuentaServicio cuentas;
    private final NotificacionesCuenta correo;

    public RecuperacionController(CuentaServicio cuentas, NotificacionesCuenta correo) {
        this.cuentas = cuentas;
        this.correo = correo;
    }

    @GetMapping("/recuperar-clave")
    public String formulario(HttpServletRequest request, HttpSession sesion, Model model) {
        if (request.getParameter("expirada") != null) {
            model.addAttribute("error", AuthController.MENSAJE_EXPIRADA);
        }
        return pagina(sesion, model, "correo");
    }

    @PostMapping("/recuperar-clave")
    public String solicitar(@RequestParam(defaultValue = "") String correo,
                            @RequestParam(defaultValue = "false") boolean reenviar,
                            HttpServletRequest request, RedirectAttributes flash) {
        HttpSession sesion = request.getSession();
        if (UsuarioSesion.de(sesion) != null) {
            return "redirect:/mi-cuenta";
        }
        sesion.removeAttribute(TOKEN);
        String previo = (String) sesion.getAttribute(CORREO);
        String destino = reenviar && previo != null ? previo : CuentaServicio.normalizar(correo);
        sesion.setAttribute(CORREO, destino.length() <= 200 ? destino : "");
        if (cuentas.aceptarSolicitudRecuperacion(destino, request.getRemoteAddr())) {
            this.correo.enSegundoPlano(() -> cuentas.emitirRecuperacion(destino));
        }
        flash.addFlashAttribute("exito", MENSAJE);
        flash.addFlashAttribute("esperaReenvio", cuentas.segundosReenvio());
        return CODIGO;
    }

    @GetMapping("/recuperar-clave/codigo")
    public String formularioCodigo(HttpSession sesion, Model model) {
        if (sesion.getAttribute(CORREO) == null) {
            return INICIO;
        }
        return pagina(sesion, model, "codigo");
    }

    @PostMapping("/recuperar-clave/codigo")
    public String confirmar(@RequestParam(defaultValue = "") String codigo,
                            HttpServletRequest request, RedirectAttributes flash) {
        HttpSession sesion = request.getSession();
        if (UsuarioSesion.de(sesion) != null) {
            return "redirect:/mi-cuenta";
        }
        String token = cuentas.confirmarRecuperacion((String) sesion.getAttribute(CORREO), codigo, request.getRemoteAddr());
        if (token == null) {
            flash.addFlashAttribute("error", "Código incorrecto o vencido. Solicita otro e inténtalo de nuevo.");
            return sesion.getAttribute(CORREO) == null ? INICIO : CODIGO;
        }
        sesion.removeAttribute(CORREO);
        sesion.setAttribute(TOKEN, token);
        return NUEVA;
    }

    @GetMapping("/recuperar-clave/nueva")
    public String formularioClave(HttpSession sesion, Model model, RedirectAttributes flash) {
        if (!cuentas.puedeRecuperar(token(sesion))) {
            return autorizacionVencida(sesion, flash);
        }
        return pagina(sesion, model, "nueva");
    }

    @PostMapping("/recuperar-clave/nueva")
    public String recuperar(@RequestParam(defaultValue = "") String nueva,
                            @RequestParam(defaultValue = "") String confirmacion,
                            HttpSession sesion, RedirectAttributes flash) {
        if (UsuarioSesion.de(sesion) != null) {
            return "redirect:/mi-cuenta";
        }
        var resultado = cuentas.recuperar(token(sesion), nueva, confirmacion);
        if (resultado.error() != null) {
            if (!cuentas.puedeRecuperar(token(sesion))) {
                return autorizacionVencida(sesion, flash);
            }
            flash.addFlashAttribute("error", resultado.error());
            return NUEVA;
        }
        sesion.invalidate();
        flash.addFlashAttribute("exito", "Tu contraseña se actualizó. Ya puedes iniciar sesión.");
        return "redirect:/login";
    }

    private String autorizacionVencida(HttpSession sesion, RedirectAttributes flash) {
        sesion.removeAttribute(TOKEN);
        flash.addFlashAttribute("error", "La autorización venció o ya se usó. Solicita un nuevo código.");
        return INICIO;
    }

    private String token(HttpSession sesion) {
        return (String) sesion.getAttribute(TOKEN);
    }

    private String pagina(HttpSession sesion, Model model, String paso) {
        if (UsuarioSesion.de(sesion) != null) {
            return "redirect:/mi-cuenta";
        }
        model.addAttribute("paso", paso);
        return "recuperar-clave";
    }
}
