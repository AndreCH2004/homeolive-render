package com.homeolive.modelo;

import static com.homeolive.dao.jdbc.ValoresJdbc.longNullable;

import com.homeolive.acceso.Rol;
import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.cuenta.CuentaServicio;
import com.homeolive.cuenta.CuentasJdbc;
import com.homeolive.dao.UsuarioDao;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EmpleadoModelo {

    private static final String SELECT_EMPLEADOS = """
            SELECT e.id_empleado, e.nombre_empleado, e.dni_empleado, e.telefono_empleado, e.cargo,
                   e.activo AS empleado_activo, u.id_usuario, u.username, u.correo_user, u.rol_sistema,
                   u.activo AS usuario_activo
            FROM empleado e LEFT JOIN usuario u ON u.id_empleado = e.id_empleado
            """;
    private static final String ADMINISTRADORES_ACTIVOS = """
            FROM usuario u JOIN empleado e USING (id_empleado)
            WHERE u.rol_sistema = 'administrador' AND u.activo AND e.activo
            """;

    public static final List<String> CARGOS = List.of("administracion", "vendedor",
            "quimico_farmaceutico", "gestor_envios", "agente_finanzas");

    public record Ficha(long id, String nombre, String dni, String telefono, String cargo,
                        boolean empleadoActivo, Long idUsuario, String username, String correo,
                        Rol rol, boolean usuarioActivo) {
        public boolean activo() {
            return empleadoActivo && (idUsuario == null || usuarioActivo);
        }
    }

    public record Datos(String nombre, String dni, String telefono, String cargo,
                        String username, String correo, String rol) {
        public Datos {
            nombre = Objects.toString(nombre, "");
            dni = Objects.toString(dni, "");
            telefono = Objects.toString(telefono, "");
            cargo = Objects.toString(cargo, "");
            username = Objects.toString(username, "");
            correo = Objects.toString(correo, "");
            rol = Objects.toString(rol, "");
        }
    }

    private final JdbcTemplate jdbc;
    private final UsuarioDao usuarios;
    private final PasswordEncoder claves;
    private final Clock reloj;

    public EmpleadoModelo(JdbcTemplate jdbc, UsuarioDao usuarios, PasswordEncoder claves, Clock reloj) {
        this.jdbc = jdbc;
        this.usuarios = usuarios;
        this.claves = claves;
        this.reloj = reloj;
    }

    /**
     * Rol de acceso que corresponde a un cargo. El rol ya no se elige en el formulario: se asigna al crear
     * la cuenta según el cargo y después no se puede cambiar desde Administración.
     */
    public static String rolDeCargo(String cargo) {
        String clave = "administracion".equals(cargo) ? Rol.ADMINISTRADOR.claveBd() : Objects.toString(cargo, "");
        return Rol.deClaveBd(clave).map(Rol::claveBd).orElse("");
    }

    private static Datos conRol(Datos datos, String rol) {
        return new Datos(datos.nombre(), datos.dni(), datos.telefono(), datos.cargo(), datos.username(),
                datos.correo(), rol);
    }

    public List<Ficha> listar() {
        return consultar(SELECT_EMPLEADOS + " ORDER BY e.nombre_empleado, e.id_empleado");
    }

    @Transactional
    public void crear(UsuarioSesion actor, Datos entrada, String clave) {
        Datos datos = validar(conRol(entrada, rolDeCargo(entrada.cargo())), true, true);
        if (clave.codePointCount(0, clave.length()) < 12 || clave.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ReglaNegocioException("Usa una contraseña de al menos 12 caracteres y hasta 72 bytes.");
        }
        String hash = claves.encode(clave);
        autorizarEscritura(actor);
        comprobarIdentificadores(datos, 0);
        try {
            var generada = new GeneratedKeyHolder();
            jdbc.update(conexion -> {
                var sentencia = conexion.prepareStatement("""
                        INSERT INTO empleado (nombre_empleado, dni_empleado, telefono_empleado, cargo)
                        VALUES (?, ?, ?, ?)
                        """, new String[]{"id_empleado"});
                sentencia.setString(1, datos.nombre());
                sentencia.setString(2, datos.dni());
                sentencia.setString(3, datos.telefono());
                sentencia.setString(4, datos.cargo());
                return sentencia;
            }, generada);
            long id = Objects.requireNonNull(generada.getKey()).longValue();
            usuarios.insertar(datos.username(), datos.correo(), hash, Rol.deClaveBd(datos.rol()).orElseThrow(), id);
            auditar(actor, id, "CREAR");
        } catch (DuplicateKeyException e) {
            throw duplicado();
        }
    }

    @Transactional
    public void editar(UsuarioSesion actor, long id, Datos entrada) {
        autorizarEscritura(actor);
        Ficha ficha = bloquearFicha(id);
        String rolActual = ficha.rol() == null ? "" : ficha.rol().claveBd();
        Datos datos = validar(conRol(entrada, rolActual), ficha.idUsuario() != null, false);
        try {
            if (ficha.idUsuario() != null) {
                actualizarCuenta(actor, ficha, datos);
            }
            jdbc.update("""
                    UPDATE empleado SET nombre_empleado = ?, dni_empleado = ?, telefono_empleado = ?, cargo = ?
                    WHERE id_empleado = ?
                    """, datos.nombre(), datos.dni(), datos.telefono(), datos.cargo(), id);
            auditar(actor, id, "EDITAR");
        } catch (DuplicateKeyException e) {
            throw duplicado();
        }
    }

    @Transactional
    public void cambiarEstado(UsuarioSesion actor, long id, boolean activo) {
        autorizarEscritura(actor);
        Ficha ficha = bloquearFicha(id);
        if (ficha.empleadoActivo() == activo && (ficha.idUsuario() == null || ficha.usuarioActivo() == activo)) {
            return;
        }
        if (!activo) {
            protegerAdministrador(actor, ficha, "No puedes desactivar tu propia cuenta.");
        }
        jdbc.update("UPDATE empleado SET activo = ? WHERE id_empleado = ?", activo, id);
        if (ficha.idUsuario() != null) {
            jdbc.update("UPDATE usuario SET activo = ?, version_sesion = version_sesion + ? WHERE id_usuario = ?",
                    activo, activo ? 0 : 1, ficha.idUsuario());
            if (!activo) {
                revocar(ficha.idUsuario());
            }
        }
        auditar(actor, id, activo ? "ACTIVAR" : "DESACTIVAR");
    }

    private void actualizarCuenta(UsuarioSesion actor, Ficha ficha, Datos datos) {
        boolean cambiaRol = !ficha.rol().claveBd().equals(datos.rol());
        if (cambiaRol) {
            protegerAdministrador(actor, ficha, "No puedes quitar tu propio rol de administrador.");
        }
        comprobarIdentificadores(datos, ficha.idUsuario());
        boolean cambiaCorreo = !CuentaServicio.normalizar(ficha.correo()).equals(datos.correo());
        boolean revocarSesion = cambiaRol || cambiaCorreo || !ficha.username().equals(datos.username());
        jdbc.update("""
                UPDATE usuario SET username = ?, correo_user = ?, rol_sistema = ?,
                    correo_verificado_en = CASE WHEN ? THEN NULL ELSE correo_verificado_en END,
                    version_sesion = version_sesion + ?
                WHERE id_usuario = ?
                """, datos.username(), datos.correo(), datos.rol(), cambiaCorreo,
                revocarSesion ? 1 : 0, ficha.idUsuario());
        if (revocarSesion) {
            revocar(ficha.idUsuario());
        }
    }

    private void autorizarEscritura(UsuarioSesion actor) {
        CuentasJdbc.bloquearAdministradores(jdbc);
        boolean vigente = !jdbc.queryForList("SELECT u.id_usuario " + ADMINISTRADORES_ACTIVOS
                        + " AND u.id_usuario = ? AND u.version_sesion = ?", Long.class,
                actor.idUsuario(), actor.versionSesion()).isEmpty();
        if (!vigente) {
            throw new ReglaNegocioException("Tu sesión de administrador ya no está vigente.");
        }
    }

    private void protegerAdministrador(UsuarioSesion actor, Ficha ficha, String mensajePropio) {
        if (ficha.rol() != Rol.ADMINISTRADOR) {
            return;
        }
        if (ficha.activo() && jdbc.queryForObject("SELECT COUNT(*) " + ADMINISTRADORES_ACTIVOS, Integer.class) == 1) {
            throw new ReglaNegocioException("Debe quedar al menos un administrador activo.");
        }
        if (ficha.idUsuario() == actor.idUsuario()) {
            throw new ReglaNegocioException(mensajePropio);
        }
    }

    private Ficha bloquearFicha(long id) {
        jdbc.queryForList("SELECT id_usuario FROM usuario WHERE id_empleado = ? FOR UPDATE", Long.class, id);
        return consultar(SELECT_EMPLEADOS + " WHERE e.id_empleado = ?", id).stream().findFirst()
                .orElseThrow(() -> new ReglaNegocioException("No se encontró al empleado."));
    }

    private List<Ficha> consultar(String sql, Object... argumentos) {
        return jdbc.query(sql, (rs, fila) -> new Ficha(rs.getLong("id_empleado"),
                rs.getString("nombre_empleado"), rs.getString("dni_empleado"), rs.getString("telefono_empleado"),
                rs.getString("cargo"), rs.getBoolean("empleado_activo"), longNullable(rs, "id_usuario"),
                rs.getString("username"), rs.getString("correo_user"),
                Rol.deClaveBd(rs.getString("rol_sistema")).orElse(null), rs.getBoolean("usuario_activo")), argumentos);
    }

    private Datos validar(Datos entrada, boolean conCuenta, boolean creando) {
        if (entrada.nombre().isBlank()) {
            throw new ReglaNegocioException("El nombre y apellidos del empleado son obligatorios.");
        }
        String nombre = Validaciones.nombrePersona(entrada.nombre());
        String dni = Validaciones.dni(entrada.dni());
        String telefono = !creando && entrada.telefono().isBlank() ? null : Validaciones.telefono(entrada.telefono());
        String cargo = entrada.cargo();
        String username = CuentaServicio.normalizar(entrada.username());
        String correo = CuentaServicio.normalizar(entrada.correo());
        String rol = entrada.rol();
        if (conCuenta) {
            if (Rol.deClaveBd(rol).isEmpty()) {
                throw new ReglaNegocioException(creando ? "Selecciona un cargo válido."
                        : "La cuenta no tiene un rol de acceso válido.");
            }
            if (username.isEmpty() || username.length() > 50 || username.codePoints().anyMatch(Character::isWhitespace)) {
                throw new ReglaNegocioException("Ingresa un usuario de hasta 50 caracteres sin espacios.");
            }
            if (!CuentaServicio.correoValido(correo)) {
                throw new ReglaNegocioException("Ingresa un correo válido.");
            }
        }
        if (!CARGOS.contains(cargo)) {
            throw new ReglaNegocioException("Selecciona un cargo válido.");
        }
        return new Datos(nombre, dni, telefono, cargo, username, correo, rol);
    }

    private void comprobarIdentificadores(Datos datos, long id) {
        if (CuentasJdbc.identificadorOcupado(jdbc, datos.username(), id)
                || CuentasJdbc.identificadorOcupado(jdbc, datos.correo(), id)) {
            throw new ReglaNegocioException("El usuario o correo ya está en uso por otra cuenta.");
        }
    }

    private ReglaNegocioException duplicado() {
        return new ReglaNegocioException("El DNI, teléfono, usuario o correo ya está en uso.");
    }

    private void revocar(long id) {
        CuentasJdbc.revocar(jdbc, id, Timestamp.from(reloj.instant()));
    }

    private void auditar(UsuarioSesion actor, long id, String accion) {
        jdbc.update("INSERT INTO auditoria_empleado (id_empleado, id_actor, accion) VALUES (?, ?, ?)",
                id, actor.idUsuario(), accion);
    }
}
