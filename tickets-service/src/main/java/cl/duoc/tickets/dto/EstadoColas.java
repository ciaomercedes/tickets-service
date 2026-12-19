package cl.duoc.tickets.dto;

/** Cantidad de mensajes que hay en cada cola. */
public record EstadoColas(Cola cola1, Cola cola2) {

    public record Cola(String nombre, long mensajes) {
    }
}