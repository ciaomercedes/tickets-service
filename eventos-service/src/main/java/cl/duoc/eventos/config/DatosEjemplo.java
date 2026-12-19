package cl.duoc.eventos.config;

import cl.duoc.eventos.dto.EventoRequest;
import cl.duoc.eventos.repository.EventoRepository;
import cl.duoc.eventos.service.EventoService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Carga eventos de ejemplo cuando la tabla está vacía (solo si app.datos-ejemplo=true). */
@Component
@ConditionalOnProperty(name = "app.datos-ejemplo", havingValue = "true")
public class DatosEjemplo implements CommandLineRunner {

    private final EventoRepository repo;
    private final EventoService service;

    public DatosEjemplo(EventoRepository repo, EventoService service) {
        this.repo = repo;
        this.service = service;
    }

    @Override
    public void run(String... args) {
        if (repo.count() > 0) {
            return;
        }
        service.crear(new EventoRequest("Festival Cloud Native", LocalDateTime.of(2027, 1, 15, 20, 0), "Movistar Arena", new BigDecimal("25000"), 100));
        service.crear(new EventoRequest("Concierto Duoc Rock", LocalDateTime.of(2027, 3, 20, 21, 0), "Teatro Caupolicán", new BigDecimal("18000"), 50));
        service.crear(new EventoRequest("Feria Tecnológica", LocalDateTime.of(2027, 5, 8, 10, 0), "Duoc UC Sede Maipú", new BigDecimal("5000"), 5));
    }
}