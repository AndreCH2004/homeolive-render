package com.homeolive.modelo;

import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.dao.UsuarioDao;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;


/**
 * Autenticación por usuario (o correo) y contraseña. Las contraseñas se comparan contra su hash BCrypt;
 * el mensaje de error es el mismo si falla el usuario o la clave, para no revelar qué cuentas existen.
 */
@Component
public class AutenticacionModelo {

    static final String MENSAJE_GENERICO = "Usuario o contraseña incorrectos.";
    static final String MENSAJE_BLOQUEO = "Demasiados intentos fallidos. Espera unos minutos e inténtalo de nuevo.";

    private final UsuarioDao usuarios;
    private final PasswordEncoder codificador;
    private final ControlIntentos intentos;
    /** Hash de relleno: permite gastar el mismo tiempo de cálculo aunque el usuario no exista. */
    private final String hashFicticio;

    public AutenticacionModelo(UsuarioDao usuarios, PasswordEncoder codificador, ControlIntentos intentos) {
        this.usuarios = usuarios;
        this.codificador = codificador;
        this.intentos = intentos;
        this.hashFicticio = codificador.encode("clave-inexistente");
    }

    public UsuarioSesion autenticar(String identificador, String clave) {
        String id = identificador == null ? "" : identificador.trim().toLowerCase(Locale.ROOT);
        if (id.isEmpty() || clave == null || clave.isEmpty()) {
            throw new ReglaNegocioException(MENSAJE_GENERICO);
        }
        Optional<Usuario> encontrado = usuarios.buscarPorUsernameOCorreo(id).filter(Usuario::activo);
        boolean claveAdmisible = clave.getBytes(StandardCharsets.UTF_8).length <= 72;
        String candidato = claveAdmisible ? clave : "clave-inexistente";
        String claveCuenta = encontrado.map(u -> u.username().trim().toLowerCase(Locale.ROOT)).orElse(id);
        boolean bloqueado = intentos.estaBloqueado(claveCuenta, encontrado.isPresent());
        if (bloqueado && encontrado.isPresent()) {
            throw new ReglaNegocioException(MENSAJE_BLOQUEO);
        }

        String hash = encontrado.map(Usuario::passwordHash).orElse(hashFicticio);
        boolean coincide = codificador.matches(candidato, hash);
        if (bloqueado) {
            throw new ReglaNegocioException(MENSAJE_BLOQUEO);
        }
        if (!coincide || !claveAdmisible || encontrado.isEmpty()) {
            intentos.registrarFallo(claveCuenta, encontrado.isPresent());
            throw new ReglaNegocioException(MENSAJE_GENERICO);
        }

        intentos.limpiar(claveCuenta);
        Usuario u = encontrado.get();
        return new UsuarioSesion(u.id(), u.idEmpleado(), u.nombreEmpleado(), u.username(), u.rol(), u.versionSesion());
    }
}
