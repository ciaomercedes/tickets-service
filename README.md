# Plataforma de venta de entradas para eventos

Evaluación Final Transversal de **Desarrollo Cloud Native** (CDY2204), Mercedes Malandrino.

El administrador publica eventos con su nombre, fecha, lugar, precio y cupos. El cliente elige un evento y la cantidad de entradas, y recibe un resumen con el precio unitario y el total. La compra queda en una cola de RabbitMQ; al procesarla se generan los tickets en PDF.

## Arquitectura

```
 Postman ──login──▶ Azure AD B2C (entrega el JWT con el rol)
    │
    ▼
 AWS API Gateway (valida el JWT)
    ├─▶ EC2 :8082  eventos-service ── PRODUCTOR ──▶ RabbitMQ (compras.pendientes)
    │                └─▶ Oracle Cloud: EVENTOS            │
    │                                                     ▼
    └─▶ EC2 :8080  tickets-service ◀───────────── CONSUMIDOR
                     ├─▶ Amazon EFS    PDF generado
                     ├─▶ Amazon S3     evento4/{usuario}/ticketNNN.pdf
                     └─▶ Oracle Cloud: COMPRAS, TICKETS, TICKETS_COLA

 git push (main) ─▶ GitHub Actions: tests ─▶ Docker Hub ─▶ EC2 (docker compose up -d)
```

| Carpeta | Contenido |
|---|---|
| `eventos-service/` | Catálogo de eventos, cupos y compra de entradas. Productor de la cola. |
| `tickets-service/` | Consumidor de la cola. Genera los tickets en PDF y los guarda en EFS y S3. |
| `sql/` | Scripts de Oracle: usuario, tablas, datos de ejemplo y consultas. |
| `postman/` | Colecciones de Postman. |
| `docker-compose.yml` | RabbitMQ y los dos microservicios en la EC2. |
| `.github/workflows/main.yml` | Pipeline de CI/CD. |

## Endpoints de la EFT

Entrada pública: `https://x16e9xyafh.execute-api.us-east-1.amazonaws.com`

| Método | Ruta | Rol | Descripción |
|---|---|---|---|
| GET | `/api/eventos` | cliente, admin | Eventos disponibles (`?todos=true` incluye los pasados) |
| GET | `/api/eventos/{id}` | cliente, admin | Ver un evento |
| POST | `/api/eventos` | admin | Agregar un evento |
| PUT | `/api/eventos/{id}` | admin | Modificar un evento |
| DELETE | `/api/eventos/{id}` | admin | Eliminar un evento |
| POST | `/api/eventos/{id}/comprar` | cliente | **Productor:** comprar de 1 a 10 entradas |
| POST | `/api/compras/procesar?max=10` | admin | **Consumidor:** procesar las compras y generar los tickets |
| GET | `/api/compras` | cliente, admin | El cliente ve sus compras y el admin todas |
| GET | `/api/compras/{compraId}` | cliente, admin | Detalle de una compra |
| GET | `/api/compras/cola/estado` | admin | Cantidad de mensajes en cada cola |
| GET | `/api/compras/cola/errores` | admin | Ver las compras con error |
| GET | `/api/tickets/{id}/descargar` | cliente | Descargar un ticket propio en PDF, desde S3 |
| GET | `/api/tickets/descargar` | cliente | Descargar todos los tickets propios en un ZIP |

Los demás endpoints de `/api/tickets`, `/api/estadisticas` y `/api/cola` requieren el rol `admin`.

Ejemplo de compra:

```json
POST /api/eventos/4/comprar
{ "cantidad": 2 }
```

Respuestas de la compra: **202** con el resumen, **409** si no quedan cupos suficientes, **404** si el evento no existe, **400** si la cantidad no es válida y **503** si RabbitMQ no está disponible (los cupos se devuelven).

## Colas en RabbitMQ

| Cola | Contenido |
|---|---|
| `compras.pendientes` | Compras esperando ser procesadas |
| `compras.errores` | Compras que no se pudieron procesar, con el motivo |
| `cola1.tickets`, `cola2.errores` | Operaciones sobre tickets y sus errores |

- El productor espera la confirmación de RabbitMQ antes de responder al cliente.
- El consumidor confirma el mensaje solo cuando la compra ya quedó guardada en Oracle.
- Una compra repetida no genera tickets dos veces.
- Si Oracle no responde, la compra vuelve a la cola.
- Los mensajes ilegibles pasan a `compras.errores` mediante un Dead Letter Exchange.

## Seguridad

Azure AD B2C (tenant `sumativa2`, flujo `B2C_1_signupsignin`) autentica a los usuarios y emite el JWT. API Gateway valida el token y Spring Security vuelve a validar firma, issuer, audience y rol (claim `extension_consultaRole`).

| Caso | Respuesta |
|---|---|
| Sin token, o token inválido o vencido | **401 Unauthorized** |
| Token válido, pero sin el rol necesario | **403 Forbidden** |

## Despliegue

Cada push a `main` ejecuta el pipeline: compila y prueba los dos servicios, publica sus imágenes en Docker Hub, los levanta en la EC2 y verifica `/actuator/health` en los puertos 8080 y 8082.

**Secrets:** `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `EC2_HOST`, `USER_SERVER`, `EC2_SSH_KEY`, `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN`, `DB_URL`, `DB_USER`, `DB_PASSWORD`, `RABBITMQ_USER`, `RABBITMQ_PASSWORD`.

**Variables:** `AWS_REGION`, `S3_BUCKET`.

## Ejecutar en el PC

```bash
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d --build
```

Usa bases H2 y una carpeta local en lugar de Oracle y EFS. Las pruebas se ejecutan con `mvn verify`; las de colas necesitan Docker.
