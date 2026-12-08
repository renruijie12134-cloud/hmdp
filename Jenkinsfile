pipeline {
    agent {
        node {
            label ''
            customWorkspace '/Users/laibunicidefangcheng/jenkins-deploy/hmdp'
        }
    }

    environment {
        PATH = "/opt/homebrew/bin:/usr/local/bin:/Applications/Docker.app/Contents/Resources/bin:${env.PATH}"
        COMPOSE_PROJECT_NAME = 'hmdp-jenkins'
        HMDP_WEB_PORT = '18080'
        HMDP_API_PORT = '18081'
    }

    options {
        disableConcurrentBuilds()
        timeout(time: 45, unit: 'MINUTES')
        buildDiscarder(logRotator(numToKeepStr: '10'))
    }

    triggers {
        pollSCM('H/5 * * * *')
    }

    stages {
        stage('检查环境') {
            steps {
                sh '''
                    set -eu
                    git --version
                    docker info >/dev/null
                    docker compose version
                    test -f dev/docker-compose.yml
                    test -f dev/docker-compose.local.yml
                    test -d ../nginx-1.18.0/html/hmdp/imgs
                '''
            }
        }

        stage('构建后端') {
            steps {
                sh '''
                    set -eu
                    docker volume create hmdp-jenkins_maven-cache
                    docker run --rm \
                      -v "$WORKSPACE:/workspace" \
                      -v hmdp-jenkins_maven-cache:/root/.m2 \
                      -w /workspace \
                      maven:3.9-eclipse-temurin-8 \
                      mvn -B -ntp -DskipTests package
                '''
            }
        }

        stage('保存 JAR') {
            steps {
                archiveArtifacts(
                    artifacts: 'target/hm-dianping-0.0.1-SNAPSHOT.jar',
                    fingerprint: true
                )
            }
        }

        stage('部署到 Mac') {
            steps {
                sh '''
                    set -eu
                    docker compose -p hmdp-jenkins \
                      -f dev/docker-compose.yml -f dev/docker-compose.local.yml up -d

                    docker compose -p hmdp-jenkins \
                      -f dev/docker-compose.yml -f dev/docker-compose.local.yml \
                      up -d --no-deps --force-recreate java web
                '''
            }
        }

        stage('检查服务') {
            steps {
                sh '''
                    set -eu
                    for attempt in $(seq 1 90); do
                      if curl -fsS --max-time 5 \
                        http://127.0.0.1:18080/api/actuator/health \
                        > /dev/null; then
                        echo "点评服务已就绪"
                        curl -fsS --max-time 5 \
                          http://127.0.0.1:18080/api/shop-type/list
                        exit 0
                      fi
                      sleep 5
                    done

                    echo "服务启动超时，请检查日志"
                    docker compose -p hmdp-jenkins \
                      -f dev/docker-compose.yml -f dev/docker-compose.local.yml ps -a
                    exit 1
                '''
            }
        }
    }
}
