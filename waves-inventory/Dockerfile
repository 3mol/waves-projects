# waves-inventory 镜像。
# 构建上下文必须是 repo 根：
#   docker build -t waves-inventory -f waves-inventory/Dockerfile .

# ---------- Build stage ----------
FROM waves-base:local AS build
WORKDIR /src

COPY waves-inventory waves-inventory
RUN cd waves-inventory && mvn -B -q -DskipTests package

# ---------- Runtime stage ----------
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone
COPY --from=build /src/waves-inventory/target/waves-inventory-*.jar app.jar
COPY db/migration/waves-inventory /app/db/migration/waves-inventory
ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8086
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
