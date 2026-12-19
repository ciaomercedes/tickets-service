package cl.duoc.eventos.exception;

/** RabbitMQ no recibió la compra: se responde 503 y los cupos no se descuentan. */
public class ServicioNoDisponibleException extends RuntimeException {

    public ServicioNoDisponibleException(String mensaje) {
        super(mensaje);
    }
}