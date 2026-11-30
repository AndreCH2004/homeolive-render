# Homeolive — PostgreSQL y Tomcat

Sistema web interno de gestión de pedidos y envíos. Requiere Java 17, Maven y PostgreSQL para el despliegue. El Word «Guía SQL PostgreSQL y Tomcat - Homeolive» describe los pasos y contiene los comandos para Windows.

## Instalar la base

Desde la raíz del proyecto, ejecuta estos comandos con el usuario que será propietario del esquema.

```powershell
psql -X -h 127.0.0.1 -U postgres -d postgres -f despliegue/sql/01-crear-base.psql
psql -X -h 127.0.0.1 -U postgres -d homeolive -f despliegue/sql/02-esquema.sql
```

El paso 01 crea la base y el rol de aplicación. El paso 02 aplica el esquema de
`src/main/resources/schema.sql` y concede permisos a `homeolive_app`.
Aprovisiona las cuentas autorizadas con el script 03 siguiendo la guía Word y
comprueba la instalación con el script 04. Configura el catálogo desde Administración.

### Actualizar una base existente

Ejecuta las migraciones pendientes en este orden con el propietario del esquema antes de arrancar la aplicación.

```powershell
psql -X -h 127.0.0.1 -U postgres -d homeolive -f despliegue/sql/05-cuenta.psql
psql -X -h 127.0.0.1 -U postgres -d homeolive -f despliegue/sql/06-empleados-usuarios.psql
psql -X -h 127.0.0.1 -U postgres -d homeolive -f despliegue/sql/07-catalogo-inventario.psql
psql -X -h 127.0.0.1 -U postgres -d homeolive -f despliegue/sql/08-secuencias-pedido.psql
psql -X -h 127.0.0.1 -U postgres -d homeolive -f despliegue/sql/09-precio-por-combinacion.psql
psql -X -h 127.0.0.1 -U postgres -d homeolive -f despliegue/sql/10-corrige-unidad-capsulas.psql
```

La instalación limpia ya incluye esos cambios. Las cuentas y los empleados
existentes empiezan activos. El administrador los gestiona desde Administración → Administrar empleados.

### Catálogo de Facebook y pedidos de ejemplo

Después de la carga inicial del catálogo (`carga-catalogo-inicial.psql`), ejecuta:

```powershell
psql -X -h 127.0.0.1 -U homeolive_app -d homeolive -f despliegue/sql/11-catalogo-facebook.psql
psql -X -h 127.0.0.1 -U homeolive_app -d homeolive -f despliegue/sql/12-pedidos-ejemplo.psql
```

- `11` carga las fórmulas publicadas en Facebook en sus 4 categorías: Flores de Bach a S/ 70 (60 ml) y S/ 130 (120 ml) y Omega 3 a S/ 160. Homeopático y Spirulina quedan sin productos.
- `12` agrega 20 pedidos de ejemplo con clientes ficticios (DNI 7999xxxx): entregados, por confirmar, listos para envío y en preparación.
- Los dos son idempotentes: si se ejecutan otra vez, no duplican nada.

### En Render

Usa la **External Database URL** de `homeolive-db` (Render → homeolive-db → Connect). No la guardes en el repositorio.

```powershell
$env:RENDER_DB = "<External Database URL>"
psql $env:RENDER_DB -X -f despliegue/sql/11-catalogo-facebook.psql
psql $env:RENDER_DB -X -f despliegue/sql/12-pedidos-ejemplo.psql
```

## Empaquetar y arrancar

- `mvn clean package` genera el JAR con Tomcat embebido.
- Define `HOMEOLIVE_DB_PASSWORD` con la contraseña del rol de aplicación. Si usas otros valores, define también `HOMEOLIVE_DB_URL` y `HOMEOLIVE_DB_USER`. Los valores predeterminados son `jdbc:postgresql://127.0.0.1:5432/homeolive` y `homeolive_app`.
- Ejecuta `java -jar target/homeolive-web-0.0.1-SNAPSHOT.jar` y abre http://127.0.0.1:5555/login. El perfil `postgres` sigue disponible para los comandos existentes. La conexión usa la misma configuración con el perfil predeterminado.
- Para el VPS, define `SPRING_PROFILES_ACTIVE=prod` y usa un proxy HTTPS hacia el puerto interno 5555.
- `mvn -Ptomcat-externo clean package` genera el WAR para desplegar como `ROOT.war` en Tomcat 10.1.

## Pruebas

Ejecuta `mvn test`. Las pruebas de integración arrancan una instancia local
de PostgreSQL embebido, aplican el esquema de instalación limpia y restauran
sus propios datos ficticios entre pruebas. El primer arranque del servidor de
pruebas usa los binarios del repositorio Maven local y no los descarga si ya
están allí.

Para medir tiempos de respuesta, arranca la aplicación contra una base local
aislada (nunca contra producción), define la contraseña de una cuenta de prueba
en `HOMEOLIVE_PRUEBAS_CLAVE` y ejecuta:

```powershell
.\despliegue\pruebas\rendimiento.ps1 -BASE_URL http://127.0.0.1:5555 -Usuario <cuenta_de_prueba> -N 30
```

El script inicia sesión con el token CSRF y muestra mínimo, p50, p95 y máximo
por ruta, además del tamaño de respuesta y el uso de gzip. Los resultados de la
última medición están en `despliegue/INFORME-MEJORAS.md`.

## Despliegue en Render

1. Crea el servicio PostgreSQL y ejecuta con el propietario de la base `psql -X -f despliegue/sql/02-esquema-render.psql` apuntando a esa base. Aprovisiona una cuenta de aplicación con el script 03.
2. Crea un servicio web Docker y configura `/actuator/health` como ruta de comprobación de salud (responde `{"status":"UP"}` si la aplicación y la base de datos están disponibles).
3. Configura `HOMEOLIVE_DB_URL` como `jdbc:postgresql://HOST_INTERNO:5432/NOMBRE_BASE?sslmode=require` y define `HOMEOLIVE_DB_USER` y `HOMEOLIVE_DB_PASSWORD` con las credenciales de PostgreSQL. El Dockerfile activa `prod,render` y toma el puerto de `PORT`.

## Monitoreo y mantenimiento

- **Salud**: `GET /actuator/health` (público, sin detalles). Úsalo en Render (Health Check Path) y en UptimeRobot.
- **Logs**: en Render, pestaña *Logs* (salida estándar). En local se escribe además `logs/homeolive.log` con rotación diaria/10 MB, 30 días y tope de 500 MB (`logback-spring.xml`).
- **Librerías**: Dependabot (`.github/dependabot.yml`) abre cada lunes un PR por cada actualización de Maven.

## Verificación de correo y recuperación de contraseña

La migración de cuenta aborta si encuentra
correos o usuarios duplicados tras normalizar, o si el usuario de una cuenta coincide
con el correo de otra. El error muestra los IDs para que se pueda revisar cada cuenta.
Al aprovisionar cuentas manualmente, comprueba también las colisiones entre correos
y nombres de usuario.

Los perfiles `prod` y `postgres` requieren `BREVO_API_KEY`, `EMAIL_FROM` (remitente
validado en Brevo) y `OTP_HMAC_SECRET` (secreto estable de al menos 32 bytes).
`EMAIL_FROM_NAME` es opcional. Guarda las claves fuera del repositorio.
Con el perfil predeterminado, el envío queda deshabilitado si faltan las credenciales de Brevo.

Cada cuenta existente comienza con su correo sin verificar y puede seguir iniciando
sesión. Desde Mi cuenta se puede verificar el correo y cambiar las credenciales.
La recuperación de contraseña requiere un correo previamente verificado.

`despliegue/sql/05-cuenta-revertir.psql` es una reversión manual para usar después
de retirar esta versión de la aplicación. Elimina los objetos agregados y su
historial de verificación. Los correos y las contraseñas actuales se conservan.
