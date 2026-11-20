SELECT current_database() AS base, current_user AS rol;
SELECT count(*) AS tablas FROM information_schema.tables
WHERE table_schema = 'public' AND table_type = 'BASE TABLE';
SELECT count(*) AS cuentas FROM usuario;
SELECT count(*) AS pedidos FROM pedido_verificado;
