package cl.duoc.tickets.controller;

import cl.duoc.tickets.dto.EstadoColas;
import cl.duoc.tickets.dto.MensajeError;
import cl.duoc.tickets.dto.ResultadoCompras;
import cl.duoc.tickets.model.Compra;
import cl.duoc.tickets.service.ConsumidorCompras;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/compras")
public class CompraController {

    /** Límite por llamada, para responder antes de los 30 segundos que espera API Gateway. */
    private static final int MAXIMO = 30;

    private final ConsumidorCompras consumidor;

    public CompraController(ConsumidorCompras consumidor) {
        this.consumidor = consumidor;
    }

    /** CONSUMIDOR: procesa las compras de la cola (genera los tickets en EFS + S3 y guarda en Oracle). Solo admin. */
    @PostMapping("/procesar")
    public ResultadoCompras procesar(@RequestParam(defaultValue = "10") int max) {
        return consumidor.procesar(limitar(max));
    }

    /** Compras procesadas: el cliente ve las suyas y el admin todas. */
    @GetMapping
    public List<Compra> listar(Authentication auth) {
        return consumidor.listar(auth.getName(), esAdmin(auth));
    }

    @GetMapping("/{compraId}")
    public Compra obtener(@PathVariable String compraId, Authentication auth) {
        return consumidor.buscar(compraId, auth.getName(), esAdmin(auth));
    }

    /** Cantidad de mensajes en compras.pendientes y compras.errores. Solo admin. */
    @GetMapping("/cola/estado")
    public EstadoColas estado() {
        return consumidor.estado();
    }

    /** Compras con error, sin sacarlas de la cola. Solo admin. */
    @GetMapping("/cola/errores")
    public List<MensajeError> errores(@RequestParam(defaultValue = "10") int max) {
        return consumidor.verErrores(limitar(max));
    }

    private static boolean esAdmin(Authentication auth) {
        return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
    }

    private static int limitar(int max) {
        if (max < 1 || max > MAXIMO) {
            throw new IllegalArgumentException("max debe estar entre 1 y " + MAXIMO);
        }
        return max;
    }
}