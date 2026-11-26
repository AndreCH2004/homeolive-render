package com.homeolive.acceso;

import java.util.Arrays;
import java.util.Optional;

public enum Vista {

    MI_CUENTA("Cuenta", "/mi-cuenta", "Mi cuenta", "Mi cuenta", "Gestiona tu correo y contraseña", "users"),
    INICIO("General", "/inicio", "Inicio", "Inicio",
            "Resumen general de la operación", "home"),
    REGISTRO_PEDIDOS("Ventas", "/registro-pedidos", "registro-pedidos", "Registro de pedidos",
            "Registra una venta y genera un nuevo pedido", "plus"),
    CLIENTES_PEDIDOS("Ventas", "/clientes-pedidos", "clientes-pedidos", "Pedidos por cliente",
            "Consulta el historial de compras de cada cliente", "users"),
    RESUMEN_VENTAS("Finanzas", "/resumen-ventas", "resumen-ventas", "Resumen de ventas",
            "Consulta consolidada de ventas registradas", "chart"),
    RESUMEN_PEDIDOS("Administración", "/resumen-pedidos", "resumen-pedidos", "Resumen de pedidos",
            "Seguimiento de todos los pedidos y sus estados", "clipboard"),
    PEDIDOS_PENDIENTES("Laboratorio", "/pedidos-pendientes", "pedidos-pendientes", "Pedidos pendientes",
            "Pedidos que esperan preparación en laboratorio", "box"),
    ENVIOS_PENDIENTES("Envíos", "/envios-pendientes", "envios-pendientes", "Envíos pendientes",
            "Gestión de despachos y confirmaciones de entrega", "truck"),
    ADMIN_CLIENTES("Administración", "/admin-clientes", "admin-clientes", "Administrar clientes",
            "Crea, edita y organiza la base de clientes", "users"),
    ADMIN_EMPLEADOS("Administración", "/admin-empleados", "admin-empleados", "Administrar empleados",
            "Gestiona los empleados y sus cuentas de acceso", "users"),
    ADMIN_PRODUCTOS("Administración", "/admin-productos", "Productos e inventario", "Productos e inventario",
            "Gestiona el catálogo de productos y las existencias", "box"),
    ADMIN_PEDIDOS("Administración", "/admin-pedidos", "admin-pedidos", "Administrar pedidos",
            "Control completo de los pedidos registrados", "clipboard"),
    CATEGORIAS_PRESENTACIONES("Administración", "/categorias-presentaciones", "categorias-presentaciones", "Categorías y presentaciones",
            "Crea, edita y elimina categorías y presentaciones del catálogo de venta", "tag");

    private final String grupo;
    private final String ruta;
    private final String etiquetaMenu;
    private final String titulo;
    private final String descripcion;
    private final String icono;

    Vista(String grupo, String ruta, String etiquetaMenu, String titulo, String descripcion, String icono) {
        this.grupo = grupo;
        this.ruta = ruta;
        this.etiquetaMenu = etiquetaMenu;
        this.titulo = titulo;
        this.descripcion = descripcion;
        this.icono = icono;
    }

    public String ruta() {
        return ruta;
    }

    public String grupo() {
        return grupo;
    }

    public String etiquetaMenu() {
        return etiquetaMenu;
    }

    public String titulo() {
        return titulo;
    }

    public String descripcion() {
        return descripcion;
    }

    public String icono() {
        return icono;
    }

    /**
     * Resuelve el patrón registrado por Spring MVC. Cada acción nueva requiere una asignación explícita.
     */
    public static Optional<Vista> porRuta(String ruta) {
        Vista asociada = switch (ruta) {
            case "/mi-cuenta/verificar/enviar", "/mi-cuenta/verificar/confirmar",
                 "/mi-cuenta/correo/enviar", "/mi-cuenta/correo/confirmar", "/mi-cuenta/clave" -> MI_CUENTA;
            case "/admin-clientes/{id}/editar", "/admin-clientes/{id}/eliminar" -> ADMIN_CLIENTES;
            case "/admin-empleados", "/admin-empleados/{id}/editar", "/admin-empleados/{id}/estado" -> ADMIN_EMPLEADOS;
            case "/admin-productos", "/admin-productos/{id}/editar", "/admin-productos/{id}/estado",
                 "/admin-productos/{id}/combinaciones", "/admin-productos/combinaciones/{id}/precio",
                 "/admin-productos/combinaciones/{id}/seguimiento",
                 "/admin-productos/combinaciones/{id}/movimientos", "/admin-productos/insumos",
                 "/admin-productos/insumos/{id}/editar", "/admin-productos/insumos/{id}/estado",
                 "/admin-productos/insumos/{id}/ajuste" -> ADMIN_PRODUCTOS;
            case "/admin-pedidos/{id}/editar", "/admin-pedidos/{id}/eliminar" -> ADMIN_PEDIDOS;
            case "/categorias-presentaciones/categorias", "/categorias-presentaciones/categorias/{id}/editar",
                 "/categorias-presentaciones/categorias/{id}/eliminar", "/categorias-presentaciones/presentaciones",
                 "/categorias-presentaciones/presentaciones/{id}/editar",
                 "/categorias-presentaciones/presentaciones/{id}/eliminar" -> CATEGORIAS_PRESENTACIONES;
            case "/pedidos-pendientes/{id}/listo" -> PEDIDOS_PENDIENTES;
            case "/envios-pendientes/{id}/por-confirmar", "/envios-pendientes/{id}/entregado" -> ENVIOS_PENDIENTES;
            case "/reportes/exportar" -> RESUMEN_PEDIDOS;
            default -> null;
        };
        return asociada == null ? Arrays.stream(values()).filter(v -> v.ruta.equals(ruta)).findFirst()
                : Optional.of(asociada);
    }
}
