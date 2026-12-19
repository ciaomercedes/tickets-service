-- =====================================================================
-- 01_usuario.sql  -  Ejecutar como ADMIN en Oracle Autonomous Database
-- Crea el usuario de la aplicación (los 2 microservicios usan este esquema).
-- Si el usuario TICKETS_APP ya existe (Semana 8), este script no es necesario.
-- Reemplaza <CONTRASEÑA> por una contraseña segura.
-- =====================================================================
CREATE USER TICKETS_APP IDENTIFIED BY "<CONTRASEÑA>";

GRANT CREATE SESSION   TO TICKETS_APP;
GRANT CREATE TABLE     TO TICKETS_APP;
GRANT CREATE SEQUENCE  TO TICKETS_APP;
GRANT CREATE VIEW      TO TICKETS_APP;

ALTER USER TICKETS_APP QUOTA UNLIMITED ON DATA;
