package com.homeolive.acceso;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.env.Environment;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class CabecerasSeguridadFiltro extends OncePerRequestFilter {

    private static final String CSP = String.join("; ",
            "default-src 'self'",
            "script-src 'self'",
            "style-src 'self' https://fonts.googleapis.com",
            "font-src 'self' https://fonts.gstatic.com",
            "object-src 'none'",
            "base-uri 'self'",
            "form-action 'self'",
            "frame-ancestors 'none'");

    private final Environment entorno;

    public CabecerasSeguridadFiltro(Environment entorno) {
        this.entorno = entorno;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest solicitud, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        respuesta.setHeader("X-Content-Type-Options", "nosniff");
        respuesta.setHeader("Referrer-Policy", "same-origin");
        respuesta.setHeader("X-Frame-Options", "DENY");
        respuesta.setHeader("Content-Security-Policy", CSP);
        if (solicitud.isSecure() && entorno.matchesProfiles("prod")) {
            respuesta.setHeader("Strict-Transport-Security", "max-age=31536000");
        }
        cadena.doFilter(solicitud, respuesta);
    }
}
