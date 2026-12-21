FROM eclipse-temurin:17-jre-jammy@sha256:2e23d4436b5716a6dda6c323d8b60838bb0f573f1689e5c3ad87c6a7088a20d4
WORKDIR /opt/daoapi
COPY --chown=10001:10001 target/dao-api-app.jar app.jar
ENV SPRING_PROFILES_ACTIVE=prod TZ=Asia/Shanghai
USER 10001:10001
ENTRYPOINT ["java","-XX:MaxRAMPercentage=60","-Dfile.encoding=UTF-8","-jar","app.jar"]
