package cl.duoc.tickets.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;

@Configuration
public class RabbitMQConfig {

    public static final String COLA_1 = "cola1.tickets";
    public static final String COLA_2 = "cola2.errores";
    public static final String EXCHANGE = "tickets.exchange";
    public static final String EXCHANGE_ERRORES = "tickets.errores.exchange";
    public static final String CLAVE_OK = "ticket.ok";
    public static final String CLAVE_ERROR = "ticket.error";

    
    // Colas de compras: eventos-service publica las compras y este servicio las consume
    public static final String COLA_COMPRAS = "compras.pendientes";
    public static final String COLA_COMPRAS_ERRORES = "compras.errores";
    public static final String EXCHANGE_COMPRAS = "compras.exchange";
    public static final String EXCHANGE_COMPRAS_ERRORES = "compras.errores.exchange";
    public static final String CLAVE_COMPRA = "compra.nueva";
    public static final String CLAVE_COMPRA_ERROR = "compra.error";

    // Se declaran igual que en eventos-service, así da igual cuál servicio parte primero
    @Bean
    public Queue colaCompras() {
        return QueueBuilder.durable(COLA_COMPRAS)
                .deadLetterExchange(EXCHANGE_COMPRAS_ERRORES)
                .deadLetterRoutingKey(CLAVE_COMPRA_ERROR)
                .build();
    }

    @Bean
    public Queue colaComprasErrores() {
        return QueueBuilder.durable(COLA_COMPRAS_ERRORES).build();
    }

    @Bean
    public DirectExchange exchangeCompras() {
        return new DirectExchange(EXCHANGE_COMPRAS);
    }

    @Bean
    public DirectExchange exchangeComprasErrores() {
        return new DirectExchange(EXCHANGE_COMPRAS_ERRORES);
    }

    @Bean
    public Binding bindingCompras() {
        return BindingBuilder.bind(colaCompras()).to(exchangeCompras()).with(CLAVE_COMPRA);
    }

    @Bean
    public Binding bindingComprasErrores() {
        return BindingBuilder.bind(colaComprasErrores()).to(exchangeComprasErrores()).with(CLAVE_COMPRA_ERROR);
    }

    // Cola 1: tickets procesados. Si un mensaje es rechazado, pasa a la cola 2
    @Bean
    public Queue cola1() {
        return QueueBuilder.durable(COLA_1)
                .deadLetterExchange(EXCHANGE_ERRORES)
                .deadLetterRoutingKey(CLAVE_ERROR)
                .build();
    }

    // Cola 2: todos los mensajes con error
    @Bean
    public Queue cola2() {
        return QueueBuilder.durable(COLA_2).build();
    }

    @Bean
    public DirectExchange exchangeTickets() {
        return new DirectExchange(EXCHANGE);
    }

    @Bean
    public DirectExchange exchangeErrores() {
        return new DirectExchange(EXCHANGE_ERRORES);
    }

    @Bean
    public Binding bindingCola1() {
        return BindingBuilder.bind(cola1()).to(exchangeTickets()).with(CLAVE_OK);
    }

    @Bean
    public Binding bindingCola2() {
        return BindingBuilder.bind(cola2()).to(exchangeErrores()).with(CLAVE_ERROR);
    }

    // Los mensajes viajan como JSON, así se pueden leer en la consola de RabbitMQ
    @Bean
    public MessageConverter conversorJson(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }
}