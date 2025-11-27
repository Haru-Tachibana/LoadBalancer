# Dockerfile for common-lib module
# This is a library module, typically not run as a standalone container
# Included for completeness

FROM eclipse-temurin:21-jdk

WORKDIR /app

# Copy the built JAR file
COPY target/common-lib-*.jar /app/common-lib.jar

# Note: This is a library module, not a standalone service
# - ENTRYPOINT ["java", "-jar", "common-lib.jar"]
# - Health check endpoint
# - Environment variable configuration
