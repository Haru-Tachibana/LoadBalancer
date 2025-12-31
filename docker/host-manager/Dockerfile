# Dockerfile for host-manager module

FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /app

# Copy parent POM
COPY pom.xml .

# Copy common-lib (required dependency)
COPY common-lib/pom.xml ./common-lib/
COPY common-lib/src ./common-lib/src

# Copy host-manager module
COPY host-manager/pom.xml ./host-manager/
COPY host-manager/src ./host-manager/src

# Create empty directories for other modules (Maven requires all modules from parent POM)
RUN mkdir -p file-server/src load-balancer/src aggregator/src client-app/src log-aggregator/src && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>file-server</artifactId><packaging>pom</packaging></project>' > file-server/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>load-balancer</artifactId><packaging>pom</packaging></project>' > load-balancer/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>aggregator</artifactId><packaging>pom</packaging></project>' > aggregator/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>client-app</artifactId><packaging>pom</packaging></project>' > client-app/pom.xml && \
    echo '<?xml version="1.0"?><project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><parent><groupId>com.cloudstorage</groupId><artifactId>cloud-storage-monorepo</artifactId><version>1.0.0-SNAPSHOT</version></parent><artifactId>log-aggregator</artifactId><packaging>pom</packaging></project>' > log-aggregator/pom.xml

# Build only the required modules
RUN mvn clean install -pl common-lib,host-manager -am -DskipTests

# Runtime stage
FROM eclipse-temurin:21-jdk

WORKDIR /app

# Install Docker CLI and Docker Compose for container management
RUN apt-get update && \
    apt-get install -y \
        curl \
        ca-certificates \
        gnupg \
        lsb-release && \
    # Add Docker's official GPG key
    install -m 0755 -d /etc/apt/keyrings && \
    curl -fsSL https://download.docker.com/linux/ubuntu/gpg | gpg --dearmor -o /etc/apt/keyrings/docker.gpg && \
    chmod a+r /etc/apt/keyrings/docker.gpg && \
    # Add Docker repository (Ubuntu, not Debian)
    echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo "$VERSION_CODENAME") stable" | tee /etc/apt/sources.list.d/docker.list > /dev/null && \
    # Install Docker CLI and Docker Compose plugin
    apt-get update && \
    apt-get install -y docker-ce-cli docker-compose-plugin && \
    # Verify installation
    docker --version && \
    docker compose version && \
    # Clean up
    rm -rf /var/lib/apt/lists/*

# Copy the built fat JAR file (shade plugin replaces the original JAR)
COPY --from=build /app/host-manager/target/host-manager-*.jar /app/host-manager.jar

# Run the application
ENTRYPOINT ["java", "-jar", "host-manager.jar"]

# Health check
HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
  CMD ps aux | grep -v grep | grep HostManager || exit 1
# HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --retries=3 \
#   CMD java -cp host-manager.jar com.cloudstorage.hostmanager.HealthCheck || exit 1

# Note: Mount Docker socket for container management in production:
# VOLUME ["/var/run/docker.sock"]
