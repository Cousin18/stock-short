FROM maven:3.9.9-eclipse-temurin-21 AS build
ARG APP=screening-app
WORKDIR /workspace
COPY . .
RUN mvn -q -pl ${APP} -am package -DskipTests
RUN cp ${APP}/target/${APP}-0.1.0-SNAPSHOT.jar /app.jar

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app.jar app.jar
USER 10001
ENTRYPOINT ["java","-jar","/app/app.jar"]
