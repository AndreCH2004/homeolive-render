package com.homeolive.dao.jdbc;

import com.homeolive.acceso.Rol;
import com.homeolive.dao.UsuarioDao;
import com.homeolive.modelo.Usuario;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.util.Locale;
import java.util.Optional;

@Repository
public class UsuarioDaoJdbc implements UsuarioDao {

    private static final Logger log = LoggerFactory.getLogger(UsuarioDaoJdbc.class);
    private final NamedParameterJdbcTemplate jdbc;

    public UsuarioDaoJdbc(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Usuario> buscarPorUsernameOCorreo(String identificador) {
        String clave = identificador == null ? "" : identificador.trim().toLowerCase(Locale.ROOT);
        var encontrados = jdbc.query("""
                SELECT u.id_usuario, u.username, u.correo_user, u.password, u.rol_sistema,
                       u.id_empleado, e.nombre_empleado, u.version_sesion, (u.activo AND e.activo) AS activo
                FROM usuario u
                JOIN empleado e ON e.id_empleado = u.id_empleado
                WHERE LOWER(TRIM(u.username)) = :clave OR LOWER(TRIM(u.correo_user)) = :clave
                """, new MapSqlParameterSource("clave", clave), (rs, n) -> {
            String claveRol = rs.getString("rol_sistema");
            Rol rol = Rol.deClaveBd(claveRol)
                    .orElseThrow(() -> new IllegalStateException("Rol de sistema desconocido: " + claveRol));
            return new Usuario(
                    rs.getLong("id_usuario"),
                    rs.getString("username"),
                    rs.getString("correo_user"),
                    rs.getString("password"),
                    rol,
                    rs.getLong("id_empleado"),
                    rs.getString("nombre_empleado"), rs.getLong("version_sesion"), rs.getBoolean("activo"));
        });
        if (encontrados.size() > 1) {
            log.warn("Identificador ambiguo en cuentas con ids {}", encontrados.stream().map(Usuario::id).toList());
            return Optional.empty();
        }
        return encontrados.stream().findFirst();
    }

    @Override
    public long insertar(String username, String correo, String passwordHash, Rol rol, long idEmpleado) {
        KeyHolder claves = new GeneratedKeyHolder();
        jdbc.update("""
                INSERT INTO usuario (username, password, rol_sistema, correo_user, id_empleado)
                VALUES (:username, :password, :rol, :correo, :empleado)
                """, new MapSqlParameterSource()
                .addValue("username", username.trim().toLowerCase(Locale.ROOT))
                .addValue("password", passwordHash)
                .addValue("rol", rol.claveBd())
                .addValue("correo", correo.trim().toLowerCase(Locale.ROOT))
                .addValue("empleado", idEmpleado), claves);
        return ClavesGeneradas.id(claves, "id_usuario");
    }

    @Override
    public boolean reemplazarHash(long idUsuario, String anterior, String nuevo) {
        return jdbc.update("""
                UPDATE usuario SET password = :nuevo
                WHERE id_usuario = :id AND password = :anterior
                """, new MapSqlParameterSource()
                .addValue("id", idUsuario)
                .addValue("anterior", anterior)
                .addValue("nuevo", nuevo)) > 0;
    }
}
