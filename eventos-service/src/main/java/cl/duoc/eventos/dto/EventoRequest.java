package cl.duoc.eventos.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Datos para crear o modificar un evento. */
public record EventoRequest(
        @NotBlank @Size(max = 150) String nombre,
        @NotNull @Future(message = "debe ser una fecha futura") LocalDateTime fecha,
        @NotBlank @Size(max = 150) String lugar,
        @NotNull @Positive BigDecimal precio,
        /** Entradas disponibles para la venta. */
        @NotNull @PositiveOrZero Integer cupos
) {
}