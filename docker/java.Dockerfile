# One image recipe for both Java apps: docker build --build-arg MODULE=backend (or vendor-stub) -f docker/java.Dockerfile .
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml ./
# the project-only Central settings are for the author machine; the container reaches Central directly
COPY .mvn/settings.xml .mvn/settings.xml
COPY backend/pom.xml backend/
COPY vendor-stub/pom.xml vendor-stub/
RUN mvn -B -q dependency:go-offline || true
COPY backend backend
COPY vendor-stub vendor-stub
ARG MODULE
RUN mvn -B -q -DskipTests -pl ${MODULE} -am package

FROM eclipse-temurin:17-jre
ARG MODULE
WORKDIR /app
COPY --from=build /src/${MODULE}/target/${MODULE}-0.1.0.jar /app/app.jar
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
