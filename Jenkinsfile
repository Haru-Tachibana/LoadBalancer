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
                sh 'mvn clean compile -DskipTests'
            }
        }
        
        stage('Test') {
            steps {
                echo 'Running unit tests...'
                sh 'mvn test'
            }
            post {
                always {
                    junit '**/target/surefire-reports/*.xml'
                }
            }
        }
        
        stage('Package') {
            steps {
                echo 'Packaging JAR files...'
                sh 'mvn package -DskipTests'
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
                echo 'Running integration tests...'
                // Add integration test commands here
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
            cleanWs()
        }
    }
}

