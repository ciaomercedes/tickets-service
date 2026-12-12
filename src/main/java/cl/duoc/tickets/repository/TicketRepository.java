package cl.duoc.tickets.repository;

import cl.duoc.tickets.model.EstadoTicket;
import cl.duoc.tickets.model.Ticket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import cl.duoc.tickets.dto.EstadisticaEvento;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface TicketRepository extends JpaRepository<Ticket, Long>, JpaSpecificationExecutor<Ticket> {

    /**
     * Estadísticas por evento, calculadas por la base de datos.
     * Con eventoId = null devuelve todos los eventos.
     */
    @Query("""
            select new cl.duoc.tickets.dto.EstadisticaEvento(
                t.eventoId,
                max(t.eventoNombre),
                sum(case when t.estado <> EstadoTicket.ELIMINADO then 1L else 0L end),
                sum(case when t.estado = EstadoTicket.RESERVADO then 1L else 0L end),
                sum(case when t.estado = EstadoTicket.VENDIDO then 1L else 0L end),
                sum(case when t.estado = EstadoTicket.ELIMINADO then 1L else 0L end),
                count(distinct case when t.estado <> EstadoTicket.ELIMINADO then t.usuarioId end),
                sum(case when t.estado = EstadoTicket.VENDIDO then t.precio else 0bd end),
                sum(case when t.estado = EstadoTicket.RESERVADO then t.precio else 0bd end))
            from Ticket t
            where :eventoId is null or t.eventoId = :eventoId
            group by t.eventoId
            order by sum(case when t.estado = EstadoTicket.VENDIDO then t.precio else 0bd end) desc
            """)
    List<EstadisticaEvento> estadisticas(@Param("eventoId") String eventoId);

    List<Ticket> findByEstadoNot(EstadoTicket estado);
}
