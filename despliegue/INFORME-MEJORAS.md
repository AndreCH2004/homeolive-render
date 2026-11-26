# Informe de mejoras — Homeolive v2

Rama `mejoras/homeolive-v2`, noviembre de 2026. Todo el trabajo está en commits
locales: no se hizo push, no se desplegó y no se tocó la base de Render.

## Resumen por requisito

| # | Requisito | Resultado |
|---|---|---|
| 1 | Eliminar reCAPTCHA | Retirado del frontend, backend, configuración, README y pruebas. Se conservan CSRF, BCrypt, bloqueo tras 5 fallos en 15 min, renovación de sesión y límites de OTP. |
| 2 | Tiempos de login y carga | Sin la llamada síncrona a Google (hasta 5 s). Login de 958 a 226 ms (p50) con BCrypt de coste 10 y recifrado transparente. Compresión gzip, caché de 1 año para CSS/JS versionados, consultas agregadas, paginación y `JOIN LATERAL`. Ver mediciones. |
| 3 | Estructura PostgreSQL | Índices en las FK que faltaban, índice único de username normalizado, columnas `activo`, auditoría, maestro de productos, inventario, versión optimista y secuencias. Un único `schema.sql` para instalaciones limpias. H2 eliminado. |
| 4 | Admin en los 5 roles | `Rol.ADMINISTRADOR` incluye Registro de pedidos y Pedidos pendientes; menú agrupado por función. Su rol en la base no cambia y sus acciones quedan con su identidad. |
| 5 | CRUD del administrador | Clientes, pedidos, categorías y presentaciones (existentes) + empleados/usuarios, productos, combinaciones, stock e insumos (nuevos). |
| 6 | Empleados y usuarios solo por el admin | `/admin-empleados`: alta, edición, rol y activación lógica. Revoca sesiones y códigos al desactivar o cambiar credenciales. Impide autodesactivarse y quedarse sin administrador activo. |
| 7 | Catálogo e inventario | Productos por categoría, combinaciones producto-presentación, stock informativo con movimientos y reversión, insumos. No se añadieron productos, precios ni stock. |
| 8 | Flujo de compra | Se conserva: vendedor → químico → gestor (motorizado o courier con «por confirmar») → entregado; Finanzas consulta. Se agregó control de concurrencia para que ningún rol pise el cambio de otro. |
| 9 | Diseño visual | Sin cambios de colores, fuentes, logo ni frameworks. Solo orden, alineación y fragmentos comunes. Los estilos en línea pasaron a clases con los mismos colores. |
| 10 | Errores y vulnerabilidades | Ver «Hallazgos corregidos». |
| 11 | Pruebas | 223 pruebas automáticas sobre PostgreSQL embebido, más pruebas HTTP de seguridad, funcionales y de rendimiento sobre PostgreSQL local. |

## Migraciones (no destructivas e idempotentes)

Para bases existentes, en este orden: `05-cuenta.psql`, `06-empleados-usuarios.psql`,
`07-catalogo-inventario.psql`, `08-secuencias-pedido.psql`. Todas se aplicaron dos
veces sobre la base aislada `homeolive_mejoras_test` (clon de `homeolive_lab`) sin
errores. Las 10 cuentas existentes (IDs, usuarios, correos, roles, hashes de
contraseña, empleados y DNI) quedaron idénticas a las de la base original. Las
bases `homeolive_*_lab` no se modificaron. Respaldo previo:
`C:\Users\jeanc\homeolive-respaldos\homeolive_lab_2026-11-25.dump`.

## Hallazgos corregidos

| Severidad | Hallazgo |
|---|---|
| Alta | Una ruta autenticada sin vista asignada pasaba el interceptor. Ahora se deniega por defecto y una prueba recorre todas las rutas. |
| Alta | La edición del admin podía pisar un cambio de estado hecho a la vez por químico o gestor. Ahora usa versión optimista. |
| Alta | Lecturas `getObject(..., Long.class)` sobre columnas `INT` fallaban en PostgreSQL (H2 las ocultaba): habrían roto empleados, catálogo y registro de pedidos. |
| Media | Oráculo de enumeración de cuentas en el control de intentos (mensaje y tiempo distintos para cuentas reales). |
| Media | Memoria sin límite en el control de intentos de login. |
| Media | Códigos de pedido con dos `MAX` por inserción y riesgo de colisión: ahora secuencias. |
| Media | Las colas de pendientes cargaban todos los pedidos (7,6 s con 1 000): ahora paginadas. |
| Baja | Sin cabeceras de seguridad: se añadieron CSP, `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy` y HSTS en `prod`. |

## Pruebas automáticas

`mvn test`: **223 pruebas, 0 fallos, 0 errores**, todas sobre PostgreSQL embebido.
Incluyen matriz de acceso GET/POST de los 5 roles, CSRF, sesiones revocadas,
último administrador, stock e inventario, flujo completo de pedidos, concurrencia,
secuencias, cabeceras de seguridad y migraciones aplicadas dos veces.

## Pruebas HTTP sobre PostgreSQL local

Base aislada `homeolive_perf_test` creada con el esquema limpio y datos ficticios
de rendimiento (3 000 pedidos, 6 000 líneas, 500 clientes, 1 cuenta de prueba con
BCrypt de coste 12).

**Seguridad:** cabeceras presentes en todas las respuestas; sin sesión, toda
ruta protegida redirige a `/login`; POST sin token CSRF rechazado; el sexto login
fallido queda bloqueado con el mismo comportamiento para cuentas inexistentes;
el HTML no contiene reCAPTCHA; los errores no muestran trazas; CSS/JS con
`Cache-Control: max-age=31536000, public`.

**Funcional:** como administrador, las 16 pantallas (incluidas las 5 interfaces de
rol, empleados, productos, paginación y exportación) devuelven 200 sin errores en
el registro.

**Rendimiento** (30 peticiones por ruta, `rendimiento.ps1`):

| Ruta | p50 (ms) | p95 (ms) | gzip |
|---|---|---|---|
| GET /login | 18 | 34 | sí |
| POST /login (coste 12, antes) | 958 | 1 071 | — |
| POST /login (coste 10, después del recifrado) | **226** | **248** | — |
| GET /inicio | 68 | 109 | sí |
| GET /admin-pedidos | 104 | 297 | sí |
| GET /resumen-pedidos | 40 | 64 | sí |
| GET /registro-pedidos | 23 | 57 | sí |
| GET /catalogo | 8 | 16 | sí |
| GET /pedidos-pendientes (1 000 en cola) | 334 (antes 7 622) | — | sí |
| GET /envios-pendientes (1 000 en cola) | 192 (antes 2 656) | — | sí |

El tiempo de `POST /login` era casi todo BCrypt de coste 12, el coste con el que se
crearon las cuentas: 307 ms en PostgreSQL y unos 900 ms en la implementación Java.
Con autorización del propietario, la aplicación usa ahora coste 10 (el mínimo
recomendado por OWASP para BCrypt) y recifra cada contraseña de forma
transparente en su siguiente inicio de sesión correcto:

- Solo ocurre tras verificar la contraseña. El `UPDATE` exige que el hash no haya
  cambiado, para no pisar un cambio de contraseña simultáneo.
- No cierra sesiones, porque la contraseña es la misma. Si falla, el login continúa
  y se registra en el log.
- El primer login de cada cuenta tarda más (1,8 s medido) y los siguientes bajan a
  unos 230 ms. Además, iguala el tiempo de las cuentas reales con el del hash
  ficticio de los identificadores inexistentes.
- `03-crear-cuenta.psql` crea las cuentas nuevas con coste 10.
- Las 10 cuentas de las bases locales conservan su hash hasta que inicien sesión;
  después de su primer login, el hash guardado cambia (la contraseña no).

## Pendiente de decisión

- Push de la rama y despliegue (aplicar 05–08 en Render antes de arrancar esta versión).
- Revisión visual en navegador de las vistas reorganizadas.
