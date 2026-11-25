package com.homeolive.correo;

public record ResultadoEnvio(boolean enviado, String idMensaje) {
    public static ResultadoEnvio fallo() {
        return new ResultadoEnvio(false, null);
    }
}
