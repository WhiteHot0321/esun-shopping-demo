FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
# Dependencies in their own layer: a source-only change no longer re-downloads them from Maven Central
# (which rate-limits repeated full downloads with HTTP 429).
RUN mvn -B dependency:go-offline
COPY src ./src
RUN mvn -B -DskipTests clean package

FROM eclipse-temurin:17-jre
WORKDIR /app

# Changing this value (CI passes the run id) re-runs the package install below instead of reusing a cached layer.
ARG PACKAGES_REFRESH=manual
# curl is only used by docker-compose's HEALTHCHECK against the management port.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

RUN groupadd --system spring && useradd --system --gid spring --no-create-home spring

COPY --from=build /app/target/shopping-backend-1.0.0.jar app.jar
RUN mkdir -p /app/uploads && chown -R spring:spring /app

USER spring:spring

EXPOSE 8080 8081
ENV JAVA_OPTS=""
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
