package com.homeolive.acceso;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public enum Rol {

    VENDEDOR("Vendedor", "vendedor",
            Vista.INICIO, Vista.REGISTRO_PEDIDOS, Vista.CLIENTES_PEDIDOS),

    AGENTE_FINANZAS("Agente de Finanzas", "agente_finanzas",
            Vista.INICIO, Vista.RESUMEN_VENTAS),

    QUIMICO_FARMACEUTICO("Químico Farmacéutico", "quimico_farmaceutico",
            Vista.INICIO, Vista.PEDIDOS_PENDIENTES),

    GESTOR_ENVIOS("Gestor de envíos", "gestor_envios",
            Vista.INICIO, Vista.ENVIOS_PENDIENTES),

    /**
     * Supervisa y administra. Las tareas operativas de otros roles (registrar pedidos, prepararlos y
     * despacharlos) no forman parte de su menú ni de sus permisos.
     */
    ADMINISTRADOR("Administrador", "administrador",
            Vista.INICIO, Vista.ADMIN_CLIENTES, Vista.ADMIN_PEDIDOS, Vista.ADMIN_EMPLEADOS, Vista.ADMIN_PRODUCTOS,
            Vista.CATEGORIAS_PRESENTACIONES, Vista.CLIENTES_PEDIDOS, Vista.RESUMEN_PEDIDOS, Vista.RESUMEN_VENTAS);

    private final String etiqueta;
    private final String claveBd;
    private final List<Vista> vistas;

    Rol(String etiqueta, String claveBd, Vista... vistas) {
        this.etiqueta = etiqueta;
        this.claveBd = claveBd;
        this.vistas = Stream.concat(Arrays.stream(vistas), Stream.of(Vista.MI_CUENTA)).toList();
    }

    public String etiqueta() {
        return etiqueta;
    }

    /** Valor guardado en USUARIO.rol_sistema. */
    public String claveBd() {
        return claveBd;
    }

    public List<Vista> vistas() {
        return vistas;
    }

    public Map<String, List<Vista>> menu() {
        if (this != ADMINISTRADOR) {
            return Map.of("Menú principal", vistas);
        }
        return vistas.stream().collect(Collectors.groupingBy(Vista::grupo, LinkedHashMap::new, Collectors.toList()));
    }

    public boolean puede(Vista vista) {
        return vistas.contains(vista);
    }

    public List<Vista> accesosRapidos() {
        return vistas.stream().filter(v -> v != Vista.INICIO && v != Vista.MI_CUENTA).limit(3).toList();
    }

    public boolean puedeExportar() {
        return this == ADMINISTRADOR;
    }

    public boolean puedeAdministrarCatalogo() {
        return puede(Vista.CATEGORIAS_PRESENTACIONES);
    }

    public static Optional<Rol> deClaveBd(String clave) {
        return Arrays.stream(values()).filter(r -> r.claveBd.equals(clave)).findFirst();
    }
}
