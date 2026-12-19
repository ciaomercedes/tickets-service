package cl.duoc.tickets.dto;

import cl.duoc.tickets.model.Compra;

import java.util.List;

/** Resultado de consumir la cola compras.pendientes. */
public record ResultadoCompras(
        int leidas,
        int procesadas,
        int duplicadasOmitidas,
        int enviadasAErrores,
        long pendientesEnCola,
        List<Compra> compras
) {
}