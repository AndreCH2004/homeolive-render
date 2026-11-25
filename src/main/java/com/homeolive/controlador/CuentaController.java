package com.homeolive.controlador;

import static com.homeolive.cuenta.CuentaServicio.Proposito.CAMBIO_CORREO;
import static com.homeolive.cuenta.CuentaServicio.Proposito.VERIFICAR_CORREO;

import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.acceso.Vista;
import com.homeolive.cuenta.CuentaServicio;
import com.homeolive.cuenta.CuentaServicio.Emision;
import com.homeolive.cuenta.CuentaServicio.Resultado;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class CuentaController {

    private static final String REDIRIGIR = "redirect:/mi-cuenta";
    private final CuentaServicio cuentas;

    public CuentaController(CuentaServicio cuentas) {
        this.cuentas = cuentas;
    }

    @GetMapping("/mi-cuenta")
    public String cuenta(HttpServletRequest request, Model model) {
        var estado = cuentas.estado(usuario(request));
        if (estado == null) {
            request.getSession(false).invalidate();
            return "redirect:/login";
        }
        model.addAttribute("vista", Vista.MI_CUENTA);
        model.addAttribute("cuenta", estado);
        return "mi-cuenta";
    }

    @PostMapping("/mi-cuenta/verificar/enviar")
    public String enviarVerificacion(HttpServletRequest request, RedirectAttributes flash) {
        return entregar(cuentas.emitirCuenta(usuario(request), VERIFICAR_CORREO, "", "", request.getRemoteAddr()), flash);
    }

    @PostMapping("/mi-cuenta/verificar/confirmar")
    public String verificar(@RequestParam(defaultValue = "") String codigo,
                            HttpServletRequest request, RedirectAttributes flash) {
        return resultado(cuentas.confirmarCuenta(usuario(request), VERIFICAR_CORREO, codigo, request.getRemoteAddr()),
                "Tu correo quedó verificado.", request, flash);
    }

    @PostMapping("/mi-cuenta/correo/enviar")
    public String enviarCambio(@RequestParam(defaultValue = "") String actual,
                               @RequestParam(defaultValue = "") String correo,
                               HttpServletRequest request, RedirectAttributes flash) {
        return entregar(cuentas.emitirCuenta(usuario(request), CAMBIO_CORREO, actual, correo, request.getRemoteAddr()), flash);
    }

    @PostMapping("/mi-cuenta/correo/confirmar")
    public String confirmarCambio(@RequestParam(defaultValue = "") String codigo,
                                  HttpServletRequest request, RedirectAttributes flash) {
        try {
            return resultado(cuentas.confirmarCuenta(usuario(request), CAMBIO_CORREO, codigo, request.getRemoteAddr()),
                    "Tu correo se actualizó y quedó verificado.", request, flash);
        } catch (DuplicateKeyException e) {
            flash.addFlashAttribute("error", CuentaServicio.ERROR_CORREO);
            return REDIRIGIR;
        }
    }

    @PostMapping("/mi-cuenta/clave")
    public String cambiarClave(@RequestParam(defaultValue = "") String actual,
                               @RequestParam(defaultValue = "") String nueva,
                               @RequestParam(defaultValue = "") String confirmacion,
                               HttpServletRequest request, RedirectAttributes flash) {
        return resultado(cuentas.cambiarClave(usuario(request), actual, nueva, confirmacion),
                "Tu contraseña se actualizó.", request, flash);
    }

    private String entregar(Emision emision, RedirectAttributes flash) {
        if (emision.error() != null) {
            flash.addFlashAttribute("error", emision.error());
        } else if (cuentas.entregar(emision)) {
            flash.addFlashAttribute("exito", "Enviamos el código al correo indicado.");
        } else {
            flash.addFlashAttribute("error", "No se pudo enviar el código. Inténtalo de nuevo más tarde.");
        }
        return REDIRIGIR;
    }

    private String resultado(Resultado resultado, String exito, HttpServletRequest request, RedirectAttributes flash) {
        if (resultado.error() != null) {
            flash.addFlashAttribute("error", resultado.error());
        } else {
            if (resultado.version() != null) {
                var sesion = request.getSession(false);
                UsuarioSesion actual = UsuarioSesion.de(sesion);
                if (actual == null) {
                    return "redirect:/login";
                }
                sesion.setAttribute(UsuarioSesion.SESION, actual.conVersion(resultado.version()));
            }
            flash.addFlashAttribute("exito", exito);
        }
        return REDIRIGIR;
    }

    private UsuarioSesion usuario(HttpServletRequest request) {
        return UsuarioSesion.de(request.getSession(false));
    }
}
