# syntax=docker/dockerfile:1
# waves-supply-chain 五合一模块化单体 JVM JAR 镜像（Gradle 9.6.1 双轨试点）。
# 构建上下文必须是 repo 根：
#   docker build -t waves-supply-chain:jvm -f waves-supply-chain/Dockerfile .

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
COPY waves-supply-chain/inventory/build.gradle.kts waves-supply-chain/inventory/build.gradle.kts
COPY waves-supply-chain/purchase/build.gradle.kts waves-supply-chain/purchase/build.gradle.kts
COPY waves-supply-chain/transfer/build.gradle.kts waves-supply-chain/transfer/build.gradle.kts
COPY waves-supply-chain/logistics/build.gradle.kts waves-supply-chain/logistics/build.gradle.kts
COPY waves-supply-chain/settlement/build.gradle.kts waves-supply-chain/settlement/build.gradle.kts
COPY waves-supply-chain/build.gradle.kts waves-supply-chain/build.gradle.kts
RUN --mount=type=cache,target=/root/.gradle chmod +x gradlew && \
    sed -n '/include(/,/)/p' settings.gradle.kts | grep -oE '":[^"]+"' | tr -d '"' | sed 's/^://' | tr ':' '/' | xargs mkdir -p && \
    ./gradlew --no-daemon :waves-supply-chain:dependencies --configuration compileClasspath >/dev/null && \
    ./gradlew --no-daemon :waves-supply-chain:dependencies --configuration runtimeClasspath >/dev/null

COPY waves-common waves-common
COPY waves-logging-starter waves-logging-starter
COPY waves-eventing waves-eventing
COPY clients clients
COPY waves-supply-chain waves-supply-chain

RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon :waves-supply-chain:bootJar

# ---------- Runtime stage ----------
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone

COPY --from=build /src/waves-supply-chain/build/libs/waves-supply-chain.jar /app/waves-supply-chain.jar

COPY db/migration/waves-inventory /app/db/migration/waves-inventory
COPY db/migration/waves-purchase /app/db/migration/waves-purchase
COPY db/migration/waves-transfer /app/db/migration/waves-transfer
COPY db/migration/waves-logistics /app/db/migration/waves-logistics
COPY db/migration/waves-settlement /app/db/migration/waves-settlement

ENV TZ=Asia/Shanghai \
    SPRING_PROFILES_ACTIVE=db \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/waves-supply-chain.jar"]
