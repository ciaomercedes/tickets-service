package cl.duoc.tickets.model;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Mensaje consumido desde la cola 1. Se guarda en una tabla distinta de TICKETS. */
@Entity
@Table(name = "tickets_cola")
public class TicketCola {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Identificador único del mensaje: evita guardarlo dos veces. */
    @Column(nullable = false, unique = true, length = 36)
    private String mensajeId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OperacionTicket operacion;

    @Column(nullable = false)
    private Long ticketId;

    @Column(nullable = false)
    private String eventoId;

    private String eventoNombre;
    private LocalDateTime fechaEvento;
    private String lugar;

    @Column(nullable = false)
    private String usuarioId;

    private String usuarioNombre;
    private String asiento;

    @Column(precision = 12, scale = 2)
    private BigDecimal precio;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private EstadoTicket estado;

    private String claveS3;

    private LocalDateTime fechaEnvio;
    private LocalDateTime fechaConsumo;

    // ---------- getters y setters ----------

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getMensajeId() { return mensajeId; }
    public void setMensajeId(String mensajeId) { this.mensajeId = mensajeId; }

    public OperacionTicket getOperacion() { return operacion; }
    public void setOperacion(OperacionTicket operacion) { this.operacion = operacion; }

    public Long getTicketId() { return ticketId; }
    public void setTicketId(Long ticketId) { this.ticketId = ticketId; }

    public String getEventoId() { return eventoId; }
    public void setEventoId(String eventoId) { this.eventoId = eventoId; }

    public String getEventoNombre() { return eventoNombre; }
    public void setEventoNombre(String eventoNombre) { this.eventoNombre = eventoNombre; }

    public LocalDateTime getFechaEvento() { return fechaEvento; }
    public void setFechaEvento(LocalDateTime fechaEvento) { this.fechaEvento = fechaEvento; }

    public String getLugar() { return lugar; }
    public void setLugar(String lugar) { this.lugar = lugar; }

    public String getUsuarioId() { return usuarioId; }
    public void setUsuarioId(String usuarioId) { this.usuarioId = usuarioId; }

    public String getUsuarioNombre() { return usuarioNombre; }
    public void setUsuarioNombre(String usuarioNombre) { this.usuarioNombre = usuarioNombre; }

    public String getAsiento() { return asiento; }
    public void setAsiento(String asiento) { this.asiento = asiento; }

    public BigDecimal getPrecio() { return precio; }
    public void setPrecio(BigDecimal precio) { this.precio = precio; }

    public EstadoTicket getEstado() { return estado; }
    public void setEstado(EstadoTicket estado) { this.estado = estado; }

    public String getClaveS3() { return claveS3; }
    public void setClaveS3(String claveS3) { this.claveS3 = claveS3; }

    public LocalDateTime getFechaEnvio() { return fechaEnvio; }
    public void setFechaEnvio(LocalDateTime fechaEnvio) { this.fechaEnvio = fechaEnvio; }

    public LocalDateTime getFechaConsumo() { return fechaConsumo; }
    public void setFechaConsumo(LocalDateTime fechaConsumo) { this.fechaConsumo = fechaConsumo; }
}