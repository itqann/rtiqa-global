# Context: Gradle installDist. src/dist/certs is part of this distribution.
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY certs/supabase-roots.crt ./certs/
# Keep private roots local to pgJDBC. Never extend JVM trust for Auth or other HTTPS clients.
RUN echo "6ecd239038a7db063a6619b71742372ecfe06c0b0ec12a9993fee4445bf0d4d6  certs/supabase-roots.crt" | sha256sum -c - \
    && test -s /etc/ssl/certs/ca-certificates.crt \
    && cat /etc/ssl/certs/ca-certificates.crt certs/supabase-roots.crt > certs/postgresql.crt \
    && chmod 0555 certs && chmod 0444 certs/*.crt
COPY lib/ ./lib/
COPY bin/ ./bin/
RUN chmod -R a+rX lib bin && chmod 755 bin/ktor-starter
USER 10001:10001
ENTRYPOINT ["./bin/ktor-starter"]
