FROM maven:3.9-eclipse-temurin-25 AS maven

FROM maven AS source
WORKDIR /source
COPY pom.xml ./
COPY src/ src/

# Runs the tests with a PostgreSQL of their own: docker build --target test .
# The image is the one of the db service in compose.yaml.
FROM pgvector/pgvector:0.8.2-pg17-trixie AS test
ENV JAVA_HOME=/opt/java/openjdk TEST_DB_URL=jdbc:postgresql://localhost/agent
COPY --from=maven /opt/java/openjdk /opt/java/openjdk
COPY --from=maven /usr/share/maven /usr/share/maven
RUN gosu postgres initdb --username agent --auth trust --pgdata /tmp/db
WORKDIR /source
COPY --from=source /source ./
RUN --mount=type=cache,target=/root/.m2 \
    gosu postgres pg_ctl start --wait --pgdata /tmp/db --options "-c fsync=off" --log /tmp/db.log \
    && createdb --host localhost --username agent agent \
    && /usr/share/maven/bin/mvn -B test

FROM source AS build
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -T4 package -DskipTests

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /source/target/app.jar ./
USER 1000
EXPOSE 8080
ENV PORT=8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60", "-jar", "app.jar"]
