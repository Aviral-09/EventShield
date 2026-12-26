FROM maven:3.9.11-eclipse-temurin-21 AS build
ARG MODULE
WORKDIR /app
COPY pom.xml .
COPY eventshield-service/pom.xml eventshield-service/pom.xml
COPY demo-receiver/pom.xml demo-receiver/pom.xml
COPY integration-tests/pom.xml integration-tests/pom.xml
COPY eventshield-service/src eventshield-service/src
COPY demo-receiver/src demo-receiver/src
RUN mvn -B -pl ${MODULE} -am -DskipTests package && cp ${MODULE}/target/*-exec.jar /app/app.jar
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/app.jar app.jar
USER 10001
ENTRYPOINT ["java","-jar","app.jar"]
