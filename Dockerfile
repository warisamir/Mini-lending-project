# syntax=docker/dockerfile:1
# One file for every service: docker build --build-arg SERVICE=loan-service .

# ---- build -------------------------------------------------------------
# Tests need a Docker daemon (Testcontainers), so they run in CI and in scripts/regression.sh, not here.
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package -DskipTests

# ---- runtime -----------------------------------------------------------
FROM eclipse-temurin:17-jre-alpine
# Alpine fixes that are newer than the base image
RUN apk upgrade --no-cache && addgroup -S -g 10001 app && adduser -S -D -H -u 10001 -G app app
WORKDIR /app
ARG SERVICE
COPY --from=build /workspace/${SERVICE}/target/${SERVICE}-0.0.1-SNAPSHOT.jar app.jar

# UTC: the database stores TIMESTAMPTZ, and PostgreSQL rejects the Windows zone name "Asia/Calcutta" (D-001)
ENV JAVA_TOOL_OPTIONS="-Duser.timezone=UTC -XX:MaxRAMPercentage=75.0"

USER 10001:10001
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
