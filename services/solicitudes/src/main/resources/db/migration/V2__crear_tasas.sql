-- ---------------------------------------------------------------------------
-- V2: tabla de tasas de interés.
--
-- Cada fila es una tasa efectiva anual (E.A.) con la fecha desde la que rige. La tasa vigente
-- es la fila más reciente cuya fecha de inicio ya pasó. Cambiar la tasa del banco es insertar
-- una fila nueva; el historial se conserva.
-- ---------------------------------------------------------------------------
CREATE TABLE tasas (
    id                  BIGSERIAL     PRIMARY KEY,
    tasa_efectiva_anual NUMERIC(5, 2) NOT NULL,
    vigente_desde       TIMESTAMPTZ   NOT NULL,
    CONSTRAINT ck_tasas_rango CHECK (tasa_efectiva_anual > 0 AND tasa_efectiva_anual < 100)
);

-- Tasa semilla de la demostración: 24,50 % E.A.
INSERT INTO tasas (tasa_efectiva_anual, vigente_desde) VALUES (24.50, TIMESTAMPTZ '2026-01-01 00:00:00+00');
