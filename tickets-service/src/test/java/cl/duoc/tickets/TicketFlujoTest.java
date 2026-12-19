package cl.duoc.tickets;

import cl.duoc.tickets.service.ProductorService;
import cl.duoc.tickets.service.S3StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Prueba el flujo completo (generar -> EFS -> S3 -> modificar -> descargar -> eliminar -> estadísticas)
 * reemplazando S3 por un "bucket" en memoria y el productor de RabbitMQ por un mock,
 * para poder correrla sin AWS ni Docker. Las colas se prueban en ColasTest.
 */
@SpringBootTest(properties = {
        "app.efs.path=target/efs-test",
        "spring.datasource.url=jdbc:h2:mem:testdb",
        "app.s3.auto-upload=true",
        "management.health.rabbit.enabled=false"})
@AutoConfigureMockMvc
class TicketFlujoTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    S3StorageService s3;

    @MockitoBean
    ProductorService productor;

    final Map<String, byte[]> bucket = new HashMap<>();

    @BeforeEach
    void bucketEnMemoria() {
        doAnswer(i -> bucket.put(i.getArgument(0), i.getArgument(1))).when(s3).subir(anyString(), any(), anyMap());
        when(s3.descargar(anyString())).thenAnswer(i -> bucket.get((String) i.getArgument(0)));
        doAnswer(i -> bucket.remove((String) i.getArgument(0))).when(s3).eliminar(anyString());
        when(s3.getBucket()).thenReturn("bucket-test");
    }

    @Autowired
    org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter converter;

    /** Token simulado de un usuario con extension_consultaRole = admin. */
    static JwtRequestPostProcessor admin() {
        return jwt().jwt(j -> j.claim("extension_consultaRole", "admin"))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

        /** Token simulado de un cliente (extension_consultaRole = cliente); sub = id del usuario en Azure. */
    static JwtRequestPostProcessor cliente(String usuarioId) {
        return jwt().jwt(j -> j.subject(usuarioId).claim("extension_consultaRole", "cliente"))
                .authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"));
    }

    @Test
    void seguridad() throws Exception {
        // Sin token -> 401
        mvc.perform(get("/api/tickets")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/tickets").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        // Rol cliente: solo puede descargar (404 = pasó la seguridad, pero ese ticket no existe)
        mvc.perform(get("/api/tickets/99/descargar").with(cliente("u1"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/tickets/descargar").param("eventoId", "x").with(cliente("u1"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/tickets").with(cliente("u1"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/estadisticas/eventos").with(cliente("u1"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/cola/consumir").with(cliente("u1"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/tickets").with(cliente("u1")).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/tickets/99").with(cliente("u1"))).andExpect(status().isForbidden());
        // Rol admin: el resto de los endpoints, pero no descargar
        mvc.perform(get("/api/estadisticas/eventos").with(admin())).andExpect(status().isOk());
        mvc.perform(get("/api/tickets/99/descargar").with(admin())).andExpect(status().isForbidden());
        mvc.perform(get("/api/tickets/descargar").param("eventoId", "x").with(admin())).andExpect(status().isForbidden());
        // Token válido pero sin rol -> 403
        mvc.perform(get("/api/tickets").with(jwt())).andExpect(status().isForbidden());
        // Health sigue público (lo usa el pipeline)
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());

        // El claim extension_consultaRole se transforma en ROLE_...
        var token = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("t").header("alg", "none")
                .claim("sub", "u1").claim("extension_consultaRole", "cliente").build();
        assertThat(converter.convert(token).getAuthorities())
                .extracting(Object::toString).containsExactly("ROLE_CLIENTE");
    }

    @Test
    void flujoCompleto() throws Exception {
        String body = """
                {"eventoId":"evento123","eventoNombre":"Concierto Duoc","fechaEvento":"2026-12-10T20:00:00",
                 "lugar":"Movistar Arena","usuarioId":"usuarioX","usuarioNombre":"Ana Pérez",
                 "usuarioEmail":"ana@test.cl","asiento":"A-10","precio":25000,"estado":"VENDIDO","cantidad":2}
                """;
        mvc.perform(post("/api/tickets").with(admin()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].claveS3").value("evento123/usuarioX/ticket001.pdf"))
                .andExpect(jsonPath("$[0].subidoS3").value(true));

        // EFS: el PDF quedó en la carpeta evento/usuario
        Path pdf = Path.of("target/efs-test/tickets/evento123/usuarioX/ticket001.pdf");
        assertThat(Files.exists(pdf)).isTrue();
        assertThat(new String(Files.readAllBytes(pdf), 0, 5)).isEqualTo("%PDF-");
        assertThat(bucket).containsKeys("evento123/usuarioX/ticket001.pdf", "evento123/usuarioX/ticket002.pdf");

        // Modificar: cambia a otro usuario -> se mueve en S3
        mvc.perform(put("/api/tickets/2").with(admin()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuarioId\":\"usuarioY\",\"usuarioNombre\":\"Luis\",\"estado\":\"RESERVADO\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.claveS3").value("evento123/usuarioY/ticket002.pdf"));
        assertThat(bucket).containsKey("evento123/usuarioY/ticket002.pdf").doesNotContainKey("evento123/usuarioX/ticket002.pdf");

        // Descargar uno (solo su dueño) y ZIP con sus tickets del evento
        mvc.perform(get("/api/tickets/1/descargar").with(cliente("usuarioY"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/tickets/1/descargar").with(cliente("usuarioX")))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));
        mvc.perform(get("/api/tickets/descargar").with(cliente("usuarioX")).param("eventoId", "evento123"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("tickets_evento123_usuarioX.zip")));

        // Historial con filtros
        mvc.perform(get("/api/tickets").with(admin()).param("usuarioId", "usuarioY"))
                .andExpect(jsonPath("$.length()").value(1));

        // Estadísticas
        mvc.perform(get("/api/estadisticas/eventos/evento123").with(admin()))
                .andExpect(jsonPath("$.ticketsVendidos").value(1))
                .andExpect(jsonPath("$.ticketsReservados").value(1))
                .andExpect(jsonPath("$.ingresosPorVentas").value(25000));

        // Eliminar
        mvc.perform(delete("/api/tickets/1").with(admin())).andExpect(jsonPath("$.estado").value("ELIMINADO"));
        assertThat(Files.exists(pdf)).isFalse();
        assertThat(bucket).doesNotContainKey("evento123/usuarioX/ticket001.pdf");
        mvc.perform(get("/api/tickets/1/descargar").with(cliente("usuarioX"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/estadisticas/eventos/evento123").with(admin()))
                .andExpect(jsonPath("$.ticketsEliminados").value(1));
    }
}
