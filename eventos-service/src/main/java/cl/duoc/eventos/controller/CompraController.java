package cl.duoc.eventos.controller;

import cl.duoc.eventos.dto.CompraRequest;
import cl.duoc.eventos.dto.ResumenCompra;
import cl.duoc.eventos.service.CompraService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
public class CompraController {

    private final CompraService compras;

    public CompraController(CompraService compras) {
        this.compras = compras;
    }

    /**
     * PRODUCTOR: el cliente elige un evento y la cantidad de entradas.
     * Responde 202 Accepted con el resumen; tickets-service genera los tickets al consumir la cola.
     */
    @PostMapping("/api/eventos/{id}/comprar")
    public ResponseEntity<ResumenCompra> comprar(@PathVariable Long id, @Valid @RequestBody CompraRequest request,
                                                 @AuthenticationPrincipal Jwt usuario) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(compras.comprar(id, request, usuario));
    }
}