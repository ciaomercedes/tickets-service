package cl.duoc.tickets.service;

import cl.duoc.tickets.config.RabbitMQConfig;
import cl.duoc.tickets.dto.MensajeTicket;
import cl.duoc.tickets.dto.MensajeCompra;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Productor: es el único componente que transmite mensajes, tanto a la cola 1 como a la cola 2. */
@Service
public class ProductorService {

    private static final Logger log = LoggerFactory.getLogger(ProductorService.class);
    private static final long ESPERA_CONFIRMACION_SEGUNDOS = 5;

    private final RabbitTemplate rabbit;

    public ProductorService(RabbitTemplate rabbit) {
        this.rabbit = rabbit;
    }

    /** Envía el ticket a la cola 1. Si la cola 1 no lo recibe, lo envía a la cola 2. */
    public void enviar(MensajeTicket mensaje) {
        try {
            publicar(RabbitMQConfig.EXCHANGE, RabbitMQConfig.CLAVE_OK, mensaje, mensaje.mensajeId());
            log.info("Ticket {} ({}) enviado a {}", mensaje.ticketId(), mensaje.operacion(), RabbitMQConfig.COLA_1);
        } catch (AmqpException e) {
            enviarError(mensaje, "No se pudo enviar a la cola 1: " + e.getMessage());
        }
    }

    /** Envía el ticket a la cola 2 con el motivo del error. Devuelve false si RabbitMQ está caído. */
    public boolean enviarError(MensajeTicket mensaje, String motivo) {
        try {
            publicar(RabbitMQConfig.EXCHANGE_ERRORES, RabbitMQConfig.CLAVE_ERROR, mensaje.conError(motivo), mensaje.mensajeId());
            log.warn("Ticket {} ({}) enviado a {}: {}", mensaje.ticketId(), mensaje.operacion(), RabbitMQConfig.COLA_2, motivo);
            return true;
        } catch (AmqpException e) {
            log.error("RabbitMQ no disponible, mensaje no entregado: {}. Error original: {}", mensaje, motivo, e);
            return false;
        }
    }

        /** Envía una compra que no se pudo procesar a la cola compras.errores. Devuelve false si RabbitMQ está caído. */
    public boolean enviarErrorCompra(MensajeCompra compra, String motivo) {
        try {
            publicar(RabbitMQConfig.EXCHANGE_COMPRAS_ERRORES, RabbitMQConfig.CLAVE_COMPRA_ERROR,
                    compra.conError(motivo), compra.compraId());
            log.warn("Compra {} enviada a {}: {}", compra.compraId(), RabbitMQConfig.COLA_COMPRAS_ERRORES, motivo);
            return true;
        } catch (AmqpException e) {
            log.error("RabbitMQ no disponible, compra no entregada: {}. Error original: {}", compra, motivo, e);
            return false;
        }
    }

    /** Publica y espera a que RabbitMQ confirme que el mensaje quedó en una cola. */
    private void publicar(String exchange, String clave, Object mensaje, String id) {
        CorrelationData correlacion = new CorrelationData(id);
        rabbit.convertAndSend(exchange, clave, mensaje, correlacion);
        try {
            CorrelationData.Confirm confirmacion =
                    correlacion.getFuture().get(ESPERA_CONFIRMACION_SEGUNDOS, TimeUnit.SECONDS);
            if (!confirmacion.isAck()) {
                throw new AmqpException("RabbitMQ rechazó el mensaje: " + confirmacion.getReason());
            }
            if (correlacion.getReturned() != null) {
                throw new AmqpException("el mensaje no llegó a ninguna cola: " + correlacion.getReturned().getReplyText());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AmqpException("Envío interrumpido", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new AmqpException("RabbitMQ no confirmó la recepción del mensaje", e);
        }
    }
}