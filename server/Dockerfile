# Runtime image for the Quarkus server. Build the app first: mvn -f server/pom.xml package -DskipTests
# then: docker build -f server/Dockerfile server
FROM eclipse-temurin:25-jre

RUN useradd --create-home --uid 10001 app
WORKDIR /app
COPY --chown=app target/quarkus-app/ ./
USER app

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "quarkus-run.jar"]
