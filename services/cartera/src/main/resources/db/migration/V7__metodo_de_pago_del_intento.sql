-- ---------------------------------------------------------------------------
-- V7: cómo se paga cada intento de pago en línea.
--
-- PAGINA: el cliente paga en la página de pago de la pasarela (el flujo original; es el valor de todos los intentos que
-- ya existen). TARJETA_GUARDADA: CrediYa cobra directo a una tarjeta que el cliente guardó en la pasarela; ese cobro no
-- tiene página donde reintentar, y el resultado de su consulta se interpreta distinto. Una migración ya aplicada NUNCA
-- se edita.
-- ---------------------------------------------------------------------------
ALTER TABLE intentos_pago
    ADD COLUMN metodo_pago VARCHAR(20) NOT NULL DEFAULT 'PAGINA',
    ADD CONSTRAINT ck_intentos_pago_metodo_pago CHECK (metodo_pago IN ('PAGINA', 'TARJETA_GUARDADA'));
