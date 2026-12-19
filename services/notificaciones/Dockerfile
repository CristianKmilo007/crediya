# syntax=docker/dockerfile:1
# =====================================================================
# Imagen del servicio de notificaciones (puerto 8083).
#
# Construcción en dos etapas:
#   1. "build": JDK 21 + Maven wrapper. Compila, empaqueta el JAR y lo
#      separa en capas (dependencias, aplicación...).
#   2. Etapa final: solo el JRE 21 y las capas. No lleva Maven, ni el
#      código fuente, ni el JDK, así la imagen es más pequeña y tiene
#      menos superficie de ataque.
#
# Construir desde la raíz del repositorio con Compose:
#   docker compose --profile app build notificaciones
# =====================================================================

# ---------------------------------------------------------------------
# Etapa 1: compilar y empaquetar
# ---------------------------------------------------------------------
# Se fija la variante del sistema operativo (noble = Ubuntu 24.04) para que un
# cambio de la etiqueta "21-jdk" por defecto no altere la imagen sin avisar.
FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /build

# Primero solo el wrapper y el pom: mientras no cambien, Docker reutiliza
# estas capas y no vuelve a descargar Maven.
COPY .mvn .mvn
COPY mvnw pom.xml ./
# .gitattributes conserva mvnw con finales de línea LF; el chmod garantiza
# además que sea ejecutable aunque el contexto venga de un sistema que no
# guarde permisos (por ejemplo, un checkout en Windows).
RUN chmod +x mvnw

COPY src src

# Los tests NO se ejecutan aquí: usan Testcontainers, que necesita hablar
# con Docker y dentro de un "docker build" no puede. Los corre la
# integración continua (./mvnw verify).
# El cache mount conserva ~/.m2 entre construcciones: las dependencias se
# descargan una sola vez y no quedan dentro de ninguna capa de la imagen.
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -DskipTests package \
    && mv target/*.jar app.jar \
    # Spring Boot separa el JAR en capas según con qué frecuencia cambian:
    # las dependencias casi nunca, el código de la aplicación en cada commit.
    && java -Djarmode=tools -jar app.jar extract --layers --destination extraido

# ---------------------------------------------------------------------
# Etapa 2: imagen de ejecución
# ---------------------------------------------------------------------
FROM eclipse-temurin:21-jre-noble
WORKDIR /app

# Usuario sin privilegios: si alguien vulnera la aplicación, no es root
# dentro del contenedor. Se fija un identificador NUMÉRICO (10001) porque
# Kubernetes, con runAsNonRoot, no puede comprobar que un nombre de usuario
# no sea root y se negaría a arrancar el contenedor.
RUN groupadd --system --gid 10001 crediya \
    && useradd --system --uid 10001 --gid 10001 --no-create-home crediya

# Cada COPY es una capa: de la que menos cambia a la que más cambia. Al
# reconstruir tras editar código solo se reemplaza la última (pocos KB).
COPY --from=build /build/extraido/dependencies/ ./
COPY --from=build /build/extraido/spring-boot-loader/ ./
COPY --from=build /build/extraido/snapshot-dependencies/ ./
COPY --from=build /build/extraido/application/ ./

USER 10001:10001

# La JVM toma la memoria del límite del contenedor: usa hasta el 60 % como
# heap y deja el resto (40 %) para metaspace, hilos y buffers. Sin esto, un
# contenedor pequeño termina muerto por falta de memoria (OOM kill).
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60"

# Solo documenta el puerto; Compose decide si se publica.
EXPOSE 8083

ENTRYPOINT ["java", "-jar", "app.jar"]
