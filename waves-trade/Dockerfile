# syntax=docker/dockerfile:1
# waves-trade 二合一模块化单体 JVM JAR 镜像（Gradle 9.6.1 双轨）。
# 构建上下文必须是 repo 根：
#   docker build -t waves-trade:jvm -f waves-trade/Dockerfile .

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
COPY clients/base-client/build.gradle.kts clients/base-client/build.gradle.kts
COPY clients/goods-client/build.gradle.kts clients/goods-client/build.gradle.kts
COPY clients/inventory-client/build.gradle.kts clients/inventory-client/build.gradle.kts
COPY clients/logistics-client/build.gradle.kts clients/logistics-client/build.gradle.kts
COPY clients/settlement-client/build.gradle.kts clients/settlement-client/build.gradle.kts
COPY waves-trade/goods/build.gradle.kts waves-trade/goods/build.gradle.kts
COPY waves-trade/order/build.gradle.kts waves-trade/order/build.gradle.kts
COPY waves-trade/build.gradle.kts waves-trade/build.gradle.kts
RUN --mount=type=cache,target=/root/.gradle chmod +x gradlew && \
    sed -n '/include(/,/)/p' settings.gradle.kts | grep -oE '":[^"]+"' | tr -d '"' | sed 's/^://' | tr ':' '/' | xargs mkdir -p && \
    ./gradlew --no-daemon :waves-trade:dependencies --configuration compileClasspath >/dev/null && \
    ./gradlew --no-daemon :waves-trade:dependencies --configuration runtimeClasspath >/dev/null

COPY waves-common waves-common
COPY waves-logging-starter waves-logging-starter
COPY waves-eventing waves-eventing
COPY clients clients
COPY waves-trade waves-trade

RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon :waves-trade:bootJar

# ---------- Runtime stage ----------
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone

COPY --from=build /src/waves-trade/build/libs/waves-trade.jar /app/waves-trade.jar

COPY db/migration/waves-goods /app/db/migration/waves-goods
COPY db/migration/waves-order /app/db/migration/waves-order

ENV TZ=Asia/Shanghai \
    SPRING_PROFILES_ACTIVE=db \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/waves-trade.jar"]
