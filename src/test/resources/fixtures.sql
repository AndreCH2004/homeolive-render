-- Catálogo, insumos y cuentas ficticias para la suite.
INSERT INTO categoria_producto (nombre_categoria) VALUES ('Flores de Bach');
INSERT INTO categoria_producto (nombre_categoria) VALUES ('Homeopático');
INSERT INTO categoria_producto (nombre_categoria) VALUES ('Spirulina');
INSERT INTO categoria_producto (nombre_categoria) VALUES ('Omega 3');

INSERT INTO categoria_presentacion (id_categoria, presentacion, unidad_medida, precio_unitario)
SELECT id_categoria, 30, 'ml', 42.00 FROM categoria_producto WHERE nombre_categoria = 'Flores de Bach';
INSERT INTO categoria_presentacion (id_categoria, presentacion, unidad_medida, precio_unitario)
SELECT id_categoria, 60, 'ml', 58.00 FROM categoria_producto WHERE nombre_categoria = 'Homeopático';
INSERT INTO categoria_presentacion (id_categoria, presentacion, unidad_medida, precio_unitario)
SELECT id_categoria, 120, 'ml', 85.00 FROM categoria_producto WHERE nombre_categoria = 'Homeopático';
INSERT INTO categoria_presentacion (id_categoria, presentacion, unidad_medida, precio_unitario)
SELECT id_categoria, 45, 'gr', 36.00 FROM categoria_producto WHERE nombre_categoria = 'Spirulina';
INSERT INTO categoria_presentacion (id_categoria, presentacion, unidad_medida, precio_unitario)
SELECT id_categoria, 60, 'cápsulas', 49.00 FROM categoria_producto WHERE nombre_categoria = 'Spirulina';
INSERT INTO categoria_presentacion (id_categoria, presentacion, unidad_medida, precio_unitario)
SELECT id_categoria, 60, 'cápsulas', 49.00 FROM categoria_producto WHERE nombre_categoria = 'Omega 3';

INSERT INTO empleado (nombre_empleado, dni_empleado, cargo, telefono_empleado) VALUES ('Vendedora de Prueba',  '00000001', 'vendedor',             '000 000 001');
INSERT INTO empleado (nombre_empleado, dni_empleado, cargo, telefono_empleado) VALUES ('Finanzas de Prueba',   '00000002', 'agente_finanzas',      '000 000 002');
INSERT INTO empleado (nombre_empleado, dni_empleado, cargo, telefono_empleado) VALUES ('Química de Prueba',  '00000003', 'quimico_farmaceutico', '000 000 003');
INSERT INTO empleado (nombre_empleado, dni_empleado, cargo, telefono_empleado) VALUES ('Gestor de Prueba', '00000004', 'gestor_envios',        '000 000 004');
INSERT INTO empleado (nombre_empleado, dni_empleado, cargo, telefono_empleado) VALUES ('Administradora de Prueba', '00000005', 'administracion',      '000 000 005');

-- Solo se controlan los materiales medibles por unidades; cinta, papel burbuja y papel film no se controlan.
INSERT INTO insumo_empaquetado (nombre, stock, unidad) VALUES ('Caja de prueba', 200, 'unds.');
INSERT INTO insumo_empaquetado (nombre, stock, unidad) VALUES ('Etiqueta de prueba', 500, 'unds.');

INSERT INTO usuario (username, password, rol_sistema, correo_user, id_empleado)
SELECT cuentas.usuario, current_setting('homeolive.pruebas.hash'), cuentas.rol,
       cuentas.usuario || '@example.test', e.id_empleado
FROM (VALUES
    ('vendedor', 'vendedor', '00000001'),
    ('finanzas', 'agente_finanzas', '00000002'),
    ('quimico', 'quimico_farmaceutico', '00000003'),
    ('gestor', 'gestor_envios', '00000004'),
    ('admin', 'administrador', '00000005')
) AS cuentas(usuario, rol, dni)
JOIN empleado e ON e.dni_empleado = cuentas.dni
ORDER BY e.id_empleado;
