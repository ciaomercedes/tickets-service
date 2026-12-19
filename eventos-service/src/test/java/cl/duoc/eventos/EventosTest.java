package cl.duoc.eventos;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:eventostest",
        "management.health.rabbit.enabled=false"})
@AutoConfigureMockMvc
class EventosTest {

    @Autowired
    MockMvc mvc;

    static JwtRequestPostProcessor admin() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    static JwtRequestPostProcessor cliente() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"));
    }

    static final String EVENTO = """
            {"nombre":"Festival Cloud Native","fecha":"2030-01-15T20:00:00","lugar":"Movistar Arena","precio":25000, "cupos":100}
            """;

    @Test
    void crudDeEventosConRoles() throws Exception {
        // Sin token -> 401 ; cliente no puede crear -> 403
        mvc.perform(get("/api/eventos")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/eventos").with(cliente()).contentType(MediaType.APPLICATION_JSON).content(EVENTO))
                .andExpect(status().isForbidden());

        // Admin crea el evento
        String json = mvc.perform(post("/api/eventos").with(admin()).contentType(MediaType.APPLICATION_JSON).content(EVENTO))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.precio").value(25000))
                .andReturn().getResponse().getContentAsString();
        String id = json.replaceAll(".*\"id\":(\\d+).*", "$1");

        // Cliente lo ve en el listado y por id
        mvc.perform(get("/api/eventos").with(cliente()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].nombre").value("Festival Cloud Native"));
        mvc.perform(get("/api/eventos/" + id).with(cliente())).andExpect(status().isOk());

        // Validaciones: fecha pasada y precio negativo -> 400
        mvc.perform(post("/api/eventos").with(admin()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"X\",\"fecha\":\"2020-01-01T10:00:00\",\"lugar\":\"Y\",\"precio\":-1,\"cupos\":5}"))
                .andExpect(status().isBadRequest());

        // Modificar y eliminar (admin); un evento que no existe -> 404
        mvc.perform(put("/api/eventos/" + id).with(admin()).contentType(MediaType.APPLICATION_JSON)
                        .content(EVENTO.replace("25000", "30000")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.precio").value(30000));
        mvc.perform(delete("/api/eventos/" + id).with(cliente())).andExpect(status().isForbidden());
        mvc.perform(delete("/api/eventos/" + id).with(admin())).andExpect(status().isOk());
        mvc.perform(get("/api/eventos/" + id).with(cliente())).andExpect(status().isNotFound());

        // Health público
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}