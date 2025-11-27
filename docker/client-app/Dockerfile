# Dockerfile for client-app module (JavaFX GUI)
# Note: JavaFX applications may require additional setup for GUI in containers

FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /app

# Copy parent POM
COPY pom.xml .

# Copy common-lib (required dependency)
COPY common-lib/pom.xml ./common-lib/
COPY common-lib/src ./common-lib/src

# Copy client-app module
COPY client-app/pom.xml ./client-app/
COPY client-app/src ./client-app/src

# Create empty directories for other modules (Maven requires all modules from parent POM)
RUN mkdir -p file-server/src load-balancer/src aggregator/src host-manager/src log-aggregator/src && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>file-server</artifactId><packaging>pom</packaging></project>' > file-server/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>load-balancer</artifactId><packaging>pom</packaging></project>' > load-balancer/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>aggregator</artifactId><packaging>pom</packaging></project>' > aggregator/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>host-manager</artifactId><packaging>pom</packaging></project>' > host-manager/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>log-aggregator</artifactId><packaging>pom</packaging></project>' > log-aggregator/pom.xml

# Build only the required modules
RUN mvn clean install -pl common-lib,client-app -am -DskipTests

# Extract JavaFX modules from dependencies (platform-specific)
RUN mkdir -p /javafx-modules && \
    find ~/.m2/repository/org/openjfx -name "javafx-*-21-linux*.jar" -type f | xargs -I {} cp {} /javafx-modules/ && \
    find ~/.m2/repository/org/openjfx -name "javafx-*-21.jar" -type f ! -name "*-linux*.jar" | xargs -I {} cp {} /javafx-modules/ || true

# Runtime stage
FROM eclipse-temurin:21-jdk

WORKDIR /app

# Install X11, OpenGL, and display dependencies for JavaFX
# JavaFX requires native libraries for rendering and hardware acceleration
# Xvfb provides a virtual display for headless operation
RUN apt-get update && \
    (apt-get install -y \
        libx11-6 \
        libxext6 \
        libxrender1 \
        libxtst6 \
        libxi6 \
        libgtk-3-0 \
        xvfb \
        libgl1-mesa-glx \
        libglx-mesa0 \
        libegl1-mesa \
        libgles2-mesa || \
    apt-get install -y \
        libx11-6 \
        libxext6 \
        libxrender1 \
        libxtst6 \
        libxi6 \
        libgtk-3-0 \
        xvfb \
        libgl1 \
        libglx0 \
        libegl1 \
        libgles2) && \
    rm -rf /var/lib/apt/lists/*

# Copy JavaFX modules
COPY --from=build /javafx-modules /app/javafx-modules

# Copy the built JAR file
COPY --from=build /app/client-app/target/client-app-*.jar /app/client-app.jar

# Create database directory
RUN mkdir -p /app/data

# Create startup script that launches Xvfb and the Java application
RUN echo '#!/bin/sh\n\
# Start Xvfb in the background\n\
Xvfb :99 -screen 0 1024x768x24 -ac +extension GLX +render -noreset &\n\
XVFB_PID=$!\n\
export DISPLAY=:99\n\
\n\
# Wait for Xvfb to be ready\n\
sleep 2\n\
\n\
# Run the Java application\n\
java --module-path /app/javafx-modules --add-modules javafx.controls,javafx.fxml --add-opens javafx.graphics/com.sun.javafx.application=ALL-UNNAMED -jar /app/client-app.jar\n\
\n\
# Cleanup: kill Xvfb when Java app exits\n\
kill $XVFB_PID\n\
' > /app/start.sh && chmod +x /app/start.sh

# Run the startup script
# For GUI with X11 forwarding, override with: -e DISPLAY=$DISPLAY -v /tmp/.X11-unix:/tmp/.X11-unix
ENTRYPOINT ["/app/start.sh"]

# Volume mounts are defined in docker-compose.yml for database and user data
# VOLUME ["/app/data"]

# Future GUI options:
# - X11 forwarding: -e DISPLAY=$DISPLAY -v /tmp/.X11-unix:/tmp/.X11-unix
# - VNC server for remote access
# - Or run natively instead of in container
