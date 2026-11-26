package com.homeolive.modelo;

import com.homeolive.acceso.Rol;
import com.homeolive.acceso.UsuarioSesion;
import com.homeolive.dao.UsuarioDao;
import com.homeolive.modelo.AutenticacionModelo;
import com.homeolive.modelo.ControlIntentos;
import com.homeolive.modelo.Usuario;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AutenticacionModeloTest {

    /** Reloj que se puede adelantar para probar el vencimiento del bloqueo. */
    private static final class RelojMutable extends Clock {
        private Instant ahora = Instant.parse("2026-10-22T15:00:00Z");

        void avanzar(Duration d) {
            ahora = ahora.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return ahora;
        }
    }

    @Mock private UsuarioDao usuarios;

    private final PasswordEncoder codificador = new BCryptPasswordEncoder();
    private RelojMutable reloj;
    private AutenticacionModelo modelo;
    private String hash;

    @BeforeEach
    void preparar() {
        reloj = new RelojMutable();
        hash = codificador.encode("Clave-Segura-1");
        modelo = new AutenticacionModelo(usuarios, codificador, new ControlIntentos(reloj));
        when(usuarios.buscarPorUsernameOCorreo("gestor")).thenReturn(Optional.of(
                new Usuario(4L, "gestor", "gestor@curenci.pe", hash, Rol.GESTOR_ENVIOS, 4L, "Jorge Palacios Nuñez")));
        when(usuarios.buscarPorUsernameOCorreo("gestor@curenci.pe")).thenReturn(Optional.of(
                new Usuario(4L, "gestor", "gestor@curenci.pe", hash, Rol.GESTOR_ENVIOS, 4L, "Jorge Palacios Nuñez")));
        when(usuarios.buscarPorUsernameOCorreo("nadie")).thenReturn(Optional.empty());
    }

    private Usuario cuentaConHash(String hashGuardado) {
        Usuario cuenta = new Usuario(9L, "legado", "legado@curenci.pe", hashGuardado, Rol.VENDEDOR, 9L, "Cuenta Legado");
        when(usuarios.buscarPorUsernameOCorreo("legado")).thenReturn(Optional.of(cuenta));
        return cuenta;
    }

    @Test
    void unHashDeCosteDistintoSeRecifraConCoste10TrasUnLoginCorrecto() {
        String coste12 = new BCryptPasswordEncoder(12).encode("Clave-Legada-1");
        cuentaConHash(coste12);
        when(usuarios.reemplazarHash(eq(9L), eq(coste12), anyString())).thenReturn(true);

        modelo.autenticar("legado", "Clave-Legada-1");

        ArgumentCaptor<String> nuevo = ArgumentCaptor.forClass(String.class);
        verify(usuarios).reemplazarHash(eq(9L), eq(coste12), nuevo.capture());
        assertThat(nuevo.getValue()).startsWith("$2a$10$");
        assertThat(codificador.matches("Clave-Legada-1", nuevo.getValue())).isTrue();
    }

    @Test
    void noSeRecifraConClaveIncorrectaNiSiYaTieneElCosteConfigurado() {
        cuentaConHash(new BCryptPasswordEncoder(12).encode("Clave-Legada-1"));
        assertThatThrownBy(() -> modelo.autenticar("legado", "otra-clave"))
                .hasMessage(AutenticacionModelo.MENSAJE_GENERICO);

        modelo.autenticar("gestor", "Clave-Segura-1");

        verify(usuarios, never()).reemplazarHash(anyLong(), anyString(), anyString());
    }

    @Test
    void unFalloAlRecifrarNoImpideIniciarSesion() {
        String coste12 = new BCryptPasswordEncoder(12).encode("Clave-Legada-1");
        cuentaConHash(coste12);
        when(usuarios.reemplazarHash(anyLong(), anyString(), anyString()))
                .thenThrow(new DataAccessResourceFailureException("sin conexión"));

        assertThat(modelo.autenticar("legado", "Clave-Legada-1").username()).isEqualTo("legado");
    }

    @Test
    void detectaElCosteDelHashBcrypt() {
        assertThat(AutenticacionModelo.requiereRecifrado("$2a$12$abcdefghijklmnopqrstuv")).isTrue();
        assertThat(AutenticacionModelo.requiereRecifrado("$2b$12$abcdefghijklmnopqrstuv")).isTrue();
        assertThat(AutenticacionModelo.requiereRecifrado("$2a$10$abcdefghijklmnopqrstuv")).isFalse();
        assertThat(AutenticacionModelo.requiereRecifrado("no-es-bcrypt")).isFalse();
        assertThat(AutenticacionModelo.requiereRecifrado(null)).isFalse();
    }

    @Test
    void laContrasenaSeGuardaConHashYNoEnTextoVisible() {
        assertThat(hash).startsWith("$2").isNotEqualTo("Clave-Segura-1");
    }

    @Test
    void conCredencialesCorrectasDevuelveLosDatosDeSesionSinElHash() {
        UsuarioSesion sesion = modelo.autenticar("gestor", "Clave-Segura-1");
        assertThat(sesion.rol()).isEqualTo(Rol.GESTOR_ENVIOS);
        assertThat(sesion.idEmpleado()).isEqualTo(4L);
        assertThat(sesion.nombre()).isEqualTo("Jorge Palacios Nuñez");
        assertThat(sesion.toString()).doesNotContain(hash);
    }

    @Test
    void tambienSePuedeEntrarConElCorreoYSinImportarMayusculas() {
        assertThat(modelo.autenticar("  GESTOR@curenci.PE ", "Clave-Segura-1").username()).isEqualTo("gestor");
    }

    @Test
    void elMensajeEsElMismoSiFallaElUsuarioOLaClave() {
        assertThatThrownBy(() -> modelo.autenticar("gestor", "otra"))
                .hasMessage(AutenticacionModelo.MENSAJE_GENERICO);
        assertThatThrownBy(() -> modelo.autenticar("nadie", "Clave-Segura-1"))
                .hasMessage(AutenticacionModelo.MENSAJE_GENERICO);
        assertThatThrownBy(() -> modelo.autenticar("", "x")).hasMessage(AutenticacionModelo.MENSAJE_GENERICO);
        assertThatThrownBy(() -> modelo.autenticar("gestor", "")).hasMessage(AutenticacionModelo.MENSAJE_GENERICO);
    }

    @Test
    void laCuentaInactivaFallaConElMensajeGenericoYUnaComparacionBcrypt() {
        var bcrypt = spy(new BCryptPasswordEncoder());
        var autenticacion = new AutenticacionModelo(usuarios, bcrypt, new ControlIntentos(reloj));
        when(usuarios.buscarPorUsernameOCorreo("inactivo")).thenReturn(Optional.of(
                new Usuario(9L, "inactivo", "inactivo@example.test", hash, Rol.VENDEDOR, 9L, "Juan Pérez", 0, false)));

        assertThatThrownBy(() -> autenticacion.autenticar("inactivo", "Clave-Segura-1"))
                .hasMessage(AutenticacionModelo.MENSAJE_GENERICO);
        verify(bcrypt).matches(org.mockito.ArgumentMatchers.eq("Clave-Segura-1"),
                org.mockito.ArgumentMatchers.startsWith("$2"));
    }

    @Test
    void comparaUnaVezAntesDeRechazarIdentificadoresBloqueadosOVacios() {
        var bcrypt = spy(new BCryptPasswordEncoder());
        var intentos = new ControlIntentos(reloj);
        var autenticacion = new AutenticacionModelo(usuarios, bcrypt, intentos);
        for (int i = 0; i < ControlIntentos.MAXIMO; i++) {
            intentos.registrarFallo("gestor", true);
            intentos.registrarFallo("nadie", false);
        }
        assertThatThrownBy(() -> autenticacion.autenticar("gestor", "real"))
                .hasMessage(AutenticacionModelo.MENSAJE_BLOQUEO);
        assertThatThrownBy(() -> autenticacion.autenticar("nadie", "desconocida"))
                .hasMessage(AutenticacionModelo.MENSAJE_BLOQUEO);
        assertThatThrownBy(() -> autenticacion.autenticar(null, null))
                .hasMessage(AutenticacionModelo.MENSAJE_GENERICO);
        verify(bcrypt).matches("real", hash);
        verify(bcrypt).matches(org.mockito.ArgumentMatchers.eq("desconocida"), org.mockito.ArgumentMatchers.anyString());
        verify(bcrypt).matches(org.mockito.ArgumentMatchers.eq("clave-inexistente"), org.mockito.ArgumentMatchers.anyString());
        verify(bcrypt, org.mockito.Mockito.times(3)).matches(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void tras5IntentosFallidosSeBloqueaAunqueLaClaveSeaCorrecta() {
        for (int i = 0; i < ControlIntentos.MAXIMO; i++) {
            assertThatThrownBy(() -> modelo.autenticar("gestor", "mala")).hasMessage(AutenticacionModelo.MENSAJE_GENERICO);
        }
        assertThatThrownBy(() -> modelo.autenticar("gestor", "Clave-Segura-1"))
                .hasMessage(AutenticacionModelo.MENSAJE_BLOQUEO);
    }

    @Test
    void elBloqueoVenceDespuesDeLaVentana() {
        for (int i = 0; i < ControlIntentos.MAXIMO; i++) {
            assertThatThrownBy(() -> modelo.autenticar("gestor", "mala"));
        }
        reloj.avanzar(Duration.ofMinutes(16));
        assertThat(modelo.autenticar("gestor", "Clave-Segura-1").rol()).isEqualTo(Rol.GESTOR_ENVIOS);
    }

    @Test
    void unIngresoCorrectoReiniciaElContadorDeFallos() {
        for (int i = 0; i < ControlIntentos.MAXIMO - 1; i++) {
            assertThatThrownBy(() -> modelo.autenticar("gestor", "mala"));
        }
        modelo.autenticar("gestor", "Clave-Segura-1");
        assertThatThrownBy(() -> modelo.autenticar("gestor", "mala")).hasMessage(AutenticacionModelo.MENSAJE_GENERICO);
        modelo.autenticar("gestor", "Clave-Segura-1");
    }
}
