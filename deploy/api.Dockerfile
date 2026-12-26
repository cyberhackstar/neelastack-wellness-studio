FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY backend/pom.xml .
COPY backend/src ./src
RUN mvn -B -q package -DskipTests

FROM eclipse-temurin:21-jre
COPY --from=build /app/target/wellness.jar /app.jar
USER 10001
ENTRYPOINT ["java", "-jar", "/app.jar"]
