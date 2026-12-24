# syntax=docker/dockerfile:1.7
FROM eclipse-temurin:17-jdk-noble AS build
ARG SERVICE_NAME
WORKDIR /workspace
COPY gradlew gradlew.bat settings.gradle.kts build.gradle.kts gradle.properties .editorconfig ./
COPY gradle ./gradle
COPY contracts ./contracts
COPY services ./services
RUN chmod +x ./gradlew && ./gradlew :services:${SERVICE_NAME}:bootJar --no-daemon -x test

FROM eclipse-temurin:17-jre-noble
ARG SERVICE_NAME
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /workspace/services/${SERVICE_NAME}/build/libs/*.jar app.jar
ENV JAVA_OPTS="-XX:MaxRAMPercentage=72.0"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
