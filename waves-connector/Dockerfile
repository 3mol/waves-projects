# syntax=docker/dockerfile:1
# waves-connector JVM JAR 镜像（原 waves-order-sync，Gradle 9.6.1）。
# 构建上下文必须是 repo 根：
#   docker build -t waves-connector -f waves-connector/Dockerfile .

# ---------- Build stage ----------
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src

ARG WAVES_MAVEN_MIRROR=""
ENV WAVES_MAVEN_MIRROR=${WAVES_MAVEN_MIRROR}

COPY gradlew gradlew.bat gradle.properties settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
COPY waves-common/build.gradle.kts waves-common/build.gradle.kts
COPY waves-logging-starter/build.gradle.kts waves-logging-starter/build.gradle.kts
COPY waves-eventing/build.gradle.kts waves-eventing/build.gradle.kts
COPY waves-connector/sync-spi/build.gradle.kts waves-connector/sync-spi/build.gradle.kts
COPY waves-connector/sync-platform-medusa/build.gradle.kts waves-connector/sync-platform-medusa/build.gradle.kts
COPY waves-connector/sync-platform-mock/build.gradle.kts waves-connector/sync-platform-mock/build.gradle.kts
COPY waves-connector/sync-platform-amazon/build.gradle.kts waves-connector/sync-platform-amazon/build.gradle.kts
COPY waves-connector/sync-app/build.gradle.kts waves-connector/sync-app/build.gradle.kts
RUN --mount=type=cache,target=/root/.gradle chmod +x gradlew && \
    sed -n '/include(/,/)/p' settings.gradle.kts | grep -oE '":[^"]+"' | tr -d '"' | sed 's/^://' | tr ':' '/' | xargs mkdir -p && \
    ./gradlew --no-daemon :waves-connector:sync-app:dependencies --configuration compileClasspath >/dev/null && \
    ./gradlew --no-daemon :waves-connector:sync-app:dependencies --configuration runtimeClasspath >/dev/null

COPY waves-common waves-common
COPY waves-logging-starter waves-logging-starter
COPY waves-eventing waves-eventing
COPY waves-connector waves-connector

RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon :waves-connector:sync-app:bootJar

# ---------- Runtime stage ----------
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone

COPY --from=build /src/waves-connector/sync-app/build/libs/waves-connector.jar /app/app.jar
COPY db/migration/waves-connector /app/db/migration/waves-connector

ENV TZ=Asia/Shanghai \
    SPRING_PROFILES_ACTIVE=db \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
