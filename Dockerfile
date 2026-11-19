# ── Build stage ──────────────────────────────────────────────────────────────
FROM gradle:8.11-jdk21 AS build
WORKDIR /app

# Cache dependencies separately from source for faster rebuilds
COPY gradlew gradlew.bat settings.gradle.kts build.gradle.kts ./
COPY gradle/ gradle/
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon

# Build the application
COPY src/ src/
RUN ./gradlew bootJar --no-daemon -x test

# ── Runtime stage ─────────────────────────────────────────────────────────────
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Create a non-root user for security
RUN addgroup -S jana && adduser -S jana -G jana

COPY --from=build /app/build/libs/*.jar app.jar

RUN mkdir -p /app/uploads && chown -R jana:jana /app

USER jana

EXPOSE 8080

ENV JAVA_OPTS=""

HEALTHCHECK --interval=30s --timeout=10s --start-period=60s --retries=3 \
  CMD wget -q --spider http://localhost:8080/actuator/health || exit 1

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
