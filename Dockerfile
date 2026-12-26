FROM gradle:8.14-jdk21-alpine AS build
WORKDIR /workspace

COPY . .
RUN chmod +x gradlew \
    && for attempt in 1 2 3; do \
        if ./gradlew --no-daemon --max-workers=2 :server:bootJar; then break; fi; \
        if [ "$attempt" -eq 3 ]; then exit 1; fi; \
        echo "Gradle dependency download failed; retrying ($attempt/3)"; \
        sleep 5; \
    done \
    && mkdir -p /out \
    && find server/build/libs -maxdepth 1 -name '*.jar' ! -name '*-plain.jar' -exec cp {} /out/game-server.jar \;

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S game && adduser -S -G game game
COPY --from=build /out/game-server.jar /app/game-server.jar

USER game
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/game-server.jar"]
