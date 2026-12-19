-- ---------------------------------------------------------------------------
-- V3: bandeja de salida ("outbox") de eventos de dominio.
--
-- Problema: al pagar una cuota hay que guardar en PostgreSQL Y avisar a RabbitMQ. Son dos
-- sistemas distintos y no existe una transacción que cubra ambos; si uno falla, quedan
-- desincronizados (pago guardado sin aviso, o aviso de algo que se revirtió).
--
-- Solución (patrón "transactional outbox"): el evento se guarda en esta tabla EN LA MISMA
-- transacción que el pago. Después, un proceso aparte (el relay) lee las filas pendientes,
-- las publica en RabbitMQ y las marca como publicadas. Entrega "al menos una vez": si el relay
-- cae justo después de publicar y antes de marcar, el evento se reenvía; por eso los
-- consumidores deben ser idempotentes (ignorar un eventoId que ya procesaron).
-- ---------------------------------------------------------------------------
CREATE TABLE outbox_eventos (
    -- Es el eventoId del sobre y el message_id AMQP: los consumidores lo usan para deduplicar.
    id              UUID         PRIMARY KEY,
    -- Tipo del evento = clave de enrutamiento en RabbitMQ (por ejemplo pago.aplicado).
    tipo            VARCHAR(100) NOT NULL,
    ocurrido_en     TIMESTAMPTZ  NOT NULL,
    -- Contenido "datos" del sobre, como JSON en texto.
    datos           TEXT         NOT NULL,
    -- Nulo mientras está pendiente de publicar.
    publicado_en    TIMESTAMPTZ,
    -- Fallos de publicación (mensaje sin cola de destino o rechazado por el broker). Con cada fallo la fila
    -- espera más antes del siguiente intento (espera exponencial: 2, 4, 8... hasta 60 segundos).
    intentos        INTEGER      NOT NULL DEFAULT 0,
    -- La fila no se vuelve a intentar antes de este instante. Sin esta espera, un evento que nadie puede
    -- recibir todavía (sin cola enlazada) ocuparía siempre los primeros lugares del lote y dejaría sin publicar
    -- a los eventos más nuevos ("inanición").
    proximo_intento TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Índice parcial: solo contiene las filas pendientes, así que se mantiene pequeño aunque la
-- tabla crezca. El relay lo consulta cada segundo.
CREATE INDEX ix_outbox_pendientes ON outbox_eventos (ocurrido_en) WHERE publicado_en IS NULL;

-- Apoya la limpieza periódica de filas publicadas hace más de 7 días.
CREATE INDEX ix_outbox_publicados ON outbox_eventos (publicado_en) WHERE publicado_en IS NOT NULL;
