-- ---------------------------------------------------------------------------
-- V1: créditos desembolsados y su calendario de cuotas.
--
-- Flyway ejecuta estos archivos en orden (V1, V2, V3...) al arrancar el servicio y
-- registra cuáles ya aplicó en la tabla flyway_schema_history. Es el equivalente a las
-- migraciones de TypeORM o Prisma. Una migración ya aplicada NUNCA se edita: los cambios
-- nuevos van en un archivo nuevo.
--
-- Hibernate se ejecuta con ddl-auto=validate: no crea ni modifica tablas, solo comprueba
-- que las entidades JPA coincidan con este esquema.
-- ---------------------------------------------------------------------------
CREATE TABLE creditos (
    id                  UUID           PRIMARY KEY,
    -- UNIQUE: un crédito por solicitud aprobada. Si llega dos veces el evento de aprobación (aunque sea con
    -- distinto eventoId), la base de datos impide crear el segundo crédito.
    solicitud_id        UUID           NOT NULL,
    cliente_id          VARCHAR(20)    NOT NULL,
    monto               NUMERIC(15, 2) NOT NULL,
    plazo_meses         INTEGER        NOT NULL,
    -- Porcentaje efectivo anual aceptado por el cliente (24.50 = 24,50 % E.A.).
    tasa_efectiva_anual NUMERIC(5, 2)  NOT NULL,
    cuota_mensual       NUMERIC(15, 2) NOT NULL,
    -- Se guarda (aunque se pueda derivar de las cuotas) por dos razones: permite consultar y reportar sin cargar
    -- el calendario, y cambia con cada pago, lo que hace que el bloqueo optimista (columna version) detecte dos
    -- pagos simultáneos del mismo crédito.
    saldo_pendiente     NUMERIC(15, 2) NOT NULL,
    estado              VARCHAR(20)    NOT NULL,
    desembolsado_en     TIMESTAMPTZ    NOT NULL,
    -- Contador de bloqueo optimista: si dos transacciones modifican la misma fila a la vez,
    -- el segundo UPDATE no encuentra la versión esperada y falla (HTTP 409).
    version             BIGINT         NOT NULL,
    CONSTRAINT uq_creditos_solicitud UNIQUE (solicitud_id),
    CONSTRAINT ck_creditos_estado CHECK (estado IN ('VIGENTE', 'PAGADO'))
);

-- "Mis créditos": filtra por cliente y ordena del más reciente al más antiguo.
CREATE INDEX ix_creditos_cliente ON creditos (cliente_id, desembolsado_en DESC);

CREATE TABLE cuotas (
    id                UUID           PRIMARY KEY,
    credito_id        UUID           NOT NULL REFERENCES creditos (id),
    numero            INTEGER        NOT NULL,
    -- Fecha de calendario (sin hora): "vence el 17 de enero".
    fecha_vencimiento DATE           NOT NULL,
    valor             NUMERIC(15, 2) NOT NULL,
    capital           NUMERIC(15, 2) NOT NULL,
    interes           NUMERIC(15, 2) NOT NULL,
    estado            VARCHAR(20)    NOT NULL,
    pagada_en         TIMESTAMPTZ,
    -- El número de cuota es único dentro de su crédito; el índice también acelera la carga del calendario.
    CONSTRAINT uq_cuotas_credito_numero UNIQUE (credito_id, numero),
    CONSTRAINT ck_cuotas_estado CHECK (estado IN ('PENDIENTE', 'PAGADA')),
    CONSTRAINT ck_cuotas_pagada CHECK ((estado = 'PAGADA') = (pagada_en IS NOT NULL))
);
