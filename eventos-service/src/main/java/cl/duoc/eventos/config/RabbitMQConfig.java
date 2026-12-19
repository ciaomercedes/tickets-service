package cl.duoc.eventos.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.*;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Colas de compras. Spring las crea automáticamente en RabbitMQ al iniciar.
 *
 *   compras.pendientes : compras solicitadas por los clientes, esperando ser procesadas.
 *   compras.errores    : compras que no se pudieron procesar, con el motivo.
 */
@Configuration
public class RabbitMQConfig {

    public static final String COLA_COMPRAS = "compras.pendientes";
    public static final String COLA_ERRORES = "compras.errores";

    public static final String EXCHANGE = "compras.exchange";
    public static final String EXCHANGE_ERRORES = "compras.errores.exchange";

    public static final String CLAVE_COMPRA = "compra.nueva";
    public static final String CLAVE_ERROR = "compra.error";

    // Cola de compras. Si un mensaje es rechazado, el Dead Letter Exchange lo lleva a la cola de errores
    @Bean
    public Queue colaCompras() {
        return QueueBuilder.durable(COLA_COMPRAS)
                .deadLetterExchange(EXCHANGE_ERRORES)
                .deadLetterRoutingKey(CLAVE_ERROR)
                .build();
    }

    @Bean
    public Queue colaErrores() {
        return QueueBuilder.durable(COLA_ERRORES).build();
    }

    @Bean
    public DirectExchange exchangeCompras() {
        return new DirectExchange(EXCHANGE);
    }

    @Bean
    public DirectExchange exchangeErrores() {
        return new DirectExchange(EXCHANGE_ERRORES);
    }

    @Bean
    public Binding bindingCompras() {
        return BindingBuilder.bind(colaCompras()).to(exchangeCompras()).with(CLAVE_COMPRA);
    }

    @Bean
    public Binding bindingErrores() {
        return BindingBuilder.bind(colaErrores()).to(exchangeErrores()).with(CLAVE_ERROR);
    }

    // Los mensajes viajan como JSON, así se pueden leer en la consola de RabbitMQ
    @Bean
    public MessageConverter conversorJson(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }
}