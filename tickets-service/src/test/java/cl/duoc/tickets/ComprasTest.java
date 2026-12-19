package cl.duoc.tickets;

import cl.duoc.tickets.config.RabbitMQConfig;
import cl.duoc.tickets.dto.MensajeCompra;
import cl.duoc.tickets.repository.CompraRepository;
import cl.duoc.tickets.service.S3StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static cl.duoc.tickets.TicketFlujoTest.admin;
import static cl.duoc.tickets.TicketFlujoTest.cliente;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Prueba el consumidor de compras contra un RabbitMQ real, levantado en Docker solo durante el test. */
@SpringBootTest(properties = {
        "app.efs.path=target/efs-test-compras",
        "spring.datasource.url=jdbc:h2:mem:comprasdb",
        "app.s3.auto-upload=false"})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ComprasTest {

    @Container
    @ServiceConnection
    static RabbitMQContainer rabbitmq = new RabbitMQContainer("rabbitmq:3-management");

    @Autowired
    MockMvc mvc;

    @Autowired
    RabbitTemplate rabbit;

    @Autowired
    AmqpAdmin rabbitAdmin;

    @Autowired
    CompraRepository compras;

    @MockitoBean
    S3StorageService s3;

    @BeforeEach
    void colasVacias() {
        rabbitAdmin.initialize();
        rabbitAdmin.purgeQueue(RabbitMQConfig.COLA_COMPRAS);
        rabbitAdmin.purgeQueue(RabbitMQConfig.COLA_COMPRAS_ERRORES);
        compras.deleteAll();
    }

    /** Lo mismo que publica eventos-service cuando un cliente compra. */
    private MensajeCompra publicarCompra(String usuarioId, int cantidad) {
        MensajeCompra m = new MensajeCompra(UUID.randomUUID().toString(), 1L, "Festival Cloud Native",
                LocalDateTime.of(2030, 1, 15, 20, 0), "Movistar Arena", cantidad, new BigDecimal("25000"),
                new BigDecimal(25000L * cantidad), usuarioId, "Ana Pérez", "ana@correo.cl", LocalDateTime.now(), null);
        rabbit.convertAndSend(RabbitMQConfig.EXCHANGE_COMPRAS, RabbitMQConfig.CLAVE_COMPRA, m);
        return m;
    }

    @Test
    void procesaLaCompraYGeneraLosTickets() throws Exception {
        MensajeCompra m = publicarCompra("cliente-1", 2);
        mvc.perform(get("/api/compras/cola/estado").with(admin()))
                .andExpect(jsonPath("$.cola1.nombre").value(RabbitMQConfig.COLA_COMPRAS))
                .andExpect(jsonPath("$.cola1.mensajes").value(1));

        // Solo el admin procesa la cola
        mvc.perform(post("/api/compras/procesar").with(cliente("cliente-1"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/compras/procesar").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.procesadas").value(1))
                .andExpect(jsonPath("$.pendientesEnCola").value(0))
                .andExpect(jsonPath("$.compras[0].estado").value("PROCESADA"))
                .andExpect(jsonPath("$.compras[0].total").value(50000))
                .andExpect(jsonPath("$.compras[0].ticketIds").value(matchesPattern("\\d+,\\d+")));

        // Se generaron 2 tickets VENDIDOS del cliente
        mvc.perform(get("/api/tickets").param("usuarioId", "cliente-1").with(admin()))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].estado").value("VENDIDO"))
                .andExpect(jsonPath("$[0].eventoId").value("evento1"));

        // El cliente ve su compra; otro cliente no
        mvc.perform(get("/api/compras").with(cliente("cliente-1"))).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/compras/" + m.compraId()).with(cliente("cliente-1"))).andExpect(status().isOk());
        mvc.perform(get("/api/compras").with(cliente("cliente-2"))).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/compras/" + m.compraId()).with(cliente("cliente-2"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/compras").with(admin())).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/compras/cola/estado").with(cliente("cliente-1"))).andExpect(status().isForbidden());

        // Si la misma compra llega otra vez, no se generan tickets duplicados
        rabbit.convertAndSend(RabbitMQConfig.EXCHANGE_COMPRAS, RabbitMQConfig.CLAVE_COMPRA, m);
        mvc.perform(post("/api/compras/procesar").with(admin()))
                .andExpect(jsonPath("$.duplicadasOmitidas").value(1))
                .andExpect(jsonPath("$.procesadas").value(0));
        mvc.perform(get("/api/tickets").param("usuarioId", "cliente-1").with(admin()))
                .andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void compraInvalidaVaALaColaDeErrores() throws Exception {
        // Mensaje ilegible -> Dead Letter Exchange ; cantidad 0 -> también rechazado
        rabbit.send(RabbitMQConfig.EXCHANGE_COMPRAS, RabbitMQConfig.CLAVE_COMPRA,
                MessageBuilder.withBody("hola".getBytes()).build());
        publicarCompra("cliente-1", 0);

        mvc.perform(post("/api/compras/procesar").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leidas").value(2))
                .andExpect(jsonPath("$.enviadasAErrores").value(2));
        mvc.perform(get("/api/compras/cola/estado").with(admin()))
                .andExpect(jsonPath("$.cola1.mensajes").value(0))
                .andExpect(jsonPath("$.cola2.mensajes").value(2));
        mvc.perform(get("/api/compras/cola/errores").with(admin()))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].motivo").value(containsString("rechazado")));
        mvc.perform(post("/api/compras/procesar").param("max", "50").with(admin())).andExpect(status().isBadRequest());
    }
}
