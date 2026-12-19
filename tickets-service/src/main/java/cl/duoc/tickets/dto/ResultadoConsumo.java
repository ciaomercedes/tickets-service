package cl.duoc.tickets.dto;

import cl.duoc.tickets.model.TicketCola;

import java.util.List;

/** Resultado de consumir la cola 1. */
public record ResultadoConsumo(
        int leidos,
        int guardadosEnOracle,
        int duplicadosOmitidos,
        int enviadosACola2,
        long pendientesEnCola1,
        List<TicketCola> guardados
) {
}