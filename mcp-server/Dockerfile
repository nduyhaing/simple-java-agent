FROM maven:3.9-eclipse-temurin-25 AS source
WORKDIR /source
COPY pom.xml ./
COPY src/ src/

# Runs the tests: docker build --target test mcp-server
FROM source AS test
RUN --mount=type=cache,target=/root/.m2 mvn -B test

FROM source AS build
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -T4 package -DskipTests

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /source/target/app.jar ./
USER 1000
EXPOSE 8080
ENV PORT=8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60", "-jar", "app.jar"]
