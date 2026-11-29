# Multi-stage build: the final image contains only a JRE and one jar.

# 1. Build the React frontend
FROM node:22-alpine AS frontend
WORKDIR /app/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
# vite.config.js writes the bundle to ../src/main/resources/static
RUN npm run build

# 2. Build the Spring Boot jar (dependencies cached in their own layer)
FROM maven:3.9-eclipse-temurin-17 AS backend
WORKDIR /app
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY src ./src
COPY --from=frontend /app/src/main/resources/static ./src/main/resources/static
RUN mvn -B -q package -DskipTests

# 3. Runtime image
FROM eclipse-temurin:17-jre
WORKDIR /app
RUN useradd --system --create-home ledgerpay
COPY --from=backend /app/target/ledgerpay.jar app.jar
USER ledgerpay
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "app.jar"]
