package com.homeolive.correo;

import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

@Component
public class NotificacionesCuenta {

    private static final Logger log = LoggerFactory.getLogger(NotificacionesCuenta.class);
    private final TemplateEngine motor;
    private final ServicioCorreo correo;
    private final Executor ejecutor;

    public NotificacionesCuenta(@Qualifier("motorCorreo") TemplateEngine motor, ServicioCorreo correo,
                                  @Qualifier("ejecutorCorreo") Executor ejecutor) {
        this.motor = motor;
        this.correo = correo;
        this.ejecutor = ejecutor;
    }

    public boolean enviar(String destinatario, Plantilla plantilla, String codigo, int minutos) {
        try {
            Context contexto = new Context(Locale.forLanguageTag("es-PE"));
            contexto.setVariable("codigo", codigo);
            contexto.setVariable("minutos", minutos);
            return correo.enviar(new MensajeCorreo(destinatario, plantilla.asunto,
                    motor.process("html/" + plantilla.archivo, contexto),
                    motor.process("texto/" + plantilla.archivo, contexto))).enviado();
        } catch (RuntimeException e) {
            log.warn("No se pudo preparar o enviar la notificación de cuenta.");
            return false;
        }
    }

    public void despuesDeConfirmar(Runnable tarea) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                enSegundoPlano(tarea);
            }
        });
    }

    public void enSegundoPlano(Runnable tarea) {
        try {
            ejecutor.execute(() -> {
                try {
                    tarea.run();
                } catch (RuntimeException e) {
                    log.warn("No se pudo completar una tarea de correo de cuenta.");
                }
            });
        } catch (RejectedExecutionException e) {
            log.warn("La cola de correo está llena.");
        }
    }

    public enum Plantilla {
        VERIFICACION("verificacion", "Verifica tu correo en Homeolive"),
        CAMBIO_CORREO("cambio-correo", "Confirma tu nuevo correo en Homeolive"),
        RECUPERACION("recuperacion", "Recupera tu contraseña de Homeolive"),
        CLAVE_CAMBIADA("clave-cambiada", "Tu contraseña de Homeolive cambió"),
        CORREO_CAMBIADO("correo-cambiado", "Tu correo de Homeolive cambió");

        private final String archivo;
        private final String asunto;

        Plantilla(String archivo, String asunto) {
            this.archivo = archivo;
            this.asunto = asunto;
        }
    }
}
