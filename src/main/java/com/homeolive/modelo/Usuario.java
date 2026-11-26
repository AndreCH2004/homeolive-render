package com.homeolive.modelo;

import com.homeolive.acceso.Rol;

/** Cuenta de acceso (USUARIO) unida al empleado que la usa. Guarda el hash BCrypt, nunca la clave. */
public record Usuario(long id, String username, String correo, String passwordHash, Rol rol,
                      long idEmpleado, String nombreEmpleado, long versionSesion, boolean activo) {
    public Usuario(long id, String username, String correo, String passwordHash, Rol rol,
                   long idEmpleado, String nombreEmpleado, long versionSesion) {
        this(id, username, correo, passwordHash, rol, idEmpleado, nombreEmpleado, versionSesion, true);
    }

    public Usuario(long id, String username, String correo, String passwordHash, Rol rol,
                   long idEmpleado, String nombreEmpleado) {
        this(id, username, correo, passwordHash, rol, idEmpleado, nombreEmpleado, 0);
    }
}
