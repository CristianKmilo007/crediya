-- ---------------------------------------------------------------------------
-- V4: registro de eventos entrantes ya procesados (consumidor idempotente).
--
-- RabbitMQ entrega los mensajes "al menos una vez": el mismo evento puede llegar repetido. El consumidor inserta
-- aquí el eventoId en la MISMA transacción que crea el crédito. Si el eventoId ya existe, el evento es una
-- repetición y se ignora. La clave primaria es la que garantiza que dos entregas simultáneas del mismo evento
-- no se procesen las dos.
-- ---------------------------------------------------------------------------
CREATE TABLE eventos_procesados (
    evento_id    UUID        PRIMARY KEY,
    procesado_en TIMESTAMPTZ NOT NULL
);
