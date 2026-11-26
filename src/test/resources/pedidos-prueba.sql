-- Pedidos ficticios para las pruebas de historial, reportes y administración.
INSERT INTO cliente (nombre_cliente, telefono_cliente, dni_cliente, ubicacion) VALUES
    ('Cliente de Prueba Lima', '000 000 101', '00000101', 'Lima'),
    ('Cliente de Prueba Provincia', '000 000 102', '00000102', 'Provincia');

INSERT INTO producto (nombre_producto, id_categoria)
SELECT 'Flores de Prueba', id_categoria FROM categoria_producto WHERE nombre_categoria = 'Flores de Bach'
UNION ALL
SELECT 'Spirulina de Prueba', id_categoria FROM categoria_producto WHERE nombre_categoria = 'Spirulina';

INSERT INTO medicina_talonario (id_producto, id_presentacion)
SELECT p.id_producto, cp.id_presentacion
FROM producto p JOIN categoria_presentacion cp USING (id_categoria)
WHERE (cp.presentacion, cp.unidad_medida) IN ((30, 'ml'), (45, 'gr'));

WITH hoy AS (SELECT (CURRENT_TIMESTAMP AT TIME ZONE 'America/Lima')::date AS fecha)
INSERT INTO pedido_verificado (codigo_pedido, codigo_venta, id_cliente, fecha_verificacion, fecha_actualizacion,
                               monto_pago, ubicacion_entrega, tipo_envio, estado)
SELECT datos.pedido, datos.venta, c.id_cliente, datos.fecha, datos.fecha, datos.monto,
       c.ubicacion, datos.envio, datos.estado
FROM hoy CROSS JOIN LATERAL (VALUES
    ('PED-1043', 'VEN-5076', '00000101', date_trunc('month', hoy.fecha::timestamp) - interval '1 day',
     42.00, 'MOTORIZADO', 'ENTREGADO'),
    ('PED-1046', 'VEN-5079', '00000101', hoy.fecha - interval '1 day',
     72.00, 'MOTORIZADO', 'LISTO_PARA_ENVIO'),
    ('PED-1047', 'VEN-5080', '00000102', hoy.fecha::timestamp,
     36.00, 'OLVA', 'LISTO_PARA_ENVIO'),
    ('PED-1048', 'VEN-5081', '00000101', hoy.fecha::timestamp,
     84.00, 'MOTORIZADO', 'EN_PREPARACION')
) AS datos(pedido, venta, dni, fecha, monto, envio, estado)
JOIN cliente c ON c.dni_cliente = datos.dni;

INSERT INTO detalle_pedido (id_pedido, id_medicina_talonario, cantidad, precio_unitario_venta)
SELECT pv.id_pedido, mt.id_medicina_talonario, datos.cantidad, cp.precio_unitario
FROM (VALUES
    ('PED-1043', 'Flores de Prueba', 1),
    ('PED-1046', 'Spirulina de Prueba', 2),
    ('PED-1047', 'Spirulina de Prueba', 1),
    ('PED-1048', 'Flores de Prueba', 2)
) AS datos(pedido, producto, cantidad)
JOIN pedido_verificado pv ON pv.codigo_pedido = datos.pedido
JOIN producto p ON p.nombre_producto = datos.producto
JOIN medicina_talonario mt USING (id_producto)
JOIN categoria_presentacion cp USING (id_presentacion);
