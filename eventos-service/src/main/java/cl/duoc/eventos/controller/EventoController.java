package cl.duoc.eventos.controller;

import cl.duoc.eventos.dto.EventoRequest;
import cl.duoc.eventos.model.Evento;
import cl.duoc.eventos.service.EventoService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/eventos")
public class EventoController {

    private final EventoService service;

    public EventoController(EventoService service) {
        this.service = service;
    }

    /** Eventos disponibles (con ?todos=true incluye los que ya pasaron). */
    @GetMapping
    public List<Evento> listar(@RequestParam(defaultValue = "false") boolean todos) {
        return service.listar(todos);
    }

    @GetMapping("/{id}")
    public Evento obtener(@PathVariable Long id) {
        return service.buscar(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Evento crear(@Valid @RequestBody EventoRequest request) {
        return service.crear(request);
    }

    @PutMapping("/{id}")
    public Evento modificar(@PathVariable Long id, @Valid @RequestBody EventoRequest request) {
        return service.modificar(id, request);
    }

    @DeleteMapping("/{id}")
    public Evento eliminar(@PathVariable Long id) {
        return service.eliminar(id);
    }
}