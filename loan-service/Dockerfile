# syntax=docker/dockerfile:1

# ---- build -------------------------------------------------------------
# Tests need a Docker daemon (Testcontainers), so they run in CI and in scripts/regression.sh, not here.
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package -DskipTests

# ---- runtime -----------------------------------------------------------
FROM eclipse-temurin:17-jre
RUN groupadd --system --gid 10001 app && useradd --system --uid 10001 --gid app --no-create-home app
WORKDIR /app
COPY --from=build /workspace/target/loan-service-0.0.1-SNAPSHOT.jar app.jar

# UTC: the database stores TIMESTAMPTZ, and PostgreSQL rejects the Windows zone name "Asia/Calcutta" (D-001)
ENV JAVA_TOOL_OPTIONS="-Duser.timezone=UTC -XX:MaxRAMPercentage=75.0"

USER 10001:10001
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
