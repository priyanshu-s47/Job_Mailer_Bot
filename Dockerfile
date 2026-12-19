# Stage 1: Build the JAR
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn clean package -DskipTests -B

# Stage 2: Run the JAR with Playwright & Pre-installed Chromium
FROM mcr.microsoft.com/playwright/java:v1.65.2-noble
WORKDIR /app
RUN mkdir -p /app/data
COPY --from=build /app/target/*.jar app.jar

# Pre-install Chromium inside the Docker image so runtime never fails
RUN java -cp app.jar -Dloader.main=com.microsoft.playwright.CLI org.springframework.boot.loader.launch.PropertiesLauncher install chromium

EXPOSE 8088
ENTRYPOINT ["java", "-Xmx280m", "-jar", "app.jar"]
s