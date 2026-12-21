# syntax=docker/dockerfile:1
# eactes-api: Spring Boot (Java 25). Build: docker build -t eactes-api backend/
FROM maven:3.9.16-eclipse-temurin-25-noble AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q dependency:go-offline
COPY src src
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q package -DskipTests \
 && java -Djarmode=tools -jar target/eactes-api-*.jar extract --layers --launcher --destination /app

FROM eclipse-temurin:25.0.5.1_2-jre-noble
# curl: container healthcheck (the Temurin JRE image ships neither curl nor wget).
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/* \
 && groupadd --system --gid 10001 eactes && useradd --system --uid 10001 --gid eactes eactes
WORKDIR /app
# Spring Boot layers, least to most frequently changed.
COPY --from=build /app/dependencies/ ./
COPY --from=build /app/spring-boot-loader/ ./
COPY --from=build /app/snapshot-dependencies/ ./
COPY --from=build /app/application/ ./
USER eactes
EXPOSE 8080
# Low footprint (shared host, low traffic): Serial GC (no GC threads to feed), heap = 60% of the container
# limit (mem_limit in docker-compose.prod.yml; the rest is metaspace, code cache, stacks), small thread stacks.
ENV JAVA_TOOL_OPTIONS="-XX:+UseSerialGC -XX:MaxRAMPercentage=60 -Xss512k -XX:+ExitOnOutOfMemoryError -Dfile.encoding=UTF-8"
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD curl -fsS http://127.0.0.1:8080/api/healthz/liveness || exit 1
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
