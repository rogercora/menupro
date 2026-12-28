# Multi-stage build for MesaDigital Pro Ktor Server (512 MB RAM friendly)
FROM eclipse-temurin:17-jdk-alpine AS build

WORKDIR /app
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle ./gradle
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon || true

COPY src ./src
RUN ./gradlew installDist --no-daemon

FROM eclipse-temurin:17-jre-alpine AS runtime

RUN apk add --no-cache wget && \
    addgroup -S appgroup && adduser -S appuser -G appgroup

WORKDIR /app
COPY --from=build --chown=appuser:appgroup /app/build/install/mesadigital-server ./

USER appuser

ENV PORT=8080
ENV JAVA_OPTS="-Xms64m -Xmx320m -XX:+UseSerialGC"

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=25s --retries=3 \
  CMD wget -qO- "http://127.0.0.1:${PORT}/health" >/dev/null || exit 1

CMD ["/bin/sh", "-c", "exec /app/bin/mesadigital-server"]

