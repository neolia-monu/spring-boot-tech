# syntax=docker/dockerfile:1.7

# Shared optimized multi-stage Dockerfile for all NexusPay Spring Boot services.
# Usage:
#   docker build -f docker/dockerfiles/service.Dockerfile \
#     --build-arg SERVICE_NAME=settlement-batch-service \
#     --build-arg SERVER_PORT=8083 \
#     -t nexuspay/settlement-batch-service:local .

FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder

ARG SERVICE_NAME
RUN test -n "${SERVICE_NAME}" || (echo "SERVICE_NAME build-arg is required" && exit 1)

WORKDIR /workspace

# Copy repository sources (root POM, common-lib, and target service modules)
COPY . .

RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -pl "${SERVICE_NAME}" -am package -DskipTests \
    && JAR="$(ls "${SERVICE_NAME}/target/${SERVICE_NAME}"-*.jar | grep -vE '(-sources|-javadoc|-plain)\.jar$' | head -n 1)" \
    && test -n "${JAR}" \
    && cp "${JAR}" /workspace/app.jar

# Verify we copied the executable fat jar (not a plain/original jar)
RUN test -f /workspace/app.jar

FROM eclipse-temurin:21-jre-alpine AS runtime

ARG SERVICE_NAME=nexuspay-service
ARG SERVER_PORT=8080

LABEL org.opencontainers.image.title="${SERVICE_NAME}" \
      org.opencontainers.image.description="NexusPay Financial Ledger & Settlement Platform service" \
      org.opencontainers.image.source="https://github.com/neolia-monu/spring-boot-tech"

RUN addgroup -S -g 10001 appgroup \
    && adduser -S -u 10001 -G appgroup -h /app -s /sbin/nologin appuser

WORKDIR /app

COPY --from=builder --chown=appuser:appgroup /workspace/app.jar /app/app.jar

ENV SERVER_PORT=${SERVER_PORT} \
    JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError"

EXPOSE ${SERVER_PORT}

USER appuser:appgroup

HEALTHCHECK --interval=30s --timeout=5s --start-period=40s --retries=3 \
    CMD wget -qO- "http://127.0.0.1:${SERVER_PORT}/actuator/health" | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
