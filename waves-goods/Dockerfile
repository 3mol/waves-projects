# waves-goods 镜像。
# 构建上下文必须是 repo 根：
#   docker build -t waves-goods -f waves-goods/Dockerfile .

# ---------- Build stage ----------
FROM waves-base:local AS build
WORKDIR /src

# 业务服务源码
COPY waves-goods waves-goods
RUN cd waves-goods && mvn -B -q -DskipTests package

# ---------- Runtime stage ----------
FROM eclipse-temurin:25-jre
WORKDIR /app
RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone
COPY --from=build /src/waves-goods/target/waves-goods-*.jar app.jar
COPY db/migration/waves-goods /app/db/migration/waves-goods
ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
