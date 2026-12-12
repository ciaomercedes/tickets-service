package cl.duoc.tickets.dto;

/** Mensaje de la cola 2. El contenido se muestra tal como llegó, aunque no sea un JSON válido. */
public record MensajeError(String motivo, Object contenido) {
}