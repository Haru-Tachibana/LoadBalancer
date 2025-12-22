# Dockerfile for aggregator module

FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /app

# Copy parent POM
COPY pom.xml .

# Copy common-lib (required dependency)
COPY common-lib/pom.xml ./common-lib/
COPY common-lib/src ./common-lib/src

# Copy aggregator module
COPY aggregator/pom.xml ./aggregator/
COPY aggregator/src ./aggregator/src

# Create empty directories for other modules (Maven requires all modules from parent POM)
RUN mkdir -p file-server/src load-balancer/src host-manager/src client-app/src log-aggregator/src && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>file-server</artifactId><packaging>pom</packaging></project>' > file-server/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>load-balancer</artifactId><packaging>pom</packaging></project>' > load-balancer/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>host-manager</artifactId><packaging>pom</packaging></project>' > host-manager/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>client-app</artifactId><packaging>pom</packaging></project>' > client-app/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>log-aggregator</artifactId><packaging>pom</packaging></project>' > log-aggregator/pom.xml

# Build only the required modules
RUN mvn clean install -pl common-lib,aggregator -am -DskipTests

# Runtime stage
FROM eclipse-temurin:21-jdk

WORKDIR /app

# Install curl for health checks
RUN apt-get update && apt-get install -y curl && rm -rf /var/lib/apt/lists/*

# Copy the built fat JAR file (shade plugin replaces the original JAR)
COPY --from=build /app/aggregator/target/aggregator-*.jar /app/aggregator.jar

# Expose port
EXPOSE 8090

# Run the application
ENTRYPOINT ["java", "-jar", "aggregator.jar"]

# Health check
HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
  CMD curl -f http://localhost:8090/health || exit 1
# HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --retries=3 \
#   CMD curl -f http://localhost:8090/health || exit 1
