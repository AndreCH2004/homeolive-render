package com.homeolive.cuenta;

import java.sql.Timestamp;
import org.springframework.jdbc.core.JdbcTemplate;

public final class CuentasJdbc {

    private CuentasJdbc() {}

    /** Orden común antes de modificar roles o identificadores de acceso. */
    public static void bloquearAdministradores(JdbcTemplate jdbc) {
        jdbc.queryForList("""
                SELECT id_usuario FROM usuario WHERE rol_sistema = 'administrador'
                ORDER BY id_usuario FOR UPDATE
                """, Long.class);
    }

    public static boolean identificadorOcupado(JdbcTemplate jdbc, String identificador, long excluir) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM usuario WHERE id_usuario <> ?
                    AND (lower(trim(correo_user)) = ? OR lower(trim(username)) = ?))
                """, Boolean.class, excluir, identificador, identificador));
    }

    public static void revocar(JdbcTemplate jdbc, long id, Timestamp fecha) {
        jdbc.update("""
                UPDATE otp_desafio SET invalidado_en = ?
                WHERE id_usuario = ? AND invalidado_en IS NULL AND usado_en IS NULL
                """, fecha, id);
        jdbc.update("UPDATE autorizacion_clave SET usado_en = ? WHERE id_usuario = ? AND usado_en IS NULL",
                fecha, id);
    }
}
