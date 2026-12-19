# Stage 1: Build the JAR
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn clean package -DskipTests -B

# Stage 2: Run the JAR with Playwright & Pre-installed Chromium
FROM mcr.microsoft.com/playwright/java:v1.49.0-noble
WORKDIR /app
RUN mkdir -p /app/data
COPY --from=build /app/target/*.jar app.jar

# Use standard Maven/Java CLI directly on unpacked classpath to install Chromium cleanly
RUN mkdir -p /tmp/extracted && \
    cd /tmp/extracted && \
    jar -xf /app/app.jar && \
    java -cp "BOOT-INF/classes:BOOT-INF/lib/*" com.microsoft.playwright.CLI install chromium && \
    rm -rf /tmp/extracted

ENV PLAYWRIGHT_BROWSERS_PATH=/ms-playwright
ENV PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1

EXPOSE 8088
ENTRYPOINT ["java", "-Xmx180m", "-Xms128m", "-XX:MaxMetaspaceSize=96m", "-XX:+UseSerialGC", "-jar", "app.jar"]
