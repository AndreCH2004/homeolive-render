package com.homeolive.modelo;

import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.config.AplicacionConfig;
import com.homeolive.dao.UsuarioDao;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Autenticación por usuario (o correo) y contraseña. Las contraseñas se comparan contra su hash BCrypt;
 * el mensaje de error es el mismo si falla el usuario o la clave, para no revelar qué cuentas existen.
 */
@Component
public class AutenticacionModelo {

    static final String MENSAJE_GENERICO = "Usuario o contraseña incorrectos.";
    static final String MENSAJE_BLOQUEO = "Demasiados intentos fallidos. Espera unos minutos e inténtalo de nuevo.";
    private static final Pattern COSTE = Pattern.compile("^\\$2[aby]?\\$(\\d{2})\\$");
    private static final Logger log = LoggerFactory.getLogger(AutenticacionModelo.class);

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
        boolean incompleto = id.isEmpty() || clave == null || clave.isEmpty();
        Optional<Usuario> encontrado = incompleto ? Optional.empty()
                : usuarios.buscarPorUsernameOCorreo(id).filter(Usuario::activo);
        boolean claveAdmisible = !incompleto && clave.getBytes(StandardCharsets.UTF_8).length <= 72;
        String candidato = claveAdmisible ? clave : "clave-inexistente";
        String hash = encontrado.map(Usuario::passwordHash).orElse(hashFicticio);
        boolean coincide = codificador.matches(candidato, hash);
        if (incompleto) {
            throw new ReglaNegocioException(MENSAJE_GENERICO);
        }
        String claveCuenta = encontrado.map(u -> u.username().trim().toLowerCase(Locale.ROOT)).orElse(id);
        if (intentos.estaBloqueado(claveCuenta, encontrado.isPresent())) {
            throw new ReglaNegocioException(MENSAJE_BLOQUEO);
        }
        if (!coincide || !claveAdmisible || encontrado.isEmpty()) {
            intentos.registrarFallo(claveCuenta, encontrado.isPresent());
            throw new ReglaNegocioException(MENSAJE_GENERICO);
        }

        intentos.limpiar(claveCuenta);
        Usuario u = encontrado.get();
        recifrarSiCorresponde(u, clave);
        return new UsuarioSesion(u.id(), u.idEmpleado(), u.nombreEmpleado(), u.username(), u.rol(), u.versionSesion());
    }

    /**
     * Las cuentas creadas con otro coste de BCrypt (por ejemplo, 12 desde 03-crear-cuenta.psql) se vuelven a
     * cifrar con {@link AplicacionConfig#COSTE_BCRYPT} usando la clave recién verificada. Es la misma contraseña,
     * así que no se cierran sesiones. Un fallo aquí no impide el inicio de sesión.
     */
    private void recifrarSiCorresponde(Usuario u, String clave) {
        if (!requiereRecifrado(u.passwordHash())) {
            return;
        }
        try {
            if (usuarios.reemplazarHash(u.id(), u.passwordHash(), codificador.encode(clave))) {
                log.info("Contraseña de la cuenta {} recifrada con coste BCrypt {}", u.id(), AplicacionConfig.COSTE_BCRYPT);
            }
        } catch (DataAccessException e) {
            log.warn("No se pudo recifrar la contraseña de la cuenta {}: {}", u.id(), e.getMessage());
        }
    }

    /** {@code true} si el hash es BCrypt con un coste distinto del configurado. */
    static boolean requiereRecifrado(String hash) {
        Matcher m = COSTE.matcher(hash == null ? "" : hash);
        return m.find() && Integer.parseInt(m.group(1)) != AplicacionConfig.COSTE_BCRYPT;
    }
}
