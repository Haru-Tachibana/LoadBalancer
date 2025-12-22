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
                        // Only publish test results if reports exist
                        def testResults = sh(
                            script: 'find . -name "*.xml" -path "*/target/surefire-reports/*" 2>/dev/null | head -1',
                            returnStatus: true
                        )
                        if (testResults == 0) {
                            junit '**/target/surefire-reports/*.xml'
                        } else {
                            echo 'No test report files found. Tests may not have been executed or no tests exist.'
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
