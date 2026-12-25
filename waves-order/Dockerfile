# waves-order 镜像。
# 构建上下文必须是 repo 根：
#   docker build -t waves-order -f waves-order/Dockerfile .

# ---------- Build stage ----------
FROM waves-base:local AS build
WORKDIR /src

COPY waves-order waves-order
RUN cd waves-order && mvn -B -q -DskipTests package

# ---------- Runtime stage ----------
FROM eclipse-temurin:25-jre
WORKDIR /app
RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone
COPY --from=build /src/waves-order/target/waves-order-*.jar app.jar
# Flyway 迁移脚本：每服务独立子目录，运行时挂载到 /app/db/migration/waves-order
COPY db/migration/waves-order /app/db/migration/waves-order
ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
