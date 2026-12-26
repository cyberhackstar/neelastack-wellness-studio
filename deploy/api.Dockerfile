ARG JAR_STAGE=build
FROM scratch AS verified
COPY verified/wellness.jar /app/target/wellness.jar

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY backend/pom.xml .
COPY backend/src ./src
RUN mvn -B -q package -DskipTests

FROM ${JAR_STAGE} AS packaged

FROM eclipse-temurin:21-jre
COPY --from=packaged /app/target/wellness.jar /app.jar
RUN mkdir -p /uploads && chown 10001:10001 /uploads
USER 10001
ENTRYPOINT ["java", "-jar", "/app.jar"]
