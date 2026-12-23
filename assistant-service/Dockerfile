FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml .
COPY triage-service/pom.xml triage-service/pom.xml
COPY assistant-service/pom.xml assistant-service/pom.xml
COPY assistant-service/src assistant-service/src
RUN mvn -B -q -pl assistant-service -am -DskipTests package
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/assistant-service/target/assistant-service-1.0.0-SNAPSHOT.jar app.jar
ENTRYPOINT ["java","-jar","/app/app.jar"]
