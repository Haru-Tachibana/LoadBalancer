pipeline {
    agent any
    
    tools {
        maven 'Maven-3.9'
        jdk 'JDK-21'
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
                    sh '''
                        cd ${WORKSPACE}
                        echo "Current directory: $(pwd)"
                        echo "Checking if docker-compose.yml exists:"
                        ls -la docker-compose.yml || echo "docker-compose.yml not found"
                        echo "Checking if mosquitto.conf exists:"
                        ls -la docker/mqtt/mosquitto.conf || echo "mosquitto.conf not found"
                        # Clean up any existing containers from previous runs
                        if docker compose version &> /dev/null; then
                            docker compose down || true
                            docker compose up -d
                        elif command -v docker-compose &> /dev/null; then
                            docker-compose down || true
                            docker-compose up -d
                        else
                            echo "ERROR: Neither 'docker compose' nor 'docker-compose' is available"
                            exit 1
                        fi
                    '''
                    sleep(time: 30, unit: 'SECONDS')
                    sh '''
                        cd ${WORKSPACE}
                        if docker compose version &> /dev/null; then
                            docker compose ps
                        elif command -v docker-compose &> /dev/null; then
                            docker-compose ps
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
                            if docker compose version &> /dev/null; then
                                docker compose down || true
                            elif command -v docker-compose &> /dev/null; then
                                docker-compose down || true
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
            archiveArtifacts artifacts: '**/target/*.jar', fingerprint: true
        }
        failure {
            echo 'Pipeline failed!'
        }
        always {
            deleteDir()
        }
    }
}
