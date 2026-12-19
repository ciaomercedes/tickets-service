package cl.duoc.tickets.model;

public enum EstadoCompra {
    /** Tickets generados y subidos a S3. */
    PROCESADA,
    /** No se pudo procesar: el mensaje quedó en la cola compras.errores. */
    ERROR
}