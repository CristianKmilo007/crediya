-- ---------------------------------------------------------------------------
-- V2: historial de movimientos de cada crédito (el desembolso y cada pago).
-- ---------------------------------------------------------------------------
CREATE TABLE movimientos (
    id            UUID           PRIMARY KEY,
    credito_id    UUID           NOT NULL REFERENCES creditos (id),
    tipo          VARCHAR(20)    NOT NULL,
    valor         NUMERIC(15, 2) NOT NULL,
    -- Saldo pendiente del crédito justo después del movimiento.
    saldo_despues NUMERIC(15, 2) NOT NULL,
    ocurrido_en   TIMESTAMPTZ    NOT NULL,
    -- Número de la cuota pagada; nulo en el desembolso.
    numero_cuota  INTEGER,
    CONSTRAINT ck_movimientos_tipo CHECK (tipo IN ('DESEMBOLSO', 'PAGO'))
);

-- Índice de la paginación por cursor (keyset):
--   WHERE credito_id = ? AND ocurrido_en < ? ORDER BY ocurrido_en DESC, id DESC LIMIT ?
-- Tiene exactamente las columnas del filtro y del orden, así que PostgreSQL va directo al punto de partida del
-- cursor y lee solo las filas de la página, sin ordenar ni descartar las anteriores (a diferencia de OFFSET).
CREATE INDEX ix_movimientos_credito_fecha ON movimientos (credito_id, ocurrido_en DESC, id DESC);
