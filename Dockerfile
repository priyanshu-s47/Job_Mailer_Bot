# Stage 1: Build the Spring Boot JAR
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn clean package -DskipTests -B

# Stage 2: Official Microsoft Playwright Java image (Pre-installed Chromium + Drivers + Java 21)
FROM https://microsoft.com/playwright/java:v1.49.0-noble
WORKDIR /app

RUN mkdir -p /app/data/resumes
COPY --from=build /app/target/*.jar app.jar

EXPOSE 8088
ENTRYPOINT ["java", "-Xmx420m", "-jar", "app.jar"]
