package cl.duoc.eventos.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Lo que envía el cliente al comprar: cuántas entradas quiere del evento. */
public record CompraRequest(
        @NotNull @Min(1) @Max(10) Integer cantidad
) {
}