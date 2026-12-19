-- =====================================================================
-- 04_consultas.sql  -  Consultas para verificar el funcionamiento
-- =====================================================================

-- Eventos disponibles y cupos que quedan (lo mismo que muestra GET /api/eventos)
SELECT ID, NOMBRE, FECHA, LUGAR, PRECIO, CUPOS
FROM EVENTOS
WHERE FECHA > SYSTIMESTAMP
ORDER BY FECHA;

-- Compras procesadas desde la cola, con su resumen
SELECT COMPRA_ID, EVENTO_NOMBRE, USUARIO_NOMBRE, CANTIDAD, PRECIO_UNITARIO, TOTAL, ESTADO, TICKET_IDS, FECHA_PROCESAMIENTO
FROM COMPRAS
ORDER BY FECHA_SOLICITUD DESC;

-- Ventas por evento
SELECT EVENTO_NOMBRE, COUNT(*) AS COMPRAS, SUM(CANTIDAD) AS ENTRADAS, SUM(TOTAL) AS RECAUDADO
FROM COMPRAS
WHERE ESTADO = 'PROCESADA'
GROUP BY EVENTO_NOMBRE
ORDER BY RECAUDADO DESC;

-- Tickets generados para cada compra (PDF en EFS y S3)
SELECT T.ID, T.EVENTO_NOMBRE, T.USUARIO_NOMBRE, T.ESTADO, T.CLAVE_S3, T.SUBIDO_S3
FROM TICKETS T
WHERE T.EVENTO_ID LIKE 'evento%'
ORDER BY T.ID DESC;
