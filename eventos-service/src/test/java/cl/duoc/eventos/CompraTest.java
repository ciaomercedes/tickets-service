package cl.duoc.eventos;

import cl.duoc.eventos.config.RabbitMQConfig;
import cl.duoc.eventos.dto.EventoRequest;
import cl.duoc.eventos.model.Evento;
import cl.duoc.eventos.repository.EventoRepository;
import cl.duoc.eventos.service.EventoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Prueba la compra (productor) contra un RabbitMQ real, levantado en Docker solo durante el test. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:compratest")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class CompraTest {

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
    EventoService eventos;

    @Autowired
    EventoRepository repo;

    Long eventoId;

    static JwtRequestPostProcessor cliente() {
        return jwt().jwt(j -> j.subject("cliente-1").claim("name", "Ana Pérez").claim("emails", List.of("ana@correo.cl")))
                .authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"));
    }

    static JwtRequestPostProcessor admin() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    @BeforeEach
    void preparar() {
        rabbitAdmin.initialize();
        rabbitAdmin.purgeQueue(RabbitMQConfig.COLA_COMPRAS);
        repo.deleteAll();
        eventoId = eventos.crear(new EventoRequest("Festival Cloud Native", LocalDateTime.of(2030, 1, 15, 20, 0),
                "Movistar Arena", new BigDecimal("25000"), 3)).getId();
    }

    private org.springframework.test.web.servlet.ResultActions comprar(JwtRequestPostProcessor quien, Object evento, int cantidad)
            throws Exception {
        return mvc.perform(post("/api/eventos/" + evento + "/comprar").with(quien)
                .contentType(MediaType.APPLICATION_JSON).content("{\"cantidad\":" + cantidad + "}"));
    }

    @Test
    void compraDescuentaCuposYQuedaEnLaCola() throws Exception {
        // El cliente compra 2 de 3 entradas -> 202 con el resumen
        comprar(cliente(), eventoId, 2)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.estado").value("EN_COLA"))
                .andExpect(jsonPath("$.eventoNombre").value("Festival Cloud Native"))
                .andExpect(jsonPath("$.cantidad").value(2))
                .andExpect(jsonPath("$.precioUnitario").value(25000))
                .andExpect(jsonPath("$.total").value(50000))
                .andExpect(jsonPath("$.usuarioNombre").value("Ana Pérez"))
                .andExpect(jsonPath("$.cuposRestantes").value(1));
        assertThat(repo.findById(eventoId).map(Evento::getCupos)).contains(1);

        // El mensaje quedó en compras.pendientes con los datos del cliente
        Message m = rabbit.receive(RabbitMQConfig.COLA_COMPRAS, 2000);
        assertThat(m).isNotNull();
        String cuerpo = new String(m.getBody(), StandardCharsets.UTF_8);
        assertThat(cuerpo).contains("\"usuarioId\":\"cliente-1\"", "\"usuarioEmail\":\"ana@correo.cl\"", "\"total\":50000");

        // Pide 2 pero queda 1 -> 409 y los cupos no cambian
        comprar(cliente(), eventoId, 2)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensaje").value(containsString("Entradas agotadas")));
        assertThat(repo.findById(eventoId).map(Evento::getCupos)).contains(1);

        // Compra la última -> 0 cupos ; una más -> 409
        comprar(cliente(), eventoId, 1).andExpect(status().isAccepted()).andExpect(jsonPath("$.cuposRestantes").value(0));
        comprar(cliente(), eventoId, 1).andExpect(status().isConflict());
    }

    @Test
    void validacionesYRoles() throws Exception {
        comprar(admin(), eventoId, 1).andExpect(status().isForbidden());
        mvc.perform(post("/api/eventos/" + eventoId + "/comprar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"cantidad\":1}")).andExpect(status().isUnauthorized());
        comprar(cliente(), eventoId, 0).andExpect(status().isBadRequest());
        comprar(cliente(), eventoId, 11).andExpect(status().isBadRequest());
        comprar(cliente(), 9999, 1).andExpect(status().isNotFound());
        assertThat(repo.findById(eventoId).map(Evento::getCupos)).contains(3);
    }

    @Test
    void siRabbitNoRecibeLaCompraNoSeDescuentanCupos() throws Exception {
        // Se borra la cola: el mensaje no llega a ninguna cola (mandatory) -> 503 y rollback de los cupos
        rabbitAdmin.deleteQueue(RabbitMQConfig.COLA_COMPRAS);
        try {
            comprar(cliente(), eventoId, 2)
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.mensaje").value(containsString("no llegó a ninguna cola")));
            assertThat(repo.findById(eventoId).map(Evento::getCupos)).contains(3);
        } finally {
            rabbitAdmin.initialize();
        }
    }
}
