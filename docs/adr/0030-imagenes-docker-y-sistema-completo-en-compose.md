# ADR 0030: Un Dockerfile por servicio y el sistema completo en Compose

- **Estado:** Aceptado
- **Fecha:** 2026-12-19

## Contexto

Hasta la fase 5, Docker Compose solo levanta la infraestructura y los servicios se arrancan con `java -jar`, cada uno en su terminal y en un orden concreto. Para probar el sistema hacen falta el JDK 21, siete terminales y saber qué arrancar primero. El proyecto está pensado para personas que empiezan, así que esa barrera pesa.

La fase 6 originalmente era Kubernetes y AWS. Se reemplaza por contenedores: es lo mínimo de despliegue que se espera de un backend junior, se ejecuta gratis en cualquier portátil y deja las imágenes listas para un orquestador si alguien quiere seguir (ver [arquitectura, sección 11](../arquitectura.md#fases)).

Los seis servicios son jars de Spring Boot 4 construidos con el mismo `pom.xml` padre y con la misma forma de arrancar. Solo cambian el módulo y el puerto. Los Dockerfiles y `compose.yaml` los van a leer personas con poca experiencia en Docker, así que se prioriza que cada archivo se entienda de arriba abajo sin saltar a otro.

## Decisión

- **Un `Dockerfile` en cada módulo** (`account-service/Dockerfile`, `api-gateway/Dockerfile`...), con el nombre del módulo y el puerto escritos tal cual, sin variables. Los seis tienen la misma estructura.
- **El contexto de build es la raíz del repositorio** (`context: .` y `dockerfile: <módulo>/Dockerfile` en Compose). Maven necesita el `pom.xml` padre, y account-service y transfer-service dependen además de `architecture-rules`. El `.dockerignore` deja fuera `target/`, la documentación, la infraestructura y el `.env`.
- **Build multi-stage desde el código, en dos etapas.** No hace falta el JDK en la máquina, solo Docker:
  1. `build`, sobre `eclipse-temurin` JDK: compila el módulo y lo que necesita (`--projects <módulo> --also-make`) con el Maven Wrapper y `-DskipTests`. Las pruebas son cosa de `./mvnw verify` y de CI, no del empaquetado. Después copia el jar como `application.jar` y lo separa en capas con `java -Djarmode=tools -jar application.jar extract --layers`.
  2. La imagen final, sobre `eclipse-temurin` JRE: copia las cuatro capas de Spring Boot de la menos a la más cambiante (`dependencies`, `spring-boot-loader`, `snapshot-dependencies`, `application`). Un cambio de código solo reconstruye la última, de unos cientos de KB.
- **Caché de Maven en un *cache mount* de BuildKit**, uno por servicio (`id=maven-<módulo>`). Se reutiliza entre builds, no acaba en ninguna imagen, y los seis builds pueden correr en paralelo sin pisarse.
- **`unzip` en la etapa de build.** Sin él, el Maven Wrapper descarga la distribución en `.tar.gz` y falla la comprobación SHA-256 de `maven-wrapper.properties`, que es la del `.zip`.
- **Imágenes base fijadas por versión** (`21.0.13.1_2-jdk-noble` y `21.0.13.1_2-jre-noble`), igual que el resto de imágenes de `compose.yaml`. Se usa la variante Ubuntu, la de referencia de Temurin: con glibc, las librerías nativas que traen algunas dependencias (por ejemplo, la compresión de Kafka) funcionan sin sorpresas.
- **Usuario sin privilegios.** El proceso corre como `novicebank`, un usuario de sistema sin shell ni directorio propio. El código de la aplicación pertenece a `root` y es de solo lectura para el proceso.
- **JVM consciente del contenedor:** `-XX:MaxRAMPercentage=75` dimensiona el heap según el límite de memoria del contenedor, y `-XX:+ExitOnOutOfMemoryError` hace que un `OutOfMemoryError` termine el proceso para que Docker lo reinicie, en vez de dejarlo vivo y roto. `ENTRYPOINT` en forma *exec*: la JVM es el PID 1, recibe `SIGTERM` y Spring Boot hace un apagado ordenado.
- **Perfil `app` en `compose.yaml`.** `docker compose up` sigue levantando solo la infraestructura, que es lo que se necesita para desarrollar con el IDE. `docker compose --profile app up --build` levanta además los servicios, con dos instancias de account-service como en el resto del proyecto. La segunda reutiliza la imagen de la primera (`pull_policy: never`).
- **Un solo bloque común**, `x-service-defaults`, con lo que es idéntico en todos los servicios: perfil, política de reinicio, límite de memoria de 768 MB y healthcheck. Las variables de entorno y las dependencias se escriben completas en cada servicio, aunque se repitan, para que cada uno se lea sin buscar en otra parte del archivo.
- **Healthcheck contra `/actuator/health/readiness`** y orden de arranque con `depends_on` y `condition: service_healthy`: discovery-server antes que los demás, el simulador antes que transfer-service, Keycloak antes que notification-service, y el gateway cuando ya están listos los servicios a los que enruta.
- **Solo se publican en el host el gateway (8080), el panel de Eureka (8761) y el simulador (8090)**, y siempre en `127.0.0.1`. Los servicios de negocio solo son accesibles dentro de la red de Compose, así que todas las peticiones de clientes pasan por el gateway.
- **Mismos nombres de host dentro y fuera.** Keycloak ya fija su issuer en `http://localhost:8180` (`KC_HOSTNAME`), así que los tokens que se piden desde el host son válidos dentro de los contenedores. Los servicios descargan las claves por la red interna (`KEYCLOAK_JWK_SET_URI`). Kafka usa su listener interno `kafka:29092`.
- **`app-smoke-test.sh`** comprueba el sistema contenerizado de punta a punta: dos instancias de account-service en Eureka, una transferencia interna a través del gateway que llega a `COMPLETED` y su correo en Mailpit. CI construye las imágenes y lo ejecuta en cada push.

## Alternativas consideradas

- **Un único Dockerfile en la raíz con `ARG SERVICE`:** fue la primera versión. Evita seis copias y BuildKit compila todos los módulos una sola vez para las seis imágenes. Se descartó porque se leía peor: argumentos, una etapa más y un build de todos los módulos para empaquetar uno. Con un Dockerfile por servicio, el primer build tarda prácticamente lo mismo (unos dos minutos y medio en local), porque los seis corren en paralelo.
- **Copiar el jar ya compilado en el host:** builds más rápidos, pero obliga a tener el JDK y a recordar un `./mvnw package` previo. Una imagen construida con un jar que no corresponde al código es un error difícil de ver.
- **Buildpacks (`spring-boot:build-image`):** dan imágenes muy buenas sin Dockerfile, pero esconden justo lo que este proyecto quiere enseñar.
- **Imágenes *distroless* o Alpine:** más pequeñas, pero sin `curl` para el healthcheck (distroless) o con musl en vez de glibc (Alpine), que puede romper librerías nativas. Con Ubuntu el coste es espacio en disco, no seguridad del proceso, que sigue sin privilegios.
- **CDS o caché AOT de la JVM:** arrancan más rápido, pero el archivo se genera con un arranque de prueba que aquí necesita PostgreSQL y Kafka durante el build.
- **Anclas de YAML para las variables de entorno comunes:** acortan `compose.yaml`, pero obligan a seguir varias anclas encadenadas para saber con qué variables arranca un servicio.
- **`deploy.replicas: 2` para account-service:** es más corto, pero las dos réplicas comparten nombre de host y Eureka las registraría con el mismo `instance-id`. Dos servicios con nombre propio (`account-service-1` y `-2`) dejan además ver con claridad cada instancia en Eureka, Grafana y los logs.

## Consecuencias

- Arrancar todo necesita solo Docker y el `.env`. El primer build tarda unos minutos porque descarga las dependencias de Maven. Los siguientes reutilizan la caché.
- Los seis Dockerfiles son casi iguales: un cambio común (por ejemplo, subir la versión de Temurin) hay que hacerlo en los seis.
- El modo con `java -jar` sigue siendo válido para desarrollar y depurar desde el IDE. Usan los mismos puertos en el host, así que no se pueden mezclar los dos modos a la vez.
- Docker necesita memoria para siete JVM además de la infraestructura: conviene asignar a Docker Desktop al menos 8 GB.
- Dentro de la red de Compose, la API `/admin` del simulador es accesible para cualquier contenedor. Fuera, solo escucha en `127.0.0.1`, como antes.
- discovery-server declara su propia URL en `eureka.client.service-url.defaultZone`. Con el valor por defecto (`localhost`), dentro de un contenedor no se reconocía a sí mismo y se replicaba los registros como si fuera otro nodo.
