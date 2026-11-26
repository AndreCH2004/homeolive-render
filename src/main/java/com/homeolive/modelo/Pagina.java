package com.homeolive.modelo;

import java.util.List;

public record Pagina<T>(List<T> filas, long total, long numero) {

    public static final int TAMANO = 25;

    public static long ultima(long total) {
        return Math.max(1, total / TAMANO + (total % TAMANO == 0 ? 0 : 1));
    }

    public static long ajustar(long solicitada, long total) {
        return Math.min(Math.max(1, solicitada), ultima(total));
    }

    public long ultima() {
        return ultima(total);
    }
}
