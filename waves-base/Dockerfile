# waves-base 镜像（基础数据中心：数据字典与平台多店铺主数据）。
# 构建上下文必须是 repo 根：
#   docker build -t waves-base -f waves-base/Dockerfile .

# ---------- Build stage ----------
FROM waves-base:local AS build
WORKDIR /src

COPY waves-base waves-base
RUN cd waves-base && mvn -B -q -DskipTests package

# ---------- Runtime stage ----------
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone
COPY --from=build /src/waves-base/target/waves-base-*.jar app.jar
COPY db/migration/waves-base /app/db/migration/waves-base
ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8084
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
