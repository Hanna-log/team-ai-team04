# 서버 이미지: JDK 25로 빌드, JRE 25로 실행 (arm64·amd64 공식 이미지)
FROM eclipse-temurin:25.0.5.1_2-jdk-noble AS build
WORKDIR /src
COPY gradlew settings.gradle ./
COPY gradle gradle
COPY server/build.gradle server/build.gradle
RUN ./gradlew --no-daemon :server:dependencies > /dev/null
COPY server/src server/src
RUN ./gradlew --no-daemon :server:bootJar -x test
RUN cp server/build/libs/*.jar /tmp/app.jar && \
    java -Djarmode=tools -jar /tmp/app.jar extract --destination /extracted

FROM eclipse-temurin:25.0.5.1_2-jre-noble
WORKDIR /app
RUN useradd --system --uid 10001 teamai
RUN install -d -o teamai -g teamai -m 0750 /var/log/teamai-status
COPY --from=build /extracted/ /app/
COPY --chmod=0755 deploy/start-server.sh /app/start-server
USER teamai
EXPOSE 8080
ENTRYPOINT ["/app/start-server"]
