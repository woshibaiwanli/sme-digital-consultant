# 后端多阶段构建（构建用 Maven+JDK21，运行用 JRE21）
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
COPY config ./config
RUN mvn -B -q package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd -r -u 10001 appuser && mkdir -p /app/data/uploads && chown -R appuser /app
COPY --from=build /app/target/sme-backend-0.1.0.jar app.jar
USER appuser
ENV TZ=Asia/Shanghai
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
