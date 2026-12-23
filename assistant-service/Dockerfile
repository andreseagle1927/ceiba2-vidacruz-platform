FROM eclipse-temurin:21-jre
WORKDIR /app
COPY assistant-service/target/*.jar app.jar
ENTRYPOINT ["java","-jar","/app/app.jar"]
