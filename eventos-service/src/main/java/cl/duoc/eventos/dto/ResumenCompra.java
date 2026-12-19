package cl.duoc.eventos.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Resumen que recibe el cliente al comprar: evento, cantidad, precio unitario y total. */
public record ResumenCompra(
        String compraId,
        String estado,
        Long eventoId,
        String eventoNombre,
        LocalDateTime fechaEvento,
        String lugar,
        int cantidad,
        BigDecimal precioUnitario,
        BigDecimal total,
        String usuarioNombre,
        int cuposRestantes,
        LocalDateTime fechaSolicitud
) {
    public static ResumenCompra enCola(MensajeCompra m, int cuposRestantes) {
        return new ResumenCompra(m.compraId(), "EN_COLA", m.eventoId(), m.eventoNombre(), m.fechaEvento(), m.lugar(),
                m.cantidad(), m.precioUnitario(), m.total(), m.usuarioNombre(), cuposRestantes, m.fechaSolicitud());
    }
}