# JFrog Artifactory (registro de imágenes)

CrediYa publica sus cuatro imágenes de Docker en **JFrog Artifactory** (plan
gratuito en la nube) y la instancia EC2 las descarga de allí. Las cuentas y los
tokens los crea usted; no se los entregue a nadie ni los suba a Git.

## 1. Crear la cuenta

1. Entre a <https://jfrog.com/start-free/> y cree una cuenta **Cloud** gratuita.
2. Elija un nombre de servidor; su dirección será `<servidor>.jfrog.io`.
3. Confirme el correo y entre a la plataforma.

## 2. Crear el repositorio de Docker

*Administration > Repositories > Create a Repository > Local* y elija el tipo
**Docker**. Clave del repositorio: **`crediya-docker`**. Los flujos usan ese
nombre por defecto; si elige otro, defina la variable `ARTIFACTORY_REPOSITORY`.

## 3. Crear un token de acceso

*Administration > User Management > Access Tokens > Generate Token* (o el
menú de su usuario). Guarde el valor: solo se muestra una vez. Las claves de API
(API keys) están obsoletas: use un **token de acceso** o de identidad.

## 4. "Set Me Up": la ruta exacta

Abra el repositorio `crediya-docker` y pulse **Set Me Up**. Allí aparecen el
comando `docker login` y la ruta de las imágenes, normalmente:

```text
<servidor>.jfrog.io/<clave-del-repositorio>/<imagen>:<etiqueta>
```

Confirme ahí la ruta (según el plan puede variar). El valor de
`ARTIFACTORY_REGISTRY` es solo el servidor (`<servidor>.jfrog.io`); el nombre
del repositorio va aparte, en `ARTIFACTORY_REPOSITORY`.

## 5. Secretos y variables en GitHub

*Settings > Secrets and variables > Actions*:

| Tipo | Nombre | Valor |
|---|---|---|
| Secret | `ARTIFACTORY_REGISTRY` | `<servidor>.jfrog.io` |
| Secret | `ARTIFACTORY_USER` | Su usuario de JFrog (normalmente su correo) |
| Secret | `ARTIFACTORY_TOKEN` | El token del paso 3 (permiso de escritura: publica imágenes) |
| Variable | `ARTIFACTORY_REPOSITORY` | `crediya-docker` (opcional; es el valor por defecto) |
| Variable | `ARTIFACTORY_MAVEN_URL` | Opcional: ver el paso 6 |

Estos secretos son del repositorio, y **cualquier colaborador con permiso de
escritura puede leerlos** (un flujo en cualquier rama que suba corre con ellos,
sin importar lo que diga `main`). El token de Maven del paso 6 es de solo lectura,
así que la exposición es pequeña; el de publicación (`ARTIFACTORY_TOKEN`) tiene
escritura: en un equipo se movería a un entorno restringido a `main`, como los de
despliegue (vea `docs/ci-cd.md`). Los del despliegue a EC2 (`EC2_*`) van en el
entorno `ec2`; ver `docs/ec2.md`.

Hasta que existan los tres secretos, `cd.yml` termina bien con un aviso y no
publica nada.

## 6. Espejo de Maven (opcional)

Los servicios descargan sus dependencias de Maven Central. Para que pasen por
Artifactory (más rápido y con caché propia):

1. *Administration > Repositories > Create > Remote*, tipo **Maven**, clave
   `maven-central`, URL `https://repo1.maven.org/maven2`.
2. Copie la URL del repositorio desde *Set Me Up*; suele ser
   `https://<servidor>.jfrog.io/artifactory/maven-central`.
3. Cree un **token de solo lectura** distinto del de publicación (por ejemplo,
   un usuario con permiso *Read* únicamente sobre `maven-central`). El de
   publicación no debe usarse aquí: el CI lo expone a Maven en cada push.
4. Cree la variable `ARTIFACTORY_MAVEN_URL` con esa URL y los secretos
   `ARTIFACTORY_MAVEN_USER` y `ARTIFACTORY_MAVEN_TOKEN` con ese usuario y token.
   Con los tres, el CI escribe un `settings.xml` con un espejo de todo
   (`mirrorOf *`). El espejo se usa **solo en eventos push**, nunca en pull
   requests. Sin ellos, usa Maven Central.

## 7. Límites y limpieza

El plan gratuito tiene un tope de almacenamiento y de transferencia mensual (en
torno a 2 GB de almacenamiento; **no está confirmado**: revise la página de su
plan en JFrog). Cada publicación agrega cuatro imágenes (de 76 MB a unos 180 MB
comprimidas), y `cd.yml` publica en cada push a `main`.

Para borrar etiquetas viejas: *Application > Artifactory > Artifacts*, abra
`crediya-docker`, seleccione la carpeta de una etiqueta antigua > **Delete**. Si
lo prefiere, configure una política de limpieza (cleanup policy) por antigüedad.
Conserve siempre la etiqueta desplegada en la instancia.
