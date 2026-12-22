
# ==========================================
# STAGE 1: BUILD SPRING BOOT APPLICATION
# ==========================================

FROM maven:3.9.9-eclipse-temurin-21 AS build

WORKDIR /app

COPY pom.xml .

RUN mvn dependency:go-offline -B

COPY src ./src

RUN mvn clean package -DskipTests -B


# ==========================================
# STAGE 2: PLAYWRIGHT + CHROMIUM
# ==========================================

FROM mcr.microsoft.com/playwright/java:v1.66.0-noble

WORKDIR /app

# Persistent resume mount point
RUN mkdir -p /app/data

# Playwright browser location
ENV PLAYWRIGHT_BROWSERS_PATH=/ms-playwright

# Copy Spring Boot JAR
COPY --from=build /app/target/*.jar /app/app.jar

# Java memory configuration
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -Djava.awt.headless=true"

EXPOSE 8088

ENTRYPOINT ["java", "-Xmx180m", "-Xms128m", "-XX:MaxMetaspaceSize=96m", "-XX:+UseSerialGC", "-jar", "/app/app.jar"]
