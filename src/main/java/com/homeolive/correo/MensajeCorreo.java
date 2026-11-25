package com.homeolive.correo;

public record MensajeCorreo(String destinatario, String asunto, String html, String texto) {
    @Override
    public String toString() {
        return "MensajeCorreo";
    }
}
