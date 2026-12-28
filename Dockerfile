# syntax=docker/dockerfile:1
FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /app

COPY .mvn/ .mvn/
COPY --chmod=755 mvnw ./
COPY pom.xml ./
RUN --mount=type=cache,target=/root/.m2,sharing=locked ./mvnw -B -v

COPY src/main/ src/main/
# Tests run separately in Maven/CI with Docker available for Testcontainers.
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    ./mvnw -B -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre-alpine-3.22
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
