-- COPIA IDÉNTICA de infra/docker/postgres/init/01-crear-bases.sql.
-- Kubernetes lo carga en el ConfigMap postgres-init (kustomize solo lee archivos dentro de su carpeta).
-- Si cambia uno, cambie el otro.
-- =====================================================================
-- Se ejecuta una sola vez, cuando el volumen de PostgreSQL está vacío.
--
-- Crea una base de datos por servicio. En DDD cada contexto delimitado
-- es dueño de sus datos, y ningún servicio lee las tablas de otro: si
-- necesita enterarse de algo, lo recibe como evento por RabbitMQ.
--
-- Las tablas no se crean aquí: cada servicio las crea con Flyway al
-- arrancar, con migraciones versionadas (como las migraciones de Prisma).
-- =====================================================================
CREATE DATABASE solicitudes_db;
CREATE DATABASE cartera_db;
CREATE DATABASE notificaciones_db;
