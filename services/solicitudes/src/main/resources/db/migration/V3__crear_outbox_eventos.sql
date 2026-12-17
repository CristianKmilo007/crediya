-- ---------------------------------------------------------------------------
-- V3: bandeja de salida ("outbox") de eventos de dominio.
--
-- Problema: al aprobar una solicitud hay que guardar en PostgreSQL Y avisar a RabbitMQ. Son dos
-- sistemas distintos y no existe una transacción que cubra ambos; si uno falla, quedan
-- desincronizados (solicitud aprobada sin aviso, o aviso de algo que se revirtió).
--
-- Solución (patrón "transactional outbox"): el evento se guarda en esta tabla EN LA MISMA
-- transacción que la solicitud. Después, un proceso aparte (el relay) lee las filas pendientes,
-- las publica en RabbitMQ y las marca como publicadas. Entrega "al menos una vez": si el relay
-- cae justo después de publicar y antes de marcar, el evento se reenvía; por eso los
-- consumidores deben ser idempotentes (ignorar un eventoId que ya procesaron).
-- ---------------------------------------------------------------------------
CREATE TABLE outbox_eventos (
    -- Es el eventoId del sobre y el message_id AMQP: los consumidores lo usan para deduplicar.
    id            UUID         PRIMARY KEY,
    -- Tipo del evento = clave de enrutamiento en RabbitMQ (por ejemplo solicitud.aprobada).
    tipo          VARCHAR(100) NOT NULL,
    ocurrido_en   TIMESTAMPTZ  NOT NULL,
    -- Contenido "datos" del sobre, como JSON en texto.
    datos         TEXT         NOT NULL,
    -- Nulo mientras está pendiente de publicar.
    publicado_en  TIMESTAMPTZ
);

-- Índice parcial: solo contiene las filas pendientes, así que se mantiene pequeño aunque la
-- tabla crezca. El relay lo consulta cada segundo.
CREATE INDEX ix_outbox_pendientes ON outbox_eventos (ocurrido_en) WHERE publicado_en IS NULL;
