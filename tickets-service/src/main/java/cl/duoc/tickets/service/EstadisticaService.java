package cl.duoc.tickets.service;

import cl.duoc.tickets.dto.EstadisticaEvento;
import cl.duoc.tickets.exception.RecursoNoEncontradoException;
import cl.duoc.tickets.repository.TicketRepository;
import org.springframework.stereotype.Service;

import java.util.List;

/** Estadísticas de ventas y reservas por evento (calculadas en la base de datos). */
@Service
public class EstadisticaService {

    private final TicketRepository repo;

    public EstadisticaService(TicketRepository repo) {
        this.repo = repo;
    }

    public List<EstadisticaEvento> porEvento() {
        return repo.estadisticas(null);
    }

    public EstadisticaEvento deEvento(String eventoId) {
        return repo.estadisticas(eventoId).stream().findFirst()
                .orElseThrow(() -> new RecursoNoEncontradoException("No hay tickets para el evento " + eventoId));
    }
}