# Dockerfile for file-server module

FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /app

# Copy parent POM
COPY pom.xml .

# Copy common-lib (required dependency)
COPY common-lib/pom.xml ./common-lib/
COPY common-lib/src ./common-lib/src

# Copy file-server module
COPY file-server/pom.xml ./file-server/
COPY file-server/src ./file-server/src

# Create empty directories for other modules (Maven requires all modules from parent POM)
RUN mkdir -p aggregator/src load-balancer/src host-manager/src client-app/src log-aggregator/src && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>aggregator</artifactId><packaging>pom</packaging></project>' > aggregator/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>load-balancer</artifactId><packaging>pom</packaging></project>' > load-balancer/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>host-manager</artifactId><packaging>pom</packaging></project>' > host-manager/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>client-app</artifactId><packaging>pom</packaging></project>' > client-app/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>log-aggregator</artifactId><packaging>pom</packaging></project>' > log-aggregator/pom.xml

# Build only the required modules
RUN mvn clean install -pl common-lib,file-server -am -DskipTests

# Runtime stage
FROM eclipse-temurin:21-jdk

WORKDIR /app

# Install curl for health checks
RUN apt-get update && apt-get install -y curl && rm -rf /var/lib/apt/lists/*

# Copy the built fat JAR file (shade plugin replaces the original JAR)
COPY --from=build /app/file-server/target/file-server-*.jar /app/file-server.jar

# Expose port (will be overridden by environment variable)
EXPOSE 8081

# Run the application
ENTRYPOINT ["java", "-jar", "file-server.jar"]

# Health check
HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
  CMD curl -f http://localhost:${SERVER_PORT:-8081}/health || exit 1
