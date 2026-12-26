# waves-order-sync 镜像（5 子模块聚合构建，产物仍为 waves-order-sync 镜像）。
# 构建上下文必须是 repo 根：
#   docker build -t waves-order-sync -f waves-order-sync/Dockerfile .

# ---------- Build stage ----------
FROM waves-base:local AS build
WORKDIR /src

COPY waves-order-sync waves-order-sync
RUN mvn -B -q -f waves-order-sync/pom.xml -DskipTests install

# ---------- Runtime stage ----------
FROM eclipse-temurin:25-jre
WORKDIR /app
RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone
COPY --from=build /src/waves-order-sync/sync-app/target/waves-order-sync.jar app.jar
COPY db/migration/waves-order-sync /app/db/migration/waves-order-sync
ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
