package com.homeolive.controlador;

import com.homeolive.acceso.Vista;
import com.homeolive.modelo.Cliente;
import com.homeolive.modelo.ClienteModelo;
import com.homeolive.modelo.PedidoModelo;
import com.homeolive.modelo.Pedido;
import com.homeolive.modelo.Pagina;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/** Vista clientes-pedidos (vendedor y administrador): historial de pedidos de un cliente. */
@Controller
public class ClientesPedidosController {

    private final ClienteModelo clientes;
    private final PedidoModelo pedidos;

    public ClientesPedidosController(ClienteModelo clientes, PedidoModelo pedidos) {
        this.clientes = clientes;
        this.pedidos = pedidos;
    }

    @GetMapping("/clientes-pedidos")
    public String historial(@RequestParam(name = "cliente", required = false) Long idCliente,
                            @RequestParam(defaultValue = "1") long pagina, Model model) {
        List<Cliente> todos = clientes.listar();
        Cliente seleccionado = todos.stream()
                .filter(c -> idCliente != null && c.id() == idCliente)
                .findFirst()
                .orElse(todos.isEmpty() ? null : todos.get(0));

        model.addAttribute("vista", Vista.CLIENTES_PEDIDOS);
        model.addAttribute("clientes", todos);
        model.addAttribute("seleccionado", seleccionado);
        Pagina<Pedido> resultado = seleccionado == null ? new Pagina<>(List.of(), 0, 1)
                : pedidos.paginarPorCliente(seleccionado.id(), pagina);
        model.addAttribute("pagina", resultado);
        model.addAttribute("pedidos", resultado.filas());
        return "clientes-pedidos";
    }
}
