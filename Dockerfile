FROM maven:3.9.9-eclipse-temurin-17 AS build

WORKDIR /workspace
COPY . .
RUN ./mvnw -B -DskipTests package && cp target/bank-ms-yanki-*.jar /tmp/app.jar

FROM eclipse-temurin:17-jre-alpine

RUN apk add --no-cache curl
WORKDIR /app
COPY --from=build --chown=10001:10001 /tmp/app.jar app.jar
USER 10001:10001
EXPOSE 8085
HEALTHCHECK --interval=15s --timeout=5s --start-period=45s --retries=3 CMD curl --fail --silent http://127.0.0.1:8085/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
