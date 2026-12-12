package cl.duoc.tickets.exception;

public class BaseDatosNoDisponibleException extends RuntimeException {

    public BaseDatosNoDisponibleException(String mensaje) {
        super(mensaje);
    }
}