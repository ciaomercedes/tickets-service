package cl.duoc.tickets.dto;

import cl.duoc.tickets.model.EstadoTicket;
import cl.duoc.tickets.model.OperacionTicket;
import cl.duoc.tickets.model.Ticket;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** Mensaje que viaja por las colas. En la cola 2 incluye además el motivo del error. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MensajeTicket(
        String mensajeId,
        OperacionTicket operacion,
        Long ticketId,
        String eventoId,
        String eventoNombre,
        LocalDateTime fechaEvento,
        String lugar,
        String usuarioId,
        String usuarioNombre,
        String asiento,
        BigDecimal precio,
        EstadoTicket estado,
        String claveS3,
        LocalDateTime fechaEnvio,
        String error
) {

    /** Operación exitosa: lleva todos los datos del ticket. */
    public static MensajeTicket de(Ticket t, OperacionTicket operacion) {
        return new MensajeTicket(nuevoId(), operacion, t.getId(),
                t.getEventoId(), t.getEventoNombre(), t.getFechaEvento(), t.getLugar(),
                t.getUsuarioId(), t.getUsuarioNombre(), t.getAsiento(), t.getPrecio(), t.getEstado(),
                t.getClaveS3(), LocalDateTime.now(), null);
    }

    /** Generación que falló: todavía no existe un ticket con id. */
    public static MensajeTicket de(TicketRequest r) {
        return new MensajeTicket(nuevoId(), OperacionTicket.GENERAR, null,
                r.eventoId(), r.eventoNombre(), r.fechaEvento(), r.lugar(),
                r.usuarioId(), r.usuarioNombre(), r.asiento(), r.precio(), r.estado(),
                null, LocalDateTime.now(), null);
    }

    /** Modificación que falló: lleva los datos que se intentaron guardar. */
    public static MensajeTicket de(Long ticketId, TicketUpdateRequest r) {
        return new MensajeTicket(nuevoId(), OperacionTicket.MODIFICAR, ticketId,
                r.eventoId(), r.eventoNombre(), r.fechaEvento(), r.lugar(),
                r.usuarioId(), r.usuarioNombre(), r.asiento(), r.precio(), r.estado(),
                null, LocalDateTime.now(), null);
    }

    /** Operación fallida de la que solo se conoce el id del ticket. */
    public static MensajeTicket de(Long ticketId, OperacionTicket operacion) {
        return new MensajeTicket(nuevoId(), operacion, ticketId,
                null, null, null, null, null, null, null, null, null, null, LocalDateTime.now(), null);
    }

    /** Copia del mensaje con el motivo del error, para la cola 2. */
    public MensajeTicket conError(String motivo) {
        return new MensajeTicket(mensajeId, operacion, ticketId, eventoId, eventoNombre, fechaEvento, lugar,
                usuarioId, usuarioNombre, asiento, precio, estado, claveS3, fechaEnvio, motivo);
    }

    private static String nuevoId() {
        return UUID.randomUUID().toString();
    }
}