FROM maven:3.10.2-eclipse-temurin-27 AS build
WORKDIR /workspace
COPY pom.xml .
COPY triage-service/pom.xml triage-service/pom.xml
COPY assistant-service/pom.xml assistant-service/pom.xml
COPY assistant-service/src assistant-service/src
RUN mvn -B -q -pl assistant-service -am -DskipTests package
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --chown=10001:10001 --from=build /workspace/assistant-service/target/assistant-service-1.0.0-SNAPSHOT.jar app.jar
USER 10001:10001
ENTRYPOINT ["java","-jar","/app/app.jar"]
