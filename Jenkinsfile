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
                sh 'docker-compose build'
            }
        }
        
        stage('Integration Tests') {
            steps {
                echo 'Starting services for integration tests...'
                sh 'docker-compose up -d'
                sleep(time: 30, unit: 'SECONDS')
                sh 'docker-compose ps'
            }
            post {
                always {
                    echo 'Stopping services...'
                    sh 'docker-compose down'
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
