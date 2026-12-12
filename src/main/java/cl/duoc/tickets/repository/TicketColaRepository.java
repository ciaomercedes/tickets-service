package cl.duoc.tickets.repository;

import cl.duoc.tickets.model.TicketCola;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketColaRepository extends JpaRepository<TicketCola, Long> {

    boolean existsByMensajeId(String mensajeId);
}