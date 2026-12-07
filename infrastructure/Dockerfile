FROM maven:3.10.2-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY pom.xml ./
COPY contracts/pom.xml contracts/pom.xml
COPY services/ingest-service/pom.xml services/ingest-service/pom.xml
COPY services/classification-service/pom.xml services/classification-service/pom.xml
COPY services/persistence-service/pom.xml services/persistence-service/pom.xml
COPY contracts/src/main/ contracts/src/main/
COPY services/ingest-service/src/main/ services/ingest-service/src/main/
COPY services/classification-service/src/main/ services/classification-service/src/main/
COPY services/persistence-service/src/main/ services/persistence-service/src/main/

RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    mvn --batch-mode --no-transfer-progress -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre AS runtime
WORKDIR /app
USER 10001:10001

FROM runtime AS ingest-service
COPY --from=build /workspace/services/ingest-service/target/quarkus-app/ ./
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "/app/quarkus-run.jar"]

FROM runtime AS classification-service
COPY --from=build /workspace/services/classification-service/target/classification-service-1.0.0-SNAPSHOT.jar ./service.jar
EXPOSE 8083
ENTRYPOINT ["java", "-jar", "/app/service.jar"]

FROM runtime AS persistence-service
COPY --from=build /workspace/services/persistence-service/target/persistence-service-1.0.0-SNAPSHOT.jar ./service.jar
EXPOSE 8084
ENTRYPOINT ["java", "-jar", "/app/service.jar"]
