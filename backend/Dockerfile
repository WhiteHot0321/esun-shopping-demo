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

# Changing this value (CI passes the run id) re-runs the package upgrade below instead of reusing a cached layer.
ARG PACKAGES_REFRESH=manual
# The base tag lags behind Ubuntu security updates, so upgrade what it ships (docs/tasks/089).
# curl is only used by docker-compose's HEALTHCHECK against the management port.
RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

# The base image ships a Go binary (Canonical Pebble, docs/tasks/075) at /usr/bin/pebble that the app never runs: the
# ENTRYPOINT below is java. Its Go standard library carries HIGH CVEs fixed only in newer Go, so the scan fails on it
# (CI run 50789485410, docs/tasks/097).
RUN rm -f /usr/bin/pebble

RUN groupadd --system spring && useradd --system --gid spring --no-create-home spring

COPY --from=build /app/target/shopping-backend-1.0.0.jar app.jar
RUN mkdir -p /app/uploads && chown -R spring:spring /app

USER spring:spring

EXPOSE 8080 8081
ENV JAVA_OPTS=""
# Fixed to Asia/Taipei (the JDBC URL pins serverTimezone to it and MySQL runs --default-time-zone=+08:00). -D comes
# before $JAVA_OPTS and works without tzdata in the image; the TZ env var would depend on /usr/share/zoneinfo.
ENTRYPOINT ["sh", "-c", "exec java -Duser.timezone=Asia/Taipei $JAVA_OPTS -jar app.jar"]
