FROM maven:3.10.2-eclipse-temurin-27 AS build
WORKDIR /workspace
COPY pom.xml .
COPY triage-service/pom.xml triage-service/pom.xml
COPY assistant-service/pom.xml assistant-service/pom.xml
COPY triage-service/src triage-service/src
RUN mvn -B -q -pl triage-service -am -DskipTests package
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --chown=10001:10001 --from=build /workspace/triage-service/target/triage-service-1.0.0-SNAPSHOT.jar app.jar
USER 10001:10001
ENTRYPOINT ["java","-jar","/app/app.jar"]
