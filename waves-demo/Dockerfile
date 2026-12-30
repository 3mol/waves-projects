# waves-demo JVM JAR 镜像（Gradle 9.6.1，按需启停）。
# 构建上下文必须是 repo 根：
#   docker build -t waves-demo -f waves-demo/Dockerfile .

# ---------- Build stage ----------
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src

ARG WAVES_MAVEN_MIRROR=""
ENV WAVES_MAVEN_MIRROR=${WAVES_MAVEN_MIRROR}

COPY gradlew gradlew.bat gradle.properties settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
COPY waves-common/build.gradle.kts waves-common/build.gradle.kts
COPY waves-logging-starter/build.gradle.kts waves-logging-starter/build.gradle.kts
COPY waves-demo/build.gradle.kts waves-demo/build.gradle.kts
RUN chmod +x gradlew && \
    sed -n '/include(/,/)/p' settings.gradle.kts | grep -oE '":[^"]+"' | tr -d '"' | sed 's/^://' | tr ':' '/' | xargs mkdir -p && \
    ./gradlew --no-daemon :waves-demo:dependencies --configuration compileClasspath >/dev/null && \
    ./gradlew --no-daemon :waves-demo:dependencies --configuration runtimeClasspath >/dev/null

COPY waves-common waves-common
COPY waves-logging-starter waves-logging-starter
COPY waves-demo waves-demo

RUN ./gradlew --no-daemon :waves-demo:bootJar

# ---------- Runtime stage ----------
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone

COPY --from=build /src/waves-demo/build/libs/waves-demo.jar /app/app.jar

ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8093
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
