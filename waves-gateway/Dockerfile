# waves-gateway 镜像（Spring Cloud Gateway / WebFlux）。
# 构建上下文必须是 repo 根：
#   docker build -t waves-gateway -f waves-gateway/Dockerfile .

# ---------- Build stage ----------
FROM waves-base:local AS build
WORKDIR /src

COPY waves-gateway waves-gateway
RUN cd waves-gateway && mvn -B -q -DskipTests package

# ---------- Runtime stage ----------
# gateway 是 WebFlux 反应式应用，JRE 即可（不需要 Netty native epoll）
FROM eclipse-temurin:25-jre
WORKDIR /app
RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone
COPY --from=build /src/waves-gateway/target/waves-gateway-*.jar app.jar
ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
