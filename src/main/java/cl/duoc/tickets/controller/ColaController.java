package cl.duoc.tickets.controller;
import cl.duoc.tickets.dto.EstadoColas;
import cl.duoc.tickets.dto.MensajeError;

import cl.duoc.tickets.dto.ResultadoConsumo;
import cl.duoc.tickets.model.TicketCola;
import cl.duoc.tickets.service.ConsumidorService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/cola")
public class ColaController {

    /** Límite por llamada, para responder antes de los 30 segundos que espera API Gateway. */
    private static final int MAXIMO = 30;

    private final ConsumidorService consumidor;

    public ColaController(ConsumidorService consumidor) {
        this.consumidor = consumidor;
    }

    /** Consume los mensajes de la cola 1 y los guarda en la tabla TICKETS_COLA. */
    @PostMapping("/consumir")
    public ResultadoConsumo consumir(@RequestParam(defaultValue = "10") int max) {
        return consumidor.consumir(limitar(max));
    }

    /** Mensajes ya guardados en la tabla TICKETS_COLA. */
    @GetMapping("/guardados")
    public List<TicketCola> guardados() {
        return consumidor.guardados();
    }

        /** Cantidad de mensajes pendientes en cada cola. */
    @GetMapping("/estado")
    public EstadoColas estado() {
        return consumidor.estado();
    }

    /** Muestra los mensajes con error de la cola 2, sin eliminarlos. */
    @GetMapping("/errores")
    public List<MensajeError> errores(@RequestParam(defaultValue = "10") int max) {
        return consumidor.verErrores(limitar(max));
    }

    private static int limitar(int max) {
        if (max < 1 || max > MAXIMO) {
            throw new IllegalArgumentException("max debe estar entre 1 y " + MAXIMO);
        }
        return max;
    }
}