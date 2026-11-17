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

ENTRYPOINT ["java", "-jar", "app.jar"]
