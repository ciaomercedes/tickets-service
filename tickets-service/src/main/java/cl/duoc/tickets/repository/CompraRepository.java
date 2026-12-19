package cl.duoc.tickets.repository;

import cl.duoc.tickets.model.Compra;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CompraRepository extends JpaRepository<Compra, String> {

    List<Compra> findByUsuarioIdOrderByFechaSolicitudDesc(String usuarioId);

    List<Compra> findAllByOrderByFechaSolicitudDesc();
}