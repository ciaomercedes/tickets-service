package cl.duoc.tickets.service;

import cl.duoc.tickets.config.RabbitMQConfig;
import cl.duoc.tickets.dto.MensajeTicket;
import cl.duoc.tickets.dto.ResultadoConsumo;
import cl.duoc.tickets.exception.BaseDatosNoDisponibleException;
import cl.duoc.tickets.model.TicketCola;
import cl.duoc.tickets.repository.TicketColaRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.GetResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.data.domain.Sort;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import cl.duoc.tickets.dto.EstadoColas;
import cl.duoc.tickets.dto.MensajeError;
import java.nio.charset.StandardCharsets;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Consumidor: lee los mensajes de la cola 1 y los guarda en la tabla TICKETS_COLA.
 *
 *   - guardado correctamente -> ack, sale de la cola 1
 *   - mensaje con error      -> pasa a la cola 2
 *   - Oracle no responde     -> vuelve a la cola 1, para no perderlo
 */
@Service
public class ConsumidorService {

    private static final Logger log = LoggerFactory.getLogger(ConsumidorService.class);

    private enum Estado { COLA_VACIA, GUARDADO, DUPLICADO, ERROR, SIN_BASE_DATOS }

    private record Resultado(Estado estado, TicketCola guardado) {
        static Resultado de(Estado estado) {
            return new Resultado(estado, null);
        }
    }

    private final RabbitTemplate rabbit;
    private final ProductorService productor;
    private final TicketColaRepository repo;
    private final ObjectMapper json;

    /** Si Oracle no responde, reintenta una vez más antes de devolver el mensaje a la cola. */
    private final RetryTemplate reintentos = RetryTemplate.builder()
            .maxAttempts(2)
            .fixedBackoff(500)
            .retryOn(List.of(TransientDataAccessException.class,
                    DataAccessResourceFailureException.class,
                    CannotCreateTransactionException.class))
            .build();

    public ConsumidorService(RabbitTemplate rabbit, ProductorService productor, TicketColaRepository repo, ObjectMapper json) {
        this.rabbit = rabbit;
        this.productor = productor;
        this.repo = repo;
        this.json = json;
    }

    /** Consume hasta {@code max} mensajes de la cola 1. */
    public ResultadoConsumo consumir(int max) {
        int duplicados = 0;
        int errores = 0;
        List<TicketCola> guardados = new ArrayList<>();

        for (int i = 0; i < max; i++) {
            Resultado r = rabbit.execute(this::procesarSiguiente);
            if (r.estado() == Estado.COLA_VACIA) {
                break;
            }
            switch (r.estado()) {
                case GUARDADO -> guardados.add(r.guardado());
                case DUPLICADO -> duplicados++;
                case ERROR -> errores++;
                default -> throw new BaseDatosNoDisponibleException(
                        "Oracle Cloud no responde. Se alcanzaron a guardar " + guardados.size()
                                + " mensajes; el resto sigue en la cola 1.");
            }
        }
        return new ResultadoConsumo(guardados.size() + duplicados + errores, guardados.size(), duplicados, errores,
                contar(RabbitMQConfig.COLA_1), guardados);
    }

    /** Mensajes ya consumidos y guardados, del más reciente al más antiguo. */
    public List<TicketCola> guardados() {
        return repo.findAll(Sort.by(Sort.Direction.DESC, "id"));
    }

        public EstadoColas estado() {
        return new EstadoColas(
                new EstadoColas.Cola(RabbitMQConfig.COLA_1, contar(RabbitMQConfig.COLA_1)),
                new EstadoColas.Cola(RabbitMQConfig.COLA_2, contar(RabbitMQConfig.COLA_2)));
    }

    /** Muestra los mensajes de la cola 2 sin sacarlos de ella. */
    public List<MensajeError> verErrores(int max) {
        return rabbit.execute(canal -> {
            List<MensajeError> errores = new ArrayList<>();
            long ultimo = 0;
            try {
                for (int i = 0; i < max; i++) {
                    GetResponse respuesta = canal.basicGet(RabbitMQConfig.COLA_2, false);
                    if (respuesta == null) {
                        break;
                    }
                    ultimo = respuesta.getEnvelope().getDeliveryTag();
                    errores.add(leerError(respuesta.getBody()));
                }
            } finally {
                if (ultimo > 0) {
                    canal.basicNack(ultimo, true, true); // devuelve todos los leídos a la cola 2
                }
            }
            return errores;
        });
    }

    private MensajeError leerError(byte[] cuerpo) {
        try {
            MensajeTicket m = json.readValue(cuerpo, MensajeTicket.class);
            return new MensajeError(m.error() != null ? m.error() : "Mensaje incompleto rechazado por el consumidor", m);
        } catch (IOException e) {
            return new MensajeError("Mensaje ilegible rechazado por el consumidor", new String(cuerpo, StandardCharsets.UTF_8));
        }
    }

    // ------------------------------------------------------------------ auxiliares

    private Resultado procesarSiguiente(Channel canal) throws IOException {
        GetResponse respuesta = canal.basicGet(RabbitMQConfig.COLA_1, false);
        if (respuesta == null) {
            return Resultado.de(Estado.COLA_VACIA);
        }
        long tag = respuesta.getEnvelope().getDeliveryTag();

        MensajeTicket mensaje;
        try {
            mensaje = leer(respuesta.getBody());
        } catch (IOException | IllegalArgumentException e) {
            log.warn("Mensaje ilegible en la cola 1, pasa a la cola 2: {}", e.getMessage());
            canal.basicNack(tag, false, false); // sin reencolar: el Dead Letter Exchange lo lleva a la cola 2
            return Resultado.de(Estado.ERROR);
        }

        try {
            TicketCola guardado = reintentos.execute(intento -> guardar(mensaje));
            canal.basicAck(tag, false);
            return guardado == null ? Resultado.de(Estado.DUPLICADO) : new Resultado(Estado.GUARDADO, guardado);
        } catch (TransientDataAccessException | DataAccessResourceFailureException | CannotCreateTransactionException e) {
            log.error("Oracle no responde, el mensaje vuelve a la cola 1", e);
            canal.basicNack(tag, false, true);
            return Resultado.de(Estado.SIN_BASE_DATOS);
        } catch (RuntimeException e) {
            if (productor.enviarError(mensaje, "No se pudo guardar en Oracle: " + e.getMessage())) {
                canal.basicAck(tag, false);
            } else {
                canal.basicNack(tag, false, false);
            }
            return Resultado.de(Estado.ERROR);
        }
    }

    private MensajeTicket leer(byte[] cuerpo) throws IOException {
        MensajeTicket m = json.readValue(cuerpo, MensajeTicket.class);
        if (m == null || m.mensajeId() == null || m.operacion() == null || m.ticketId() == null) {
            throw new IllegalArgumentException("faltan mensajeId, operacion o ticketId");
        }
        return m;
    }

    /** Guarda el mensaje. Devuelve null si ya había sido guardado antes. */
    private TicketCola guardar(MensajeTicket m) {
        if (repo.existsByMensajeId(m.mensajeId())) {
            return null;
        }
        TicketCola t = new TicketCola();
        t.setMensajeId(m.mensajeId());
        t.setOperacion(m.operacion());
        t.setTicketId(m.ticketId());
        t.setEventoId(m.eventoId());
        t.setEventoNombre(m.eventoNombre());
        t.setFechaEvento(m.fechaEvento());
        t.setLugar(m.lugar());
        t.setUsuarioId(m.usuarioId());
        t.setUsuarioNombre(m.usuarioNombre());
        t.setAsiento(m.asiento());
        t.setPrecio(m.precio());
        t.setEstado(m.estado());
        t.setClaveS3(m.claveS3());
        t.setFechaEnvio(m.fechaEnvio());
        t.setFechaConsumo(LocalDateTime.now());
        return repo.save(t);
    }

    private long contar(String cola) {
        Long cantidad = rabbit.execute(canal -> canal.messageCount(cola));
        return cantidad == null ? 0 : cantidad;
    }
}