pipeline {
    agent any

    options {
        timestamps()
        disableConcurrentBuilds()
        timeout(time: 20, unit: 'MINUTES')
    }

    stages {
        stage('Test') {
            steps {
                sh './gradlew --no-daemon test'
            }
        }

        stage('Build Plugin') {
            steps {
                sh './gradlew --no-daemon buildPlugin'
            }
        }

        stage('Security Artifact Check') {
            steps {
                sh '''
                    if grep -rnE "(STAC_API_KEY|CRJ_API_KEY|sk-[A-Za-z0-9]{16,}|trystac\\.com)" src/main/; then
                        echo "ERRO: padrao proibido encontrado no codigo-fonte!"
                        exit 1
                    fi
                '''
            }
        }
    }

    post {
        always {
            archiveArtifacts artifacts: 'build/distributions/*.zip', allowEmptyArchive: true
        }
    }
}
