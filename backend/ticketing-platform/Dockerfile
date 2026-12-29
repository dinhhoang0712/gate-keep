# Build context is ./backend (see docker-compose.yml) so the shared audit-contract module is built from this checkout in the same Maven
# reactor; nothing depends on artifacts installed into a developer's local ~/.m2.
FROM maven:3.9.9-eclipse-temurin-21 AS build

WORKDIR /workspace
COPY pom.xml .
COPY audit-contract/pom.xml audit-contract/pom.xml
COPY audit-service/pom.xml audit-service/pom.xml
COPY identity-service/pom.xml identity-service/pom.xml
COPY ticketing-platform/pom.xml ticketing-platform/pom.xml
COPY audit-contract/src audit-contract/src
COPY ticketing-platform/src ticketing-platform/src
RUN --mount=type=cache,id=ticketing-platform-maven,target=/root/.m2,sharing=locked \
    set -eu; \
    for attempt in 1 2 3 4; do \
        if mvn -B -Dmaven.artifact.threads=1 -Daether.connector.requestTimeout=60000 -Daether.connector.http.connectionMaxTtl=25 -pl ticketing-platform -am -DskipTests package; then break; fi; \
        if [ "$attempt" -eq 4 ]; then exit 1; fi; \
        case "$attempt" in 1) delay=15 ;; 2) delay=30 ;; *) delay=60 ;; esac; \
        echo "Build failed (dependency download?); retrying in $delay seconds ($attempt/4)"; \
        sleep "$delay"; \
    done

FROM eclipse-temurin:21-jre-alpine

RUN apk upgrade --no-cache && apk add --no-cache curl su-exec && addgroup -S app && adduser -S -G app app
WORKDIR /app
RUN mkdir keys && chown app:app keys
COPY --from=build /workspace/ticketing-platform/target/*.jar app.jar

EXPOSE 8080
# The JVM runs unprivileged. The key volume of an earlier installation belongs to root, so ownership is corrected first
# (a read-only mount makes chown fail, which is fine as long as the key is readable).
ENTRYPOINT ["sh", "-c", "chown -R app:app /app/keys 2>/dev/null; exec su-exec app java -jar app.jar"]
