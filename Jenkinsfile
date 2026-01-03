pipeline {
    agent any
    
    tools {
        maven 'Maven-3.9'
        jdk 'JDK-21'
    }
    
    // Automatic build triggers via SCM polling
    // Jenkins checks Olympus repository every ~2 minutes for new commits
    // When new commits are detected, build triggers automatically
    triggers {
        pollSCM('H/2 * * * *')  // Poll every ~2 minutes (H = hash to distribute load)
    }
    
    stages {
        stage('Checkout') {
            steps {
                echo 'Checking out code from Git repository...'
                checkout scm
            }
        }
        
        stage('Build') {
            steps {
                echo 'Building all modules with Maven...'
                sh './mvnw clean compile -DskipTests'
            }
        }
        
        stage('Test') {
            steps {
                echo 'Running unit tests...'
                sh './mvnw test'
            }
            post {
                always {
                    script {
                        // Try to publish test results, but don't fail if none exist
                        try {
                            junit '**/target/surefire-reports/*.xml'
                        } catch (Exception e) {
                            echo "No test report files found or error publishing: ${e.message}"
                            echo 'This is expected if no tests exist or tests did not generate reports.'
                        }
                    }
                }
            }
        }
        
        stage('Package') {
            steps {
                echo 'Packaging JAR files...'
                sh './mvnw package -DskipTests'
            }
        }
        
        stage('Build Docker Images') {
            steps {
                echo 'Building Docker images...'
                script {
                    // Install docker-compose if not available
                    sh '''
                        if ! command -v docker-compose &> /dev/null && ! docker compose version &> /dev/null; then
                            echo "Installing Docker CLI and docker-compose..."
                            apt-get update -qq
                            apt-get install -y -qq curl || true
                            # Install Docker CLI
                            if ! command -v docker &> /dev/null; then
                                curl -fsSL https://get.docker.com -o get-docker.sh
                                sh get-docker.sh || apt-get install -y -qq docker.io || true
                            fi
                            # Install docker-compose standalone
                            if ! command -v docker-compose &> /dev/null && ! docker compose version &> /dev/null; then
                                curl -L "https://github.com/docker/compose/releases/latest/download/docker-compose-$(uname -s)-$(uname -m)" -o /usr/local/bin/docker-compose
                                chmod +x /usr/local/bin/docker-compose || true
                            fi
                        fi
                    '''
                    // Try docker compose (newer syntax) first, fallback to docker-compose
                    // Run from workspace root where docker-compose.yml is located
                    sh '''
                        cd ${WORKSPACE}
                        if docker compose version &> /dev/null; then
                            docker compose build
                        elif command -v docker-compose &> /dev/null; then
                            docker-compose build
                        else
                            echo "ERROR: Neither 'docker compose' nor 'docker-compose' is available"
                            exit 1
                        fi
                    '''
                }
            }
        }
        
        stage('Integration Tests') {
            steps {
                echo 'Starting services for integration tests...'
                script {
                    // Run docker compose from the workspace root where docker-compose.yml is located
                    // Use a separate project name to avoid conflicts with main stack
                    sh '''
                        cd ${WORKSPACE}
                        echo "Current directory: $(pwd)"
                        echo "Checking if docker-compose.yml exists:"
                        ls -la docker-compose.yml || echo "docker-compose.yml not found"
                        echo "Checking if mosquitto.conf exists:"
                        ls -la docker/mqtt/mosquitto.conf || echo "mosquitto.conf not found"
                        # Use a separate project name and different ports for integration tests
                        export COMPOSE_PROJECT_NAME=loadbalancer-integration-test
                        # Clean up any existing containers from previous integration test runs only
                        # This will NOT affect the main stack (loadbalancer-main or loadbalancer)
                        # Create a temporary compose file with modified ports
                        if docker compose version &> /dev/null; then
                            docker compose -p loadbalancer-integration-test down || true
                            # Only stop containers that belong to the integration test project
                            docker ps --filter "name=loadbalancer-integration-test-" --format "{{.ID}}" | xargs -r docker stop || true
                            sleep 2
                            # Create a temporary compose file with different ports for integration tests
                            # Use sed to replace port mappings in the compose file
                            sed -e 's/"3306:3306"/"3307:3306"/g' \
                                -e 's/"1883:1883"/"1884:1883"/g' \
                                -e 's/"8080:8080"/"8086:8080"/g' \
                                -e 's/"9090:9090"/"9091:9090"/g' \
                                -e 's/"8090:8090"/"8091:8090"/g' \
                                -e 's/"8081:8081"/"8087:8081"/g' \
                                -e 's/"8082:8082"/"8088:8082"/g' \
                                -e 's/"8083:8083"/"8089:8083"/g' \
                                -e 's/"8084:8084"/"8092:8084"/g' \
                                -e 's/"3000:3000"/"3001:3000"/g' \
                                -e 's/"2222:22"/"2223:22"/g' \
                                docker-compose.yml > docker-compose.integration-temp.yml
                            # Exclude Jenkins service (it's already running the build)
                            docker compose -p loadbalancer-integration-test -f docker-compose.integration-temp.yml up -d --scale jenkins=0
                        elif command -v docker-compose &> /dev/null; then
                            docker-compose -p loadbalancer-integration-test down || true
                            docker ps --filter "name=loadbalancer-integration-test-" --format "{{.ID}}" | xargs -r docker stop || true
                            sleep 2
                            sed -e 's/"3306:3306"/"3307:3306"/g' \
                                -e 's/"1883:1883"/"1884:1883"/g' \
                                -e 's/"8080:8080"/"8086:8080"/g' \
                                -e 's/"9090:9090"/"9091:9090"/g' \
                                -e 's/"8090:8090"/"8091:8090"/g' \
                                -e 's/"8081:8081"/"8087:8081"/g' \
                                -e 's/"8082:8082"/"8088:8082"/g' \
                                -e 's/"8083:8083"/"8089:8083"/g' \
                                -e 's/"8084:8084"/"8092:8084"/g' \
                                -e 's/"3000:3000"/"3001:3000"/g' \
                                -e 's/"2222:22"/"2223:22"/g' \
                                docker-compose.yml > docker-compose.integration-temp.yml
                            docker-compose -p loadbalancer-integration-test -f docker-compose.integration-temp.yml up -d --scale jenkins=0
                        else
                            echo "ERROR: Neither 'docker compose' nor 'docker-compose' is available"
                            exit 1
                        fi
                    '''
                    sleep(time: 30, unit: 'SECONDS')
                    sh '''
                        cd ${WORKSPACE}
                        export COMPOSE_PROJECT_NAME=loadbalancer-integration-test
                        if docker compose version &> /dev/null; then
                            docker compose -p loadbalancer-integration-test -f docker-compose.integration-temp.yml ps || docker compose -p loadbalancer-integration-test ps
                        elif command -v docker-compose &> /dev/null; then
                            docker-compose -p loadbalancer-integration-test -f docker-compose.integration-temp.yml ps || docker-compose -p loadbalancer-integration-test ps
                        fi
                    '''
                }
            }
            post {
                always {
                    echo 'Stopping services...'
                    script {
                        sh '''
                            cd ${WORKSPACE}
                            export COMPOSE_PROJECT_NAME=loadbalancer-integration-test
                            if docker compose version &> /dev/null; then
                                docker compose -p loadbalancer-integration-test -f docker-compose.integration-temp.yml down || docker compose -p loadbalancer-integration-test down || true
                                rm -f docker-compose.integration-temp.yml || true
                            elif command -v docker-compose &> /dev/null; then
                                docker-compose -p loadbalancer-integration-test -f docker-compose.integration-temp.yml down || docker-compose -p loadbalancer-integration-test down || true
                                rm -f docker-compose.integration-temp.yml || true
                            fi
                        '''
                    }
                }
            }
        }
    }
    
    post {
        success {
            echo 'Pipeline succeeded!'
        }
        failure {
            echo 'Pipeline failed!'
        }
        always {
            script {
                // Archive artifacts before cleaning up
                try {
                    def jarFiles = sh(script: 'find . -name "*.jar" -path "*/target/*" -type f 2>/dev/null | head -20', returnStdout: true).trim()
                    if (jarFiles) {
                        echo "Found JAR files to archive:"
                        echo jarFiles
                        archiveArtifacts artifacts: '**/target/*.jar', fingerprint: true, allowEmptyArchive: true
                    } else {
                        echo "No JAR files found to archive (this is OK)"
                    }
                } catch (Exception e) {
                    echo "Warning: Error archiving artifacts: ${e.message}"
                    // Don't fail the build if archiving fails
                }
            }
            deleteDir()
        }
    }
}
