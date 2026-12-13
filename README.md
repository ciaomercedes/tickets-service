# tickets-service — Sistema de Gestión de Reservas de Eventos con Tickets

Microservicio Spring Boot (Java 21) para las actividades sumativas de **Desarrollo Cloud Native** (CDY2204):

- **Semana 3:** tickets en PDF con Amazon EFS y S3, Docker y pipeline CI/CD.
- **Semana 6:** seguridad con JWT (Azure AD B2C), Spring Security y AWS API Gateway.
- **Semana 8:** mensajería asíncrona con dos colas en RabbitMQ y base de datos Oracle Cloud.

## Arquitectura

```
 Postman ─▶ AWS API Gateway ─▶ EC2 (Docker Compose)
            (valida el JWT)     ├─ contenedor tickets-service (Spring Security valida JWT + rol)
                                │     ├─▶ Amazon EFS      PDF temporal
                                │     ├─▶ Amazon S3       {eventoId}/{usuarioId}/ticketNNN.pdf
                                │     ├─▶ Oracle Cloud    tabla TICKETS
                                │     │
                                │     ├── ticket procesado ──▶ COLA 1 ─┐
                                │     ├── ticket con error ──▶ COLA 2  │
                                │     └── POST /api/cola/consumir ◀────┘──▶ Oracle Cloud, tabla TICKETS_COLA
                                │
                                └─ contenedor rabbitmq (cola1.tickets y cola2.errores)

 git push (main) ─▶ GitHub Actions: mvn verify ─▶ docker build ─▶ Docker Hub ─▶ SSH a EC2 ─▶ docker compose up -d
```

| Componente | Uso |
|---|---|
| **RabbitMQ** | Dos colas durables, en un contenedor Docker. |
| **Oracle Cloud** | Tabla `TICKETS` (sistema de tickets) y tabla `TICKETS_COLA` (mensajes consumidos de la cola 1). |
| **Amazon EFS** | Los PDF se generan primero en `/app/efs/tickets/{evento}/{usuario}/`. |
| **Amazon S3** | Copia definitiva de los tickets: `evento123/usuarioX/ticket001.pdf`. |
| **Docker Hub** | Imagen `<usuario>/tickets-service:latest` (y una etiqueta por commit). |
| **GitHub Actions** | Pipeline CI/CD en `.github/workflows/main.yml`. |

## Endpoints REST

| # | Método | Ruta | Rol | Descripción |
|---|---|---|---|---|
| 1 | POST | `/api/tickets` | admin | **Generar tickets** (PDF en EFS + subida automática a S3). Acepta `cantidad` (1-10). |
| 2 | POST | `/api/tickets/{id}/subir` | admin | **Subir ticket a S3** desde el EFS. |
| 2b | POST | `/api/tickets/subir-pendientes` | admin | Sube los tickets que quedaron solo en el EFS. |
| 2c | GET | `/api/tickets/s3?prefijo=evento123/` | admin | Lista los objetos reales del bucket. |
| 3 | GET | `/api/tickets/{id}/descargar` | descarga | **Descargar un ticket** (PDF) desde S3. |
| 3b | GET | `/api/tickets/descargar?eventoId=..&usuarioId=..` | descarga | **Descargar por usuario o evento** (ZIP desde S3). |
| 4 | PUT | `/api/tickets/{id}` | admin | **Modificar detalles**: regenera el PDF y lo actualiza en S3. |
| 5 | DELETE | `/api/tickets/{id}` | admin | **Eliminar ticket**: borra el PDF; queda en el historial como `ELIMINADO`. |
| 6 | GET | `/api/estadisticas/eventos` | admin | **Estadísticas de ventas y reservas** por evento. |
| 6b | GET | `/api/estadisticas/eventos/{eventoId}` | admin | Estadísticas de un evento. |
| 7 | GET | `/api/tickets?eventoId=&usuarioId=&estado=&desde=&hasta=` | admin | **Historial** con filtros combinables (fechas `yyyy-MM-dd`). |
| 7a | GET | `/api/tickets/{id}` | admin | Ver un ticket. |
| 8a | GET | `/api/cola/estado` | admin | Cantidad de mensajes en cada cola. |
| 8b | POST | `/api/cola/consumir?max=10` | admin | **Consume la cola 1 y guarda los mensajes en Oracle** (`TICKETS_COLA`). Máximo 30 por llamada. |
| 8c | GET | `/api/cola/guardados` | admin | Mensajes guardados en `TICKETS_COLA`. |
| 8e | GET | `/api/cola/errores?max=10` | admin | Muestra los mensajes de la cola 2 sin sacarlos. |
| — | GET | `/` y `/actuator/health` | público | Estado del servicio (lo usa el pipeline). |

Ejemplo de cuerpo para generar:

```json
{
  "eventoId": "evento123", "eventoNombre": "Concierto Duoc Rock",
  "fechaEvento": "2027-01-15T20:00:00", "lugar": "Movistar Arena",
  "usuarioId": "usuarioX", "usuarioNombre": "Ana Pérez", "usuarioEmail": "ana@correo.cl",
  "asiento": "A-10", "precio": 25000, "estado": "VENDIDO", "cantidad": 2
}
```

La colección de Postman está en `postman/tickets-service.postman_collection.json`.

## Mensajería asíncrona (Semana 8): RabbitMQ

| Cola | Exchange / clave | Contenido |
|---|---|---|
| `cola1.tickets` | `tickets.exchange` / `ticket.ok` | Cada ticket generado, subido a S3, modificado o eliminado |
| `cola2.errores` | `tickets.errores.exchange` / `ticket.error` | Los mensajes con error, junto con el motivo |

- **Productor** (`ProductorService`): es el único componente que transmite a ambas colas. Espera la confirmación de RabbitMQ y reintenta hasta 3 veces.
- **Consumidor** (`ConsumidorService`): se ejecuta al llamar a `POST /api/cola/consumir`. Solo confirma un mensaje (ack) cuando ya quedó guardado en Oracle.

Un mensaje llega a la **cola 2** cuando:

1. La operación del ticket falla (por ejemplo, modificar un ticket que no existe o un error de S3).
2. La cola 1 no puede recibirlo.
3. El consumidor no puede leerlo o guardarlo (Dead Letter Exchange para los mensajes ilegibles).

Si Oracle no responde, el mensaje **vuelve a la cola 1** y el endpoint responde 503: no es un error del ticket y no se pierde.

## Seguridad: Azure AD B2C + Spring Security

**Entrada pública: AWS API Gateway (HTTP API `tickets-api`)** → `https://x16e9xyafh.execute-api.us-east-1.amazonaws.com`. Todas las rutas usan el autorizador JWT `azure-b2c-jwt` (issuer B2C formato `tfp` + audience = Id. de aplicación) y una única integración HTTP hacia la EC2 (`path` → `$request.path`).

Todas las rutas `/api/**` exigen un **JWT válido emitido por Azure AD B2C** (tenant `sumativa2`, flujo `B2C_1_signupsignin`, app `front-tickets`). Se configura en `config/SecurityConfig.java`:

- **Firma** verificada con las llaves públicas del tenant (`jwks_uri`).
- **Issuer** y **audience** (Id. de aplicación) deben coincidir.
- **Rol** leído desde el claim personalizado `extension_consultaRole`:

| Rol | Permisos |
|---|---|
| `descarga` | Solo los endpoints de descargar tickets |
| `admin` | El resto de los endpoints |

| Caso | Respuesta |
|---|---|
| Sin token o token inválido/vencido | **401 Unauthorized** |
| Token válido pero rol sin permiso | **403 Forbidden** |

Variables opcionales (tienen valores por defecto en `application.yml`): `AZURE_ISSUER`, `AZURE_JWKS_URI`, `AZURE_CLIENT_ID`.

## Configuración en GitHub Actions

**Secrets** (datos sensibles):

| Secret | Descripción |
|---|---|
| `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN` | Cuenta de Docker Hub |
| `EC2_HOST`, `USER_SERVER`, `EC2_SSH_KEY` | Acceso SSH a la EC2 |
| `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN` | Credenciales del Learner Lab (cambian en cada sesión) |
| `DB_URL` | `jdbc:oracle:thin:@` + cadena de conexión TLS de Oracle Cloud |
| `DB_USER`, `DB_PASSWORD` | Usuario de la base de datos |
| `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | Usuario de RabbitMQ (se crea al levantar el contenedor por primera vez) |

**Variables** (configuración no sensible): `AWS_REGION` (`us-east-1`), `S3_BUCKET`, `DOCKER_IMAGE_NAME` (`tickets-service`).

El pipeline escribe estos valores en `~/tickets/.env` de la EC2, que `docker-compose.yml` lee al levantar los contenedores.

## Ejecutar localmente

```bash
docker compose up -d rabbitmq
mvn spring-boot:run
```

Sin las variables de Oracle se usa una base H2 local. Sin credenciales AWS los tickets quedan en `./efs-local` con `subidoS3: false` y pasan a la cola 2.

Los tests (`mvn verify`) simulan S3 en memoria y prueban las colas contra un RabbitMQ real levantado en Docker; si Docker no está disponible, esa parte se omite.
