-- ---------------------------------------------------------------------------
-- V6: el cliente de CrediYa en cada pasarela de pagos (para guardar tarjetas).
--
-- Openpay guarda las tarjetas dentro de un "customer". Se crea uno por cliente de CrediYa, la primera vez que guarda
-- una tarjeta, y esta tabla recuerda su identificador. Las tarjetas NO se copian aquí: se leen de la pasarela cada vez.
-- Como siempre, una migración ya aplicada NUNCA se edita.
-- ---------------------------------------------------------------------------
CREATE TABLE clientes_pasarela (
    -- Mismo tipo que creditos.cliente_id (V1).
    cliente_id          VARCHAR(20)  NOT NULL,
    -- Nombre de la pasarela, por ejemplo 'openpay'.
    pasarela            VARCHAR(30)  NOT NULL,
    -- Identificador del cliente en la pasarela (el customer id de Openpay).
    cliente_pasarela_id VARCHAR(100) NOT NULL,
    creado_en           TIMESTAMPTZ  NOT NULL,
    -- Un cliente tiene a lo sumo una cuenta por pasarela: si dos primeras peticiones compiten, gana la primera.
    CONSTRAINT pk_clientes_pasarela PRIMARY KEY (cliente_id, pasarela),
    -- Una cuenta de la pasarela pertenece a un único cliente de CrediYa.
    CONSTRAINT uq_clientes_pasarela_cuenta UNIQUE (pasarela, cliente_pasarela_id)
);
