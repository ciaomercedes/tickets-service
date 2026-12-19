package cl.duoc.eventos.exception;

/** No quedan entradas suficientes para la compra: se responde 409 Conflict. */
public class CuposAgotadosException extends RuntimeException {

    public CuposAgotadosException(String mensaje) {
        super(mensaje);
    }
}