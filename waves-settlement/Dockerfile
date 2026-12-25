# waves-settlement 镜像。
# 构建上下文必须是 repo 根：
#   docker build -t waves-settlement -f waves-settlement/Dockerfile .

# ---------- Build stage ----------
FROM waves-base:local AS build
WORKDIR /src

COPY waves-settlement waves-settlement
RUN cd waves-settlement && mvn -B -q -DskipTests package

# ---------- Runtime stage ----------
FROM eclipse-temurin:25-jre
WORKDIR /app
RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone
COPY --from=build /src/waves-settlement/target/waves-settlement-*.jar app.jar
# Flyway 迁移脚本：每服务独立子目录，运行时挂载到 /app/db/migration/waves-settlement
COPY db/migration/waves-settlement /app/db/migration/waves-settlement
ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
