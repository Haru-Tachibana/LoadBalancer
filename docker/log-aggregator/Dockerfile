# Dockerfile for log-aggregator module

FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /app

# Copy parent POM
COPY pom.xml .

# Copy common-lib (required dependency)
COPY common-lib/pom.xml ./common-lib/
COPY common-lib/src ./common-lib/src

# Copy log-aggregator module
COPY log-aggregator/pom.xml ./log-aggregator/
COPY log-aggregator/src ./log-aggregator/src

# Create empty directories for other modules (Maven requires all modules from parent POM)
RUN mkdir -p file-server/src load-balancer/src aggregator/src host-manager/src client-app/src && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>file-server</artifactId><packaging>pom</packaging></project>' > file-server/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>load-balancer</artifactId><packaging>pom</packaging></project>' > load-balancer/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>aggregator</artifactId><packaging>pom</packaging></project>' > aggregator/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>host-manager</artifactId><packaging>pom</packaging></project>' > host-manager/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>client-app</artifactId><packaging>pom</packaging></project>' > client-app/pom.xml

# Build log-aggregator and its dependencies
RUN mvn clean install -pl common-lib,log-aggregator -am -DskipTests

# Runtime stage
FROM eclipse-temurin:21-jre

WORKDIR /app

# Create logs directory
RUN mkdir -p /var/logs/cloud-storage

# Copy the built JAR file
COPY --from=build /app/log-aggregator/target/log-aggregator-*.jar /app/log-aggregator.jar

# Expose HTTP API port
EXPOSE 9090

# Volume for persistent log storage
VOLUME ["/var/logs/cloud-storage"]

# Run the log aggregator service
ENTRYPOINT ["java", "-jar", "/app/log-aggregator.jar"]
