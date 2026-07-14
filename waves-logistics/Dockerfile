# waves-logistics 镜像。
# 构建上下文必须是 repo 根：
#   docker build -t waves-logistics -f waves-logistics/Dockerfile .

# ---------- Build stage ----------
FROM waves-base:local AS build
WORKDIR /src

COPY waves-logistics waves-logistics
RUN cd waves-logistics && mvn -B -q -DskipTests package

# ---------- Runtime stage ----------
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone
COPY --from=build /src/waves-logistics/target/waves-logistics-*.jar app.jar
# Flyway 迁移脚本：每服务独立子目录，运行时挂载到 /app/db/migration/waves-logistics
COPY db/migration/waves-logistics /app/db/migration/waves-logistics
ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8088
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
