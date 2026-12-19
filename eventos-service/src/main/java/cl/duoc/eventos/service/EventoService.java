package cl.duoc.eventos.service;

import cl.duoc.eventos.dto.EventoRequest;
import cl.duoc.eventos.exception.RecursoNoEncontradoException;
import cl.duoc.eventos.model.Evento;
import cl.duoc.eventos.repository.EventoRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class EventoService {

    private final EventoRepository repo;

    public EventoService(EventoRepository repo) {
        this.repo = repo;
    }

    /** Lista los eventos. Por defecto solo los disponibles (fecha futura). */
    public List<Evento> listar(boolean todos) {
        return todos ? repo.findAllByOrderByFechaAsc() : repo.findByFechaAfterOrderByFechaAsc(LocalDateTime.now());
    }

    public Evento buscar(Long id) {
        return repo.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe el evento " + id));
    }

    @Transactional
    public Evento crear(EventoRequest r) {
        Evento e = new Evento();
        copiar(r, e);
        e.setFechaCreacion(LocalDateTime.now());
        return repo.save(e);
    }

    @Transactional
    public Evento modificar(Long id, EventoRequest r) {
        Evento e = buscar(id);
        copiar(r, e);
        return repo.save(e);
    }

    @Transactional
    public Evento eliminar(Long id) {
        Evento e = buscar(id);
        repo.delete(e);
        return e;
    }

    private static void copiar(EventoRequest r, Evento e) {
        e.setNombre(r.nombre().trim());
        e.setFecha(r.fecha());
        e.setLugar(r.lugar().trim());
        e.setPrecio(r.precio());
        e.setCupos(r.cupos());
    }
}