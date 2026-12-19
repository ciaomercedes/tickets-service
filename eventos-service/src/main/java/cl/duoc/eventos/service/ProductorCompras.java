package cl.duoc.eventos.service;

import cl.duoc.eventos.config.RabbitMQConfig;
import cl.duoc.eventos.dto.MensajeCompra;
import cl.duoc.eventos.exception.ServicioNoDisponibleException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** PRODUCTOR: publica las compras en la cola compras.pendientes. */
@Service
public class ProductorCompras {

    private static final Logger log = LoggerFactory.getLogger(ProductorCompras.class);

    private final RabbitTemplate rabbit;

    public ProductorCompras(RabbitTemplate rabbit) {
        this.rabbit = rabbit;
    }

    /** Publica la compra y espera la confirmación de RabbitMQ. Si no llega, responde 503. */
    public void publicar(MensajeCompra compra) {
        CorrelationData correlacion = new CorrelationData(compra.compraId());
        try {
            rabbit.convertAndSend(RabbitMQConfig.EXCHANGE, RabbitMQConfig.CLAVE_COMPRA, compra, correlacion);
            CorrelationData.Confirm confirmacion = correlacion.getFuture().get(5, TimeUnit.SECONDS);
            if (!confirmacion.isAck()) {
                throw new ServicioNoDisponibleException("RabbitMQ rechazó la compra: " + confirmacion.getReason());
            }
            if (correlacion.getReturned() != null) {
                throw new ServicioNoDisponibleException("La compra no llegó a ninguna cola: "
                        + correlacion.getReturned().getReplyText());
            }
            log.info("Compra {} enviada a {}", compra.compraId(), RabbitMQConfig.COLA_COMPRAS);
        } catch (AmqpException | ExecutionException | TimeoutException e) {
            throw new ServicioNoDisponibleException("No se pudo registrar la compra en la cola: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServicioNoDisponibleException("Envío de la compra interrumpido");
        }
    }
}