package com.homeolive.dao;

import com.homeolive.acceso.Rol;
import com.homeolive.modelo.Usuario;

import java.util.Optional;

/** Acceso a datos de USUARIO (unido a EMPLEADO). */
public interface UsuarioDao {

    /** Busca por nombre de usuario o por correo, sin distinguir mayúsculas. */
    Optional<Usuario> buscarPorUsernameOCorreo(String identificador);

    long insertar(String username, String correo, String passwordHash, Rol rol, long idEmpleado);

    /**
     * Sustituye el hash de la contraseña solo si sigue siendo {@code anterior}, para no pisar un cambio de
     * contraseña simultáneo. No cambia la contraseña ni cierra sesiones.
     *
     * @return {@code true} si se actualizó
     */
    boolean reemplazarHash(long idUsuario, String anterior, String nuevo);
}
