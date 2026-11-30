package com.homeolive.modelo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * Limita los intentos fallidos de inicio de sesión por usuario: tras {@value #MAXIMO} fallos dentro de la
 * ventana de {@code 15 minutos}, el acceso queda bloqueado hasta que venza la ventana (frena la
 * adivinación de contraseñas por fuerza bruta).
 */
@Component
public class ControlIntentos {

    private static final Logger log = LoggerFactory.getLogger(ControlIntentos.class);
    public static final int MAXIMO = 5;
    static final int MAX_IDENTIFICADORES = 4096;
    private static final int LONGITUD_MAX_IDENTIFICADOR = 200;
    private static final Duration VENTANA = Duration.ofMinutes(15);

    private final Clock reloj;
    private final Map<String, Deque<Instant>> cuentas = new HashMap<>();
    private final Map<String, Deque<Instant>> desconocidos = new HashMap<>();

    public ControlIntentos(Clock reloj) {
        this.reloj = reloj;
    }

    public boolean estaBloqueado(String usuario) {
        return estaBloqueado(usuario, true);
    }

    synchronized boolean estaBloqueado(String usuario, boolean cuentaExiste) {
        Map<String, Deque<Instant>> fallos = cuentaExiste ? cuentas : desconocidos;
        String clave = claveAcotada(usuario);
        Instant limite = Instant.now(reloj).minus(VENTANA);
        Deque<Instant> lista = fallos.get(clave);
        if (lista != null) {
            depurar(lista, limite);
            if (!lista.isEmpty()) {
                return lista.size() >= MAXIMO;
            }
            fallos.remove(clave);
        }
        return cuentaExiste && fallos.size() >= MAX_IDENTIFICADORES;
    }

    public void registrarFallo(String usuario) {
        registrarFallo(usuario, true);
    }

    synchronized void registrarFallo(String usuario, boolean cuentaExiste) {
        Map<String, Deque<Instant>> fallos = cuentaExiste ? cuentas : desconocidos;
        String clave = claveAcotada(usuario);
        Instant ahora = Instant.now(reloj);
        Instant limite = ahora.minus(VENTANA);
        Deque<Instant> lista = fallos.get(clave);
        if (lista == null) {
            // Se conservan los bloqueos vigentes hasta que expire su ventana.
            if (fallos.size() >= MAX_IDENTIFICADORES) {
                return;
            }
            lista = new ArrayDeque<>(MAXIMO);
            fallos.put(clave, lista);
        }
        depurar(lista, limite);
        if (lista.size() < MAXIMO) {
            lista.addLast(ahora);
        }
    }

    public synchronized void limpiar(String usuario) {
        cuentas.remove(claveAcotada(usuario));
    }

    @Scheduled(fixedDelay = 60_000)
    synchronized void limpiarExpirados() {
        Instant limite = Instant.now(reloj).minus(VENTANA);
        int liberados = depurar(cuentas, limite) + depurar(desconocidos, limite);
        if (liberados > 0) {
            // Solo la cantidad: los nombres de usuario no se escriben en el log.
            log.info("Tarea programada ControlIntentos: {} registros de intentos vencidos liberados.", liberados);
        }
    }

    private String claveAcotada(String usuario) {
        // Los identificadores demasiado largos comparten una entrada de tamaño fijo.
        return usuario.length() <= LONGITUD_MAX_IDENTIFICADOR ? usuario : null;
    }

    /** @return cantidad de identificadores cuyo registro de fallos venció por completo */
    private int depurar(Map<String, Deque<Instant>> fallos, Instant limite) {
        int antes = fallos.size();
        fallos.values().removeIf(lista -> {
            depurar(lista, limite);
            return lista.isEmpty();
        });
        return antes - fallos.size();
    }

    private void depurar(Deque<Instant> lista, Instant limite) {
        while (!lista.isEmpty() && !lista.peekFirst().isAfter(limite)) {
            lista.removeFirst();
        }
    }
}
