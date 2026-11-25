package com.homeolive.acceso;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Set;

@Component
public class CsrfFiltro extends OncePerRequestFilter {

    public static final String ATRIBUTO = "_csrf";
    private static final SecureRandom AZAR = new SecureRandom();
    private static final Set<String> ESCRITURAS = Set.of("POST", "PUT", "PATCH", "DELETE");

    public static String token(HttpSession sesion) {
        synchronized (sesion) {
            String token = (String) sesion.getAttribute(ATRIBUTO);
            if (token == null) {
                byte[] bytes = new byte[32];
                AZAR.nextBytes(bytes);
                token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
                sesion.setAttribute(ATRIBUTO, token);
            }
            return token;
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (ESCRITURAS.contains(request.getMethod())) {
            HttpSession sesion = request.getSession(false);
            String esperado = sesion == null ? null : (String) sesion.getAttribute(ATRIBUTO);
            String recibido = request.getHeader("X-CSRF-TOKEN");
            if (recibido == null) {
                recibido = request.getParameter(ATRIBUTO);
            }
            if (esperado == null || recibido == null || recibido.length() != esperado.length()
                    || !MessageDigest.isEqual(esperado.getBytes(StandardCharsets.UTF_8),
                            recibido.getBytes(StandardCharsets.UTF_8))) {
                rechazar(request, response, sesion);
                return;
            }
        }
        chain.doFilter(request, response);
    }

    /**
     * Sin usuario autenticado, el token suele faltar porque la sesión expiró o la instancia se reinició
     * (Render Free suspende el servicio). En ese caso se redirige por GET al formulario correspondiente, sin
     * ejecutar la acción. Con un usuario autenticado, un token inválido se rechaza con 403.
     */
    private static void rechazar(HttpServletRequest request, HttpServletResponse response, HttpSession sesion)
            throws IOException {
        if (UsuarioSesion.de(sesion) != null) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        String ruta = request.getRequestURI().substring(request.getContextPath().length());
        String destino = ruta.equals("/recuperar-clave") || ruta.startsWith("/recuperar-clave/")
                ? "/recuperar-clave?expirada" : "/login?expirada";
        response.setStatus(HttpServletResponse.SC_SEE_OTHER);
        response.setHeader("Location", request.getContextPath() + destino);
    }
}
