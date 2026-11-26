\set ON_ERROR_STOP on
\encoding UTF8
BEGIN;
\ir ../../src/main/resources/schema.sql

REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO homeolive_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO homeolive_app;
REVOKE UPDATE, DELETE ON auditoria_empleado, movimiento_inventario FROM homeolive_app;
GRANT USAGE ON ALL SEQUENCES IN SCHEMA public TO homeolive_app;
COMMIT;
