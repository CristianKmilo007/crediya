-- ---------------------------------------------------------------------------
-- V4: reintentos con espera creciente en la bandeja de salida.
--
-- Problema (inanición): el relay leía siempre las filas pendientes más antiguas. Un grupo de eventos que nadie
-- puede recibir todavía (por ejemplo, sin cola enlazada) ocupaba todo el lote en cada ciclo, así que los eventos
-- más nuevos no se publicaban nunca y cada fila repetía su aviso en el registro una vez por segundo.
--
-- Solución: cada fallo de publicación suma un intento y aplaza la fila (espera exponencial: 2, 4, 8... hasta 60
-- segundos). El relay solo toma las filas cuyo "proximo_intento" ya llegó.
-- ---------------------------------------------------------------------------
ALTER TABLE outbox_eventos
    -- Fallos de publicación (mensaje sin cola de destino o rechazado por el broker).
    ADD COLUMN intentos        INTEGER     NOT NULL DEFAULT 0,
    -- La fila no se vuelve a intentar antes de este instante.
    ADD COLUMN proximo_intento TIMESTAMPTZ NOT NULL DEFAULT now();

-- Apoya la limpieza periódica de filas publicadas hace más de 7 días.
CREATE INDEX ix_outbox_publicados ON outbox_eventos (publicado_en) WHERE publicado_en IS NOT NULL;
