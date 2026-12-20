# syntax=docker/dockerfile:1

FROM eclipse-temurin:21.0.13.1_2-jdk-noble AS build
RUN apt-get update && apt-get install --yes --no-install-recommends unzip && rm -rf /var/lib/apt/lists/*
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.m2,id=maven-discovery-server \
    ./mvnw --batch-mode --no-transfer-progress package -DskipTests --projects discovery-server --also-make
RUN cp discovery-server/target/discovery-server-*.jar application.jar && java -Djarmode=tools -jar application.jar extract --layers --destination extracted

FROM eclipse-temurin:21.0.13.1_2-jre-noble
RUN groupadd --system novicebank && useradd --system --gid novicebank --no-create-home --shell /usr/sbin/nologin novicebank
WORKDIR /app
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
USER novicebank
EXPOSE 8761
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-jar", "application.jar"]
