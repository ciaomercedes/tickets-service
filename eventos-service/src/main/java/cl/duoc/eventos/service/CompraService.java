package cl.duoc.eventos.service;

import cl.duoc.eventos.dto.CompraRequest;
import cl.duoc.eventos.dto.MensajeCompra;
import cl.duoc.eventos.dto.ResumenCompra;
import cl.duoc.eventos.exception.CuposAgotadosException;
import cl.duoc.eventos.model.Evento;
import cl.duoc.eventos.repository.EventoRepository;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Compra de entradas: valida el evento, descuenta los cupos y publica la compra en la cola. */
@Service
public class CompraService {

    private final EventoService eventos;
    private final EventoRepository repo;
    private final ProductorCompras productor;

    public CompraService(EventoService eventos, EventoRepository repo, ProductorCompras productor) {
        this.eventos = eventos;
        this.repo = repo;
        this.productor = productor;
    }

    /**
     * Si RabbitMQ no recibe la compra se lanza una excepción y @Transactional deshace
     * el descuento de cupos: nunca se pierden entradas.
     */
    @Transactional
    public ResumenCompra comprar(Long eventoId, CompraRequest request, Jwt usuario) {
        Evento evento = eventos.buscar(eventoId);
        if (evento.getFecha().isBefore(LocalDateTime.now())) {
            throw new IllegalArgumentException("El evento " + evento.getNombre() + " ya ocurrió");
        }
        int cantidad = request.cantidad();
        if (repo.descontarCupos(eventoId, cantidad) == 0) {
            throw new CuposAgotadosException("Entradas agotadas para " + evento.getNombre()
                    + ": disponibles " + evento.getCupos() + ", solicitadas " + cantidad);
        }

        BigDecimal total = evento.getPrecio().multiply(BigDecimal.valueOf(cantidad));
        MensajeCompra mensaje = new MensajeCompra(
                UUID.randomUUID().toString(),
                evento.getId(), evento.getNombre(), evento.getFecha(), evento.getLugar(),
                cantidad, evento.getPrecio(), total,
                usuario.getSubject(), nombre(usuario), email(usuario),
                LocalDateTime.now(), null);
        productor.publicar(mensaje);
        return ResumenCompra.enCola(mensaje, evento.getCupos() - cantidad);
    }

    private static String nombre(Jwt jwt) {
        String nombre = jwt.getClaimAsString("name");
        if (nombre == null || nombre.isBlank()) {
            nombre = jwt.getClaimAsString("given_name");
        }
        return nombre == null || nombre.isBlank() ? "Cliente" : nombre;
    }

    private static String email(Jwt jwt) {
        List<String> emails = jwt.getClaimAsStringList("emails");
        if (emails != null && !emails.isEmpty()) {
            return emails.get(0);
        }
        return jwt.getClaimAsString("email");
    }
}