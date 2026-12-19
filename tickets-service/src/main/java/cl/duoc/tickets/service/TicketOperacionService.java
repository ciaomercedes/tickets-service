package cl.duoc.tickets.service;

import cl.duoc.tickets.dto.MensajeTicket;
import cl.duoc.tickets.dto.TicketRequest;
import cl.duoc.tickets.dto.TicketUpdateRequest;
import cl.duoc.tickets.model.OperacionTicket;
import cl.duoc.tickets.model.Ticket;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Conecta el sistema de tickets con las colas: ejecuta cada operación y envía el ticket
 * a la cola 1 si resultó bien, o a la cola 2 si falló.
 */
@Service
public class TicketOperacionService {

    private final TicketService tickets;
    private final ProductorService productor;

    public TicketOperacionService(TicketService tickets, ProductorService productor) {
        this.tickets = tickets;
        this.productor = productor;
    }

    public List<Ticket> generar(TicketRequest request) {
        List<Ticket> generados;
        try {
            generados = tickets.generar(request);
        } catch (RuntimeException e) {
            productor.enviarError(MensajeTicket.de(request), e.getMessage());
            throw e;
        }
        for (Ticket t : generados) {
            MensajeTicket mensaje = MensajeTicket.de(t, OperacionTicket.GENERAR);
            if (tickets.isSubidaAutomatica() && !t.isSubidoS3()) {
                productor.enviarError(mensaje, "El ticket se generó, pero no se pudo subir a S3");
            } else {
                productor.enviar(mensaje);
            }
        }
        return generados;
    }

    public Ticket subirAS3(Long id) {
        try {
            Ticket t = tickets.subirAS3(id);
            productor.enviar(MensajeTicket.de(t, OperacionTicket.SUBIR_S3));
            return t;
        } catch (RuntimeException e) {
            productor.enviarError(MensajeTicket.de(id, OperacionTicket.SUBIR_S3), e.getMessage());
            throw e;
        }
    }

    /** Sube los pendientes uno a uno: si uno falla va a la cola 2 y los demás continúan. */
    public List<Ticket> subirPendientes() {
        return tickets.pendientesDeSubir().stream()
                .map(pendiente -> {
                    try {
                        return subirAS3(pendiente.getId());
                    } catch (RuntimeException e) {
                        return pendiente; // queda con subidoS3 = false
                    }
                })
                .toList();
    }

    public Ticket modificar(Long id, TicketUpdateRequest request) {
        try {
            Ticket t = tickets.modificar(id, request);
            productor.enviar(MensajeTicket.de(t, OperacionTicket.MODIFICAR));
            return t;
        } catch (RuntimeException e) {
            productor.enviarError(MensajeTicket.de(id, request), e.getMessage());
            throw e;
        }
    }

    public Ticket eliminar(Long id) {
        try {
            Ticket t = tickets.eliminar(id);
            productor.enviar(MensajeTicket.de(t, OperacionTicket.ELIMINAR));
            return t;
        } catch (RuntimeException e) {
            productor.enviarError(MensajeTicket.de(id, OperacionTicket.ELIMINAR), e.getMessage());
            throw e;
        }
    }
}