# Homeolive — PostgreSQL y Tomcat

Sistema web interno de gestión de pedidos y envíos. Requiere Java 17, Maven y PostgreSQL para el despliegue. El Word «Guía SQL PostgreSQL y Tomcat - Homeolive» describe los pasos y contiene los comandos para Windows.

## Instalar la base

Desde la raíz del proyecto, ejecuta:

```powershell
psql -X -h localhost -U postgres -d postgres -f despliegue/sql/01-crear-base.psql
psql -X -h localhost -U postgres -d homeolive -f despliegue/sql/02-esquema.sql
```

Con el script 03, provisiona las cuentas autorizadas siguiendo el Word. Configura el catálogo desde Administración. El script 04 comprueba los permisos de lectura y el estado inicial.

## Empaquetar y arrancar

- `mvn clean package` construye el JAR con Tomcat embebido.
- El perfil `postgres` habilita PostgreSQL para ensayo local con HTTP. Define `HOMEOLIVE_DB_PASSWORD` y, si corresponde, `HOMEOLIVE_DB_URL` y `HOMEOLIVE_DB_USER`.
- Establece `SPRING_PROFILES_ACTIVE=postgres` y ejecuta `java -jar target/homeolive-web-0.0.1-SNAPSHOT.jar`. Abre http://127.0.0.1:5555/login.
- Para el VPS usa `SPRING_PROFILES_ACTIVE=prod` y un proxy HTTPS hacia el puerto interno 5555.
- Como alternativa, `mvn -Ptomcat-externo clean package` genera el WAR. Despliega como `ROOT.war` en una instancia dedicada de Tomcat 10.1.
- Sin perfil activo, el programa conserva el entorno de desarrollo H2 local con datos de demostración. Las pruebas originales utilizan H2.

## Demostración en Render

1. Sube el contenido de esta carpeta a GitHub. Dockerfile y pom.xml deben quedar en la raíz del repositorio. Usa datos ficticios para la demostración.
2. En Render crea un servicio PostgreSQL Free y elige una región. Desde PowerShell, copia el comando PSQL externo de Render y agrega `-X -f despliegue/sql/02-esquema-render.psql`. La base ya existe en Render; el script instala las tablas en esa base.
3. Crea una cuenta de aplicación con rol administrador. Usa el bloque del paso 2 de la guía Word, conservando la lectura de HOMEOLIVE_ACCOUNT_PASSWORD. Sustituye el comando psql del bloque por el comando PSQL externo de Render con `-X -f despliegue/sql/03-crear-cuenta.psql` al final. Repite el paso para las cuentas de demostración que necesites.
4. En Render crea un Web Service Free desde el repositorio. Elige Docker y la misma región de PostgreSQL. Usa `/login` como ruta de comprobación de salud.
5. En Environment configura HOMEOLIVE_DB_URL como `jdbc:postgresql://HOST_INTERNO:5432/NOMBRE_BASE?sslmode=require`, HOMEOLIVE_DB_USER como el usuario de la base y HOMEOLIVE_DB_PASSWORD como su contraseña. Toma estos valores del apartado Internal de Render Postgres. El Dockerfile ya activa los perfiles prod y render. Render inyecta PORT y gestiona HTTPS.
6. Abre el enlace de Render con `/login`, entra con la cuenta de aplicación creada en el paso 3 y carga el catálogo desde Categorías y presentaciones. Registra un pedido ficticio y comprueba que sigue existiendo tras un nuevo despliegue.
7. Antes de exponer, abre el enlace para despertar la instancia. Render Free suspende el servicio tras 15 minutos sin tráfico y la base gratuita vence a los 30 días.

## reCAPTCHA en el login (opcional)

1. En https://www.google.com/recaptcha/admin crea un sitio **reCAPTCHA v2 · «No soy un robot»** y agrega como dominios `localhost` y el de Render (por ejemplo `tuapp.onrender.com`, sin `https://`).
2. En Render, en el Web Service, abre Environment y define `RECAPTCHA_SITE_KEY` (clave del sitio) y `RECAPTCHA_SECRET` (clave secreta). Render reinicia el servicio.
3. Sin esas variables el captcha queda desactivado. Si defines solo una de las dos, la aplicación no arranca, para que no se quede sin captcha por error.

Para probar en local, define las dos variables antes de arrancar (`$env:RECAPTCHA_SITE_KEY="..."` y `$env:RECAPTCHA_SECRET="..."` en PowerShell). Google ofrece claves de prueba que siempre aprueban, pero no sirven para producción.

## Verificación de correo y recuperación de contraseña

Para una base PostgreSQL existente, el propietario del esquema aplica manualmente
`despliegue/sql/05-cuenta.psql` antes de arrancar esta versión. Los dos scripts de
instalación limpia ya incluyen el esquema de cuenta. La migración aborta si encuentra
correos o usuarios duplicados tras normalizar, o si el usuario de una cuenta coincide
con el correo de otra. El error muestra los IDs para que se pueda revisar cada cuenta.
Al aprovisionar cuentas manualmente, comprueba también las colisiones entre correos
y nombres de usuario.

En los perfiles `prod` y `postgres` define `BREVO_API_KEY`, `EMAIL_FROM` (remitente
validado en Brevo) y `OTP_HMAC_SECRET` (secreto estable de al menos 32 bytes).
`EMAIL_FROM_NAME` es opcional. Guarda las claves fuera del repositorio.
En desarrollo sin Brevo, el envío está deshabilitado. PostgreSQL conserva
`spring.sql.init.mode=never`; las pruebas automatizadas usan H2 y simulan Brevo.

Cada cuenta existente comienza con su correo sin verificar y puede seguir iniciando
sesión. Desde Mi cuenta se puede verificar el correo y cambiar las credenciales.
La recuperación de contraseña requiere un correo previamente verificado.

`despliegue/sql/05-cuenta-revertir.psql` es una reversión manual para usar después
de retirar esta versión de la aplicación. Elimina los objetos agregados y su
historial de verificación. Los correos y las contraseñas actuales se conservan.
