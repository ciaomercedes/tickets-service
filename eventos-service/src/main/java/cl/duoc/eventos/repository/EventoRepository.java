package cl.duoc.eventos.repository;

import cl.duoc.eventos.model.Evento;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;

public interface EventoRepository extends JpaRepository<Evento, Long> {

    /** Eventos que aún no ocurren, del más próximo al más lejano. */
    List<Evento> findByFechaAfterOrderByFechaAsc(LocalDateTime fecha);

    List<Evento> findAllByOrderByFechaAsc();

    /**
     * Descuenta los cupos solo si alcanzan, en una sola sentencia UPDATE: así dos compras
     * simultáneas nunca venden la misma entrada. Devuelve 0 si no quedaban cupos suficientes.
     */
    @Modifying
    @Query("UPDATE Evento e SET e.cupos = e.cupos - :cantidad WHERE e.id = :id AND e.cupos >= :cantidad")
    int descontarCupos(Long id, int cantidad);
}