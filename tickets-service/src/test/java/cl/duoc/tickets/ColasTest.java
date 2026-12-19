package cl.duoc.tickets;

import cl.duoc.tickets.config.RabbitMQConfig;
import cl.duoc.tickets.repository.TicketColaRepository;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static cl.duoc.tickets.TicketFlujoTest.admin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Prueba las dos colas contra un RabbitMQ real, levantado en Docker solo durante el test. */
@SpringBootTest(properties = {
        "app.efs.path=target/efs-test-colas",
        "spring.datasource.url=jdbc:h2:mem:colasdb",
        "app.s3.auto-upload=true"})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ColasTest {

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
    TicketColaRepository guardados;

    @MockitoBean
    S3StorageService s3;

    static final String TICKETS = """
            {"eventoId":"evento123","eventoNombre":"Concierto Duoc","usuarioId":"usuarioX",
             "usuarioNombre":"Ana Pérez","precio":25000,"estado":"VENDIDO","cantidad":2}
            """;

    @BeforeEach
    void colasVacias() {
        rabbitAdmin.initialize();
        rabbitAdmin.purgeQueue(RabbitMQConfig.COLA_1);
        rabbitAdmin.purgeQueue(RabbitMQConfig.COLA_2);
        guardados.deleteAll();
    }

    private void generar() throws Exception {
        mvc.perform(post("/api/tickets").with(admin()).contentType(MediaType.APPLICATION_JSON).content(TICKETS))
                .andExpect(status().isCreated());
    }

    private void esperarMensajes(int cola1, int cola2) throws Exception {
        mvc.perform(get("/api/cola/estado").with(admin()))
                .andExpect(jsonPath("$.cola1.mensajes").value(cola1))
                .andExpect(jsonPath("$.cola2.mensajes").value(cola2));
    }

    @Test
    void ticketsVanALaCola1YElEndpointLosGuardaEnLaTablaNueva() throws Exception {
        generar();
        esperarMensajes(2, 0); // esperan en la cola hasta que se llama al endpoint
        assertThat(guardados.count()).isZero();

        mvc.perform(post("/api/cola/consumir").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guardadosEnOracle").value(2))
                .andExpect(jsonPath("$.pendientesEnCola1").value(0))
                .andExpect(jsonPath("$.guardados[0].operacion").value("GENERAR"));

        assertThat(guardados.count()).isEqualTo(2);
        mvc.perform(get("/api/cola/guardados").with(admin())).andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void operacionFallidaVaALaCola2ConSuMotivo() throws Exception {
        mvc.perform(put("/api/tickets/99999").with(admin()).contentType(MediaType.APPLICATION_JSON).content("{\"asiento\":\"B-1\"}"))
                .andExpect(status().isNotFound());
        esperarMensajes(0, 1);

        // Verlos no los saca de la cola
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/api/cola/errores").with(admin()))
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].motivo").value("No existe el ticket 99999"))
                    .andExpect(jsonPath("$[0].contenido.operacion").value("MODIFICAR"));
        }
    }

    @Test
    void siFallaS3ElTicketVaALaCola2() throws Exception {
        doThrow(new IllegalStateException("S3 caído")).when(s3).subir(anyString(), any(), anyMap());
        generar();
        esperarMensajes(0, 2);
    }

    @Test
    void siLaCola1NoExisteElTicketVaALaCola2() throws Exception {
        rabbitAdmin.deleteQueue(RabbitMQConfig.COLA_1);
        generar();
        rabbitAdmin.initialize(); // la vuelve a crear para poder consultar el estado
        esperarMensajes(0, 2);
        mvc.perform(get("/api/cola/errores").with(admin()))
                .andExpect(jsonPath("$[0].motivo", containsString("No se pudo enviar a la cola 1")));
    }

    @Test
    void mensajesInvalidosPasanALaCola2SinDetenerElConsumo() throws Exception {
        rabbit.send(RabbitMQConfig.EXCHANGE, RabbitMQConfig.CLAVE_OK, MessageBuilder.withBody("hola".getBytes()).build());
        rabbit.send(RabbitMQConfig.EXCHANGE, RabbitMQConfig.CLAVE_OK, MessageBuilder.withBody( // sin eventoId: la base lo rechaza
                "{\"mensajeId\":\"m1\",\"operacion\":\"GENERAR\",\"ticketId\":1}".getBytes()).build());
        generar();

        mvc.perform(post("/api/cola/consumir").with(admin()))
                .andExpect(jsonPath("$.leidos").value(4))
                .andExpect(jsonPath("$.guardadosEnOracle").value(2))
                .andExpect(jsonPath("$.enviadosACola2").value(2));
        esperarMensajes(0, 2);
    }

    @Test
    void mensajeRepetidoNoSeGuardaDosVeces() throws Exception {
        String mensaje = "{\"mensajeId\":\"m2\",\"operacion\":\"GENERAR\",\"ticketId\":1,\"eventoId\":\"e1\",\"usuarioId\":\"u1\"}";
        for (int i = 0; i < 2; i++) {
            rabbit.send(RabbitMQConfig.EXCHANGE, RabbitMQConfig.CLAVE_OK, MessageBuilder.withBody(mensaje.getBytes()).build());
        }
        Thread.sleep(300); // send() no espera la confirmación del broker
        mvc.perform(post("/api/cola/consumir").with(admin()))
                .andExpect(jsonPath("$.guardadosEnOracle").value(1))
                .andExpect(jsonPath("$.duplicadosOmitidos").value(1));
    }
}
