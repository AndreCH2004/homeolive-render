package com.homeolive.acceso;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;

import java.util.Set;
import java.util.function.Supplier;

/**
 * Autenticación y autorización de cada petición: sin sesión se redirige al login; con sesión, el rol
 * debe tener permiso sobre la vista (o sobre las acciones que cuelgan de ella).
 */
public class AccesoInterceptor implements HandlerInterceptor {

    private static final Set<String> PUBLICAS = Set.of(
            "/login", "/recuperar-clave", "/recuperar-clave/codigo", "/recuperar-clave/nueva");
    private static final Set<String> RECURSOS_PUBLICOS = Set.of("/css/**", "/js/**", "/img/**");

    public static boolean esPublica(String ruta, String metodo) {
        return ruta.equals("/error") || (PUBLICAS.contains(ruta) && esLecturaOFormulario(metodo))
                || (ruta.startsWith("/actuator/health") && (metodo.equals("GET") || metodo.equals("HEAD")));
    }

    public static boolean esCompartida(String ruta, String metodo) {
        return switch (ruta) {
            case "/", "/catalogo" -> metodo.equals("GET") || metodo.equals("HEAD");
            case "/logout" -> esLecturaOFormulario(metodo);
            default -> false;
        };
    }

    private static boolean esLecturaOFormulario(String metodo) {
        return metodo.equals("GET") || metodo.equals("HEAD") || metodo.equals("POST");
    }

    private final Supplier<JdbcTemplate> jdbc;

    public AccesoInterceptor(Supplier<JdbcTemplate> jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        Object patron = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String rutaSolicitada = request.getRequestURI().substring(request.getContextPath().length());
        String ruta = patron == null ? rutaSolicitada : patron.toString();
        String metodo = request.getMethod();
        if (esPublica(ruta, metodo) || (handler instanceof ResourceHttpRequestHandler
                && (RECURSOS_PUBLICOS.contains(ruta) || rutaSolicitada.equals("/favicon.ico")))) {
            return true;
        }

        UsuarioSesion usuario = UsuarioSesion.de(request.getSession(false));

        if (usuario == null) {
            response.sendRedirect(request.getContextPath() + "/login");
            return false;
        }

        boolean vigente = Boolean.TRUE.equals(jdbc.get().queryForObject("""
                SELECT EXISTS (SELECT 1 FROM usuario u JOIN empleado e USING (id_empleado)
                    WHERE u.id_usuario = ? AND u.version_sesion = ? AND u.activo AND e.activo)
                """, Boolean.class, usuario.idUsuario(), usuario.versionSesion()));
        if (!vigente) {
            request.getSession(false).invalidate();
            response.sendRedirect(request.getContextPath() + "/login");
            return false;
        }

        if (!esCompartida(ruta, metodo) && Vista.porRuta(ruta).filter(usuario.rol()::puede).isEmpty()) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return false;
        }
        return true;
    }
}
