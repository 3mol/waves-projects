# syntax=docker/dockerfile:1
# waves-task JVM JAR 镜像（Gradle 9.6.1）。
# 构建上下文必须是 repo 根：
#   docker build -t waves-task -f waves-task/Dockerfile .

# ---------- Build stage ----------
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src

ARG WAVES_MAVEN_MIRROR=""
ENV WAVES_MAVEN_MIRROR=${WAVES_MAVEN_MIRROR}

COPY gradlew gradlew.bat gradle.properties settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
COPY waves-common/build.gradle.kts waves-common/build.gradle.kts
COPY waves-logging-starter/build.gradle.kts waves-logging-starter/build.gradle.kts
COPY clients/goods-client/build.gradle.kts clients/goods-client/build.gradle.kts
COPY waves-task/build.gradle.kts waves-task/build.gradle.kts
RUN --mount=type=cache,target=/root/.gradle chmod +x gradlew && \
    sed -n '/include(/,/)/p' settings.gradle.kts | grep -oE '":[^"]+"' | tr -d '"' | sed 's/^://' | tr ':' '/' | xargs mkdir -p && \
    ./gradlew --no-daemon :waves-task:dependencies --configuration compileClasspath >/dev/null && \
    ./gradlew --no-daemon :waves-task:dependencies --configuration runtimeClasspath >/dev/null

COPY waves-common waves-common
COPY waves-logging-starter waves-logging-starter
COPY clients/goods-client clients/goods-client
COPY waves-task waves-task

RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon :waves-task:bootJar

# ---------- Runtime stage ----------
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone

COPY --from=build /src/waves-task/build/libs/waves-task.jar /app/app.jar
COPY db/migration/waves-task /app/db/migration/waves-task

ENV TZ=Asia/Shanghai \
    SPRING_PROFILES_ACTIVE=db \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai" \
    WAVES_TASK_STORAGE_LOCAL_DIR=/app/data/task-files
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
