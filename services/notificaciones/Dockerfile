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

# Primero solo el wrapper: mientras no cambie, Docker reutiliza estas capas
# y no vuelve a descargar Maven, aunque se modifique el pom.xml.
COPY .mvn .mvn
COPY mvnw ./

# mvnw guarda la distribución de Maven en $MAVEN_USER_HOME/wrapper/dists
# (por defecto ~/.m2, que queda dentro del cache mount de /root/.m2 y por
# eso no se conserva en ninguna capa). Al moverla fuera del mount, la
# distribución vive en una capa normal y el cache de capas de Docker (en
# local y en el cache de GitHub Actions del CD) la reutiliza. Existe solo en
# esta etapa de construcción: nunca llega a la imagen final. El paso de
# empaquetado sigue usando el cache mount de /root/.m2 para las dependencias.
ENV MAVEN_USER_HOME=/opt/maven-wrapper

# .gitattributes conserva mvnw con finales de línea LF; el chmod garantiza
# además que sea ejecutable aunque el contexto venga de un sistema que no
# guarde permisos (por ejemplo, un checkout en Windows).
RUN chmod +x mvnw

# mvnw intenta descargar Maven una sola vez y en silencio, y Maven Central
# rechaza a veces, por un instante, las peticiones de las máquinas
# compartidas de GitHub. Por eso la descarga se intenta hasta 5 veces,
# esperando 15, 30, 45 y 60 s entre intentos. "--version" además comprueba
# que el Maven descargado se ejecuta.
RUN for intento in 1 2 3 4 5; do \
      ./mvnw --batch-mode --version && exit 0; \
      [ "$intento" -lt 5 ] || exit 1; \
      espera=$((intento * 15)); \
      echo "No se pudo descargar Maven (intento ${intento} de 5). Nuevo intento en ${espera} s." >&2; \
      sleep "$espera"; \
    done

COPY pom.xml ./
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
