package cl.duoc.tickets.model;

/** Operación del sistema de tickets que originó un mensaje. */
public enum OperacionTicket {
    GENERAR,
    SUBIR_S3,
    MODIFICAR,
    ELIMINAR
}