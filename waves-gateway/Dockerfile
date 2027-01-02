# syntax=docker/dockerfile:1
# waves-gateway JVM JAR 镜像（Spring Cloud Gateway / WebFlux，Gradle 9.6.1）。
# 构建上下文必须是 repo 根：
#   docker build -t waves-gateway -f waves-gateway/Dockerfile .

# ---------- Build stage ----------
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src

ARG WAVES_MAVEN_MIRROR=""
ENV WAVES_MAVEN_MIRROR=${WAVES_MAVEN_MIRROR}

COPY gradlew gradlew.bat gradle.properties settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
COPY waves-common/build.gradle.kts waves-common/build.gradle.kts
COPY waves-gateway/build.gradle.kts waves-gateway/build.gradle.kts
RUN --mount=type=cache,target=/root/.gradle chmod +x gradlew && \
    sed -n '/include(/,/)/p' settings.gradle.kts | grep -oE '":[^"]+"' | tr -d '"' | sed 's/^://' | tr ':' '/' | xargs mkdir -p && \
    ./gradlew --no-daemon :waves-gateway:dependencies --configuration compileClasspath >/dev/null && \
    ./gradlew --no-daemon :waves-gateway:dependencies --configuration runtimeClasspath >/dev/null

COPY waves-common waves-common
COPY waves-gateway waves-gateway

RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon :waves-gateway:bootJar

# ---------- Runtime stage ----------
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone

COPY --from=build /src/waves-gateway/build/libs/waves-gateway.jar /app/app.jar

ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
