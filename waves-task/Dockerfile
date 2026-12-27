# waves-task 镜像。
# 构建上下文必须是 repo 根：
#   docker build -t waves-task -f waves-task/Dockerfile .

# ---------- Build stage ----------
FROM waves-base:local AS build
WORKDIR /src

COPY waves-task waves-task
RUN cd waves-task && mvn -B -q -DskipTests package

# ---------- Runtime stage ----------
FROM eclipse-temurin:25-jre
WORKDIR /app
RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone
# waves-task 运行时在 /app/data 写产物 xlsx，挂载出去
COPY --from=build /src/waves-task/target/waves-task-*.jar app.jar
# Flyway 迁移脚本：每服务独立子目录，运行时挂载到 /app/db/migration/waves-task
COPY db/migration/waves-task /app/db/migration/waves-task
ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai" \
    WAVES_TASK_STORAGE_LOCAL_DIR=/app/data/task-files
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
