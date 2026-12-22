-- ---------------------------------------------------------------------------
-- V5: intentos de pago en línea de una cuota (pasarela de pagos).
--
-- Cada fila es un intento de pagar una cuota por una pasarela externa (por ejemplo Openpay). El id (UUID) viaja a la
-- pasarela como referencia del cobro. La fila registra el avance del cobro; el pago a la cuota solo se aplica cuando
-- la pasarela lo confirma. Como siempre, una migración ya aplicada NUNCA se edita.
-- ---------------------------------------------------------------------------
CREATE TABLE intentos_pago (
    id             UUID           PRIMARY KEY,
    credito_id     UUID           NOT NULL REFERENCES creditos (id),
    -- Mismo tipo que creditos.cliente_id (V1).
    cliente_id     VARCHAR(20)    NOT NULL,
    numero_cuota   INTEGER        NOT NULL,
    valor          NUMERIC(15, 2) NOT NULL,
    -- Nombre de la pasarela que procesa el cobro, por ejemplo 'openpay'.
    pasarela       VARCHAR(30)    NOT NULL,
    estado         VARCHAR(20)    NOT NULL,
    -- Identificador del cobro en la pasarela y URL de su formulario de pago. Son nulos hasta que se crea el cobro
    -- (y siguen nulos si la creación falla).
    transaccion_id VARCHAR(100),
    url_pago       VARCHAR(500),
    -- Motivo del rechazo o del fallo, para soporte; nulo mientras no termine mal.
    motivo         VARCHAR(255),
    creado_en      TIMESTAMPTZ    NOT NULL,
    actualizado_en TIMESTAMPTZ    NOT NULL,
    CONSTRAINT ck_intentos_pago_numero_cuota CHECK (numero_cuota > 0),
    CONSTRAINT ck_intentos_pago_valor CHECK (valor > 0),
    CONSTRAINT ck_intentos_pago_estado CHECK (estado IN ('PENDIENTE', 'APROBADO', 'RECHAZADO', 'FALLIDO'))
);

-- A lo sumo un intento PENDIENTE por cuota: impide que dos clics (o dos pestañas) generen dos cobros para la misma
-- cuota. Es un índice parcial: los intentos ya terminados no cuentan, así que se puede reintentar tras un rechazo.
CREATE UNIQUE INDEX uq_intentos_pago_pendiente ON intentos_pago (credito_id, numero_cuota) WHERE estado = 'PENDIENTE';

-- Un cobro de la pasarela pertenece a un único intento. Parcial porque los intentos sin cobro tienen la columna nula.
CREATE UNIQUE INDEX uq_intentos_pago_transaccion ON intentos_pago (pasarela, transaccion_id)
    WHERE transaccion_id IS NOT NULL;

-- Reconciliación: busca los PENDIENTES más antiguos primero, filtrando por estado y fecha de creación.
CREATE INDEX ix_intentos_pago_pendientes ON intentos_pago (estado, creado_en);
