-- ---------------------------------------------------------------------------
-- V1: tabla de solicitudes de crédito.
--
-- Flyway ejecuta estos archivos en orden (V1, V2, V3...) al arrancar el servicio y
-- registra cuáles ya aplicó en la tabla flyway_schema_history. Es el equivalente a las
-- migraciones de TypeORM o Prisma. Una migración ya aplicada NUNCA se edita: los cambios
-- nuevos van en un archivo nuevo.
--
-- Hibernate se ejecuta con ddl-auto=validate: no crea ni modifica tablas, solo comprueba
-- que las entidades JPA coincidan con este esquema.
-- ---------------------------------------------------------------------------
CREATE TABLE solicitudes (
    id                  UUID           PRIMARY KEY,
    cliente_id          VARCHAR(20)    NOT NULL,
    monto               NUMERIC(15, 2) NOT NULL,
    plazo_meses         INTEGER        NOT NULL,
    ingresos_mensuales  NUMERIC(15, 2) NOT NULL,
    -- Porcentaje efectivo anual vigente al radicar (24.50 = 24,50 % E.A.), congelado en la solicitud.
    tasa_efectiva_anual NUMERIC(5, 2)  NOT NULL,
    cuota_mensual       NUMERIC(15, 2) NOT NULL,
    estado              VARCHAR(20)    NOT NULL,
    motivo_rechazo      VARCHAR(500),
    creada_en           TIMESTAMPTZ    NOT NULL,
    resuelta_en         TIMESTAMPTZ,
    -- Contador de bloqueo optimista: si dos analistas modifican la misma fila a la vez,
    -- el segundo UPDATE no encuentra la versión esperada y falla (HTTP 409).
    version             BIGINT         NOT NULL,
    CONSTRAINT ck_solicitudes_estado CHECK (estado IN ('PENDIENTE', 'APROBADA', 'RECHAZADA')),
    CONSTRAINT ck_solicitudes_motivo CHECK (estado <> 'RECHAZADA' OR motivo_rechazo IS NOT NULL)
);

-- "Mis solicitudes": filtra por cliente y ordena de la más reciente a la más antigua.
CREATE INDEX ix_solicitudes_cliente ON solicitudes (cliente_id, creada_en DESC);

-- Bandeja del analista: filtra por estado y ordena de la más antigua a la más reciente.
CREATE INDEX ix_solicitudes_estado ON solicitudes (estado, creada_en);
