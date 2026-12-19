package cl.duoc.tickets.service;

import cl.duoc.tickets.config.RabbitMQConfig;
import cl.duoc.tickets.dto.EstadoColas;
import cl.duoc.tickets.dto.MensajeCompra;
import cl.duoc.tickets.dto.MensajeError;
import cl.duoc.tickets.dto.ResultadoCompras;
import cl.duoc.tickets.dto.TicketRequest;
import cl.duoc.tickets.exception.BaseDatosNoDisponibleException;
import cl.duoc.tickets.exception.RecursoNoEncontradoException;
import cl.duoc.tickets.model.Compra;
import cl.duoc.tickets.model.EstadoCompra;
import cl.duoc.tickets.model.EstadoTicket;
import cl.duoc.tickets.model.Ticket;
import cl.duoc.tickets.repository.CompraRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.GetResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * CONSUMIDOR de compras: lee la cola compras.pendientes (la llena eventos-service), genera los
 * tickets en PDF (EFS + S3) y guarda la compra en la tabla COMPRAS de Oracle.
 *
 *   - procesada correctamente -> ack, sale de la cola
 *   - datos inválidos         -> pasa a compras.errores con el motivo
 *   - mensaje ilegible        -> rechazado: el Dead Letter Exchange lo lleva a compras.errores
 *   - Oracle no responde      -> vuelve a la cola, para no perder la compra (503)
 */
@Service
public class ConsumidorCompras {

    private static final Logger log = LoggerFactory.getLogger(ConsumidorCompras.class);

    private enum Estado { COLA_VACIA, PROCESADA, DUPLICADA, ERROR, SIN_BASE_DATOS }

    private record Resultado(Estado estado, Compra compra) {
        static Resultado de(Estado estado) {
            return new Resultado(estado, null);
        }
    }

    private final RabbitTemplate rabbit;
    private final TicketOperacionService tickets;
    private final ProductorService productor;
    private final CompraRepository compras;
    private final ObjectMapper json;

    public ConsumidorCompras(RabbitTemplate rabbit, TicketOperacionService tickets, ProductorService productor,
                             CompraRepository compras, ObjectMapper json) {
        this.rabbit = rabbit;
        this.tickets = tickets;
        this.productor = productor;
        this.compras = compras;
        this.json = json;
    }

    /** Procesa hasta {@code max} compras de la cola. */
    public ResultadoCompras procesar(int max) {
        int procesadas = 0, duplicadas = 0, errores = 0;
        List<Compra> resultado = new ArrayList<>();

        for (int i = 0; i < max; i++) {
            Resultado r = rabbit.execute(this::procesarSiguiente);
            if (r.estado() == Estado.COLA_VACIA) {
                break;
            }
            switch (r.estado()) {
                case PROCESADA -> procesadas++;
                case DUPLICADA -> duplicadas++;
                case ERROR -> errores++;
                default -> throw new BaseDatosNoDisponibleException("Oracle Cloud no responde. Se alcanzaron a procesar "
                        + procesadas + " compras; el resto sigue en la cola " + RabbitMQConfig.COLA_COMPRAS + ".");
            }
            if (r.compra() != null) {
                resultado.add(r.compra());
            }
        }
        return new ResultadoCompras(procesadas + duplicadas + errores, procesadas, duplicadas, errores,
                contar(RabbitMQConfig.COLA_COMPRAS), resultado);
    }

    /** El cliente ve sus compras; el admin ve todas. */
    public List<Compra> listar(String usuarioId, boolean esAdmin) {
        return esAdmin ? compras.findAllByOrderByFechaSolicitudDesc()
                : compras.findByUsuarioIdOrderByFechaSolicitudDesc(usuarioId);
    }

    public Compra buscar(String compraId, String usuarioId, boolean esAdmin) {
        Compra c = compras.findById(compraId).orElse(null);
        if (c == null || (!esAdmin && !c.getUsuarioId().equals(usuarioId))) {
            // No se revela si la compra de otra persona existe
            throw new RecursoNoEncontradoException("La compra " + compraId
                    + " no existe o aún está en la cola esperando ser procesada");
        }
        return c;
    }

    public EstadoColas estado() {
        return new EstadoColas(
                new EstadoColas.Cola(RabbitMQConfig.COLA_COMPRAS, contar(RabbitMQConfig.COLA_COMPRAS)),
                new EstadoColas.Cola(RabbitMQConfig.COLA_COMPRAS_ERRORES, contar(RabbitMQConfig.COLA_COMPRAS_ERRORES)));
    }

    /** Muestra las compras de la cola de errores sin sacarlas de ella. */
    public List<MensajeError> verErrores(int max) {
        return rabbit.execute(canal -> {
            List<MensajeError> lista = new ArrayList<>();
            long ultimo = 0;
            try {
                for (int i = 0; i < max; i++) {
                    GetResponse r = canal.basicGet(RabbitMQConfig.COLA_COMPRAS_ERRORES, false);
                    if (r == null) {
                        break;
                    }
                    ultimo = r.getEnvelope().getDeliveryTag();
                    lista.add(leerError(r.getBody()));
                }
            } finally {
                if (ultimo > 0) {
                    canal.basicNack(ultimo, true, true); // las devuelve todas a la cola de errores
                }
            }
            return lista;
        });
    }

    // ------------------------------------------------------------------ auxiliares

    private Resultado procesarSiguiente(Channel canal) throws IOException {
        GetResponse respuesta = canal.basicGet(RabbitMQConfig.COLA_COMPRAS, false);
        if (respuesta == null) {
            return Resultado.de(Estado.COLA_VACIA);
        }
        long tag = respuesta.getEnvelope().getDeliveryTag();

        MensajeCompra compra;
        try {
            compra = leer(respuesta.getBody());
        } catch (IOException | IllegalArgumentException e) {
            log.warn("Mensaje ilegible en la cola de compras, pasa a la cola de errores: {}", e.getMessage());
            canal.basicNack(tag, false, false); // sin reencolar: el Dead Letter Exchange lo lleva a compras.errores
            return Resultado.de(Estado.ERROR);
        }

        try {
            if (compras.existsById(compra.compraId())) {
                canal.basicAck(tag, false); // ya se había procesado: no se generan tickets dos veces
                return Resultado.de(Estado.DUPLICADA);
            }
            List<Ticket> generados = tickets.generar(ticketsDe(compra));
            Compra guardada = compras.save(nuevaCompra(compra, EstadoCompra.PROCESADA, generados, null));
            canal.basicAck(tag, false);
            return new Resultado(Estado.PROCESADA, guardada);
        } catch (TransientDataAccessException | DataAccessResourceFailureException | CannotCreateTransactionException e) {
            log.error("Oracle no responde, la compra {} vuelve a la cola", compra.compraId(), e);
            canal.basicNack(tag, false, true);
            return Resultado.de(Estado.SIN_BASE_DATOS);
        } catch (RuntimeException e) {
            String motivo = "No se pudieron generar los tickets: " + e.getMessage();
            if (productor.enviarErrorCompra(compra, motivo)) {
                canal.basicAck(tag, false);
            } else {
                canal.basicNack(tag, false, false); // Dead Letter Exchange
            }
            return new Resultado(Estado.ERROR, registrarError(compra, motivo));
        }
    }

    /** La compra se convierte en la solicitud de tickets VENDIDOS para el cliente. */
    private static TicketRequest ticketsDe(MensajeCompra c) {
        return new TicketRequest("evento" + c.eventoId(), c.eventoNombre(), c.fechaEvento(), c.lugar(),
                c.usuarioId(), c.usuarioNombre(), c.usuarioEmail(), null,
                c.precioUnitario(), EstadoTicket.VENDIDO, c.cantidad());
    }

    private Compra registrarError(MensajeCompra compra, String motivo) {
        try {
            return compras.save(nuevaCompra(compra, EstadoCompra.ERROR, List.of(), motivo));
        } catch (RuntimeException e) {
            log.error("No se pudo registrar el error de la compra {} en Oracle", compra.compraId(), e);
            return null;
        }
    }

    private MensajeCompra leer(byte[] cuerpo) throws IOException {
        MensajeCompra m = json.readValue(cuerpo, MensajeCompra.class);
        if (m == null || m.compraId() == null || m.eventoId() == null || m.usuarioId() == null
                || m.precioUnitario() == null || m.cantidad() < 1 || m.cantidad() > 10) {
            throw new IllegalArgumentException("faltan datos de la compra o la cantidad no está entre 1 y 10");
        }
        return m;
    }

    private MensajeError leerError(byte[] cuerpo) {
        try {
            MensajeCompra m = json.readValue(cuerpo, MensajeCompra.class);
            return new MensajeError(m.error() != null ? m.error() : "Mensaje rechazado por el consumidor", m);
        } catch (IOException e) {
            return new MensajeError("Mensaje ilegible rechazado por el consumidor", new String(cuerpo, StandardCharsets.UTF_8));
        }
    }

    private static Compra nuevaCompra(MensajeCompra m, EstadoCompra estado, List<Ticket> generados, String detalle) {
        Compra c = new Compra();
        c.setCompraId(m.compraId());
        c.setEventoId(m.eventoId());
        c.setEventoNombre(m.eventoNombre());
        c.setFechaEvento(m.fechaEvento());
        c.setLugar(m.lugar());
        c.setCantidad(m.cantidad());
        c.setPrecioUnitario(m.precioUnitario());
        c.setTotal(m.total());
        c.setUsuarioId(m.usuarioId());
        c.setUsuarioNombre(m.usuarioNombre());
        c.setUsuarioEmail(m.usuarioEmail());
        c.setEstado(estado);
        c.setTicketIds(generados.stream().map(t -> t.getId().toString()).collect(Collectors.joining(",")));
        c.setDetalle(detalle == null ? null : detalle.substring(0, Math.min(detalle.length(), 500)));
        c.setFechaSolicitud(m.fechaSolicitud());
        c.setFechaProcesamiento(LocalDateTime.now());
        return c;
    }

    private long contar(String cola) {
        Long cantidad = rabbit.execute(canal -> canal.messageCount(cola));
        return cantidad == null ? 0 : cantidad;
    }
}