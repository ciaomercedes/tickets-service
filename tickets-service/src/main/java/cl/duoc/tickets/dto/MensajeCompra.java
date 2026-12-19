package cl.duoc.tickets.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Mensaje que viaja por la cola compras.pendientes (y compras.errores, con el motivo). */
public record MensajeCompra(
        String compraId,
        Long eventoId,
        String eventoNombre,
        LocalDateTime fechaEvento,
        String lugar,
        int cantidad,
        BigDecimal precioUnitario,
        BigDecimal total,
        String usuarioId,
        String usuarioNombre,
        String usuarioEmail,
        LocalDateTime fechaSolicitud,
        String error
) {
    public MensajeCompra conError(String motivo) {
        return new MensajeCompra(compraId, eventoId, eventoNombre, fechaEvento, lugar, cantidad, precioUnitario,
                total, usuarioId, usuarioNombre, usuarioEmail, fechaSolicitud, motivo);
    }
}