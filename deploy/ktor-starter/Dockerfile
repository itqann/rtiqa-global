# Context: deploy/ktor-starter/build/install/ktor-starter from Gradle installDist.
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY lib/ ./lib/
COPY bin/ ./bin/
RUN chmod -R a+rX lib bin && chmod 755 bin/ktor-starter
USER 10001:10001
ENTRYPOINT ["./bin/ktor-starter"]
