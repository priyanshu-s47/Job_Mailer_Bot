# Stage 1: Build the JAR
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn clean package -DskipTests -B

# Stage 2: Run the JAR with Playwright & Pre-installed Chromium
FROM mcr.microsoft.com/playwright/java:v1.49.0-noble
WORKDIR /app
RUN mkdir -p /app/data /app/pw-driver
COPY --from=build /app/target/*.jar app.jar

# Locate playwright.sh inside driver-bundle.jar, copy its folder to /app/pw-driver, and install Chromium
RUN mkdir -p /tmp/extracted /tmp/bundle && \
    cd /tmp/extracted && \
    jar -xf /app/app.jar && \
    cd /tmp/bundle && \
    jar -xf /tmp/extracted/BOOT-INF/lib/driver-bundle-1.49.0.jar && \
    DRIVER_DIR=$(dirname "$(find /tmp/bundle -name 'playwright.sh' | head -n 1)") && \
    cp -r "$DRIVER_DIR"/* /app/pw-driver/ && \
    chmod -R +x /app/pw-driver && \
    /app/pw-driver/playwright.sh install chromium && \
    rm -rf /tmp/extracted /tmp/bundle

ENV PLAYWRIGHT_BROWSERS_PATH=/ms-playwright
ENV PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1

EXPOSE 8088
ENTRYPOINT ["java", "-Xmx180m", "-Xms128m", "-XX:MaxMetaspaceSize=96m", "-XX:+UseSerialGC", "-Dplaywright.cli.dir=/app/pw-driver", "-jar", "app.jar"]
