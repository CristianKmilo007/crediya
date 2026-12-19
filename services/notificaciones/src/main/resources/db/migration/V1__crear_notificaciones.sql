-- ---------------------------------------------------------------------------
-- V1: notificaciones enviadas al cliente (una por evento de dominio recibido).
--
-- Flyway ejecuta este archivo una sola vez, en orden de versión (V1, V2...), y registra el resultado en la tabla
-- flyway_schema_history. Es el equivalente a una migración de TypeORM o Prisma: el esquema se versiona con el código.
--
-- Esta tabla es, además, el registro de idempotencia del consumidor: RabbitMQ entrega "al menos una vez", así que el
-- mismo evento puede llegar repetido. evento_id es UNIQUE y el insert usa "ON CONFLICT (evento_id) DO NOTHING": la
-- comprobación y la inserción son una sola instrucción atómica, sin tabla auxiliar de eventos procesados. Las
-- notificaciones se conservan, por eso tampoco hay tarea de limpieza.
-- ---------------------------------------------------------------------------
CREATE TABLE notificaciones (
    id          UUID         PRIMARY KEY,
    -- Identificador del evento que originó la notificación (el eventoId del sobre y el message_id de AMQP).
    evento_id   UUID         NOT NULL,
    -- Mismo largo máximo que las columnas cliente_id de los demás servicios (y que valida el token JWT).
    cliente_id  VARCHAR(20)  NOT NULL,
    tipo        VARCHAR(30)  NOT NULL,
    -- El mensaje más largo es el de un rechazo: texto fijo (unos 50 caracteres) más el motivo, que solicitudes limita
    -- a 500 caracteres. 600 deja holgura; el dominio (Notificacion.MENSAJE_MAXIMO) comprueba el mismo límite.
    mensaje     VARCHAR(600) NOT NULL,
    -- Momento en que ocurrió el hecho (viene del sobre del evento), no el de su procesamiento.
    ocurrido_en TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_notificaciones_evento UNIQUE (evento_id),
    CONSTRAINT ck_notificaciones_tipo CHECK (tipo IN
        ('SOLICITUD_APROBADA', 'SOLICITUD_RECHAZADA', 'CREDITO_DESEMBOLSADO', 'PAGO_APLICADO'))
);

-- La consulta del cliente: sus notificaciones más recientes primero. El índice sigue ese orden exacto.
CREATE INDEX ix_notificaciones_cliente_ocurrido ON notificaciones (cliente_id, ocurrido_en DESC);
