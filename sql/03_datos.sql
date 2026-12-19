-- =====================================================================
-- 03_datos.sql  -  Ejecutar conectado como TICKETS_APP
-- Eventos de ejemplo para la demostración (también se pueden agregar
-- con el rol admin: POST /api/eventos).
-- La Feria Tecnológica tiene pocos cupos para mostrar el 409 "Entradas agotadas".
-- =====================================================================
INSERT INTO EVENTOS (NOMBRE, FECHA, LUGAR, PRECIO, CUPOS, FECHA_CREACION)
VALUES ('Festival Cloud Native', TIMESTAMP '2027-01-15 20:00:00', 'Movistar Arena', 25000, 100, SYSTIMESTAMP);

INSERT INTO EVENTOS (NOMBRE, FECHA, LUGAR, PRECIO, CUPOS, FECHA_CREACION)
VALUES ('Concierto Duoc Rock', TIMESTAMP '2027-03-20 21:00:00', 'Teatro Caupolicán', 18000, 50, SYSTIMESTAMP);

INSERT INTO EVENTOS (NOMBRE, FECHA, LUGAR, PRECIO, CUPOS, FECHA_CREACION)
VALUES ('Feria Tecnológica', TIMESTAMP '2027-05-08 10:00:00', 'Duoc UC Sede Maipú', 5000, 5, SYSTIMESTAMP);

COMMIT;
